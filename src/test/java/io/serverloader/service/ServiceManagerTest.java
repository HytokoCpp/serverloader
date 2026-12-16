package io.serverloader.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.Config;
import io.serverloader.home.ServerLoaderHome;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServiceManagerTest {

    private static final class FakeRunner implements CommandRunner {

        final List<List<String>> calls = new ArrayList<>();
        final java.util.Map<String, Result> overrides = new java.util.HashMap<>();

        @Override
        public Result run(List<String> command) {
            calls.add(List.copyOf(command));
            String joined = String.join(" ", command);
            for (var entry : overrides.entrySet()) {
                if (joined.contains(entry.getKey())) {
                    return entry.getValue();
                }
            }
            if (command.equals(List.of("id", "-u"))) {
                return new Result(0, "501");
            }
            return new Result(0, "");
        }

        boolean called(String fragment) {
            return calls.stream().anyMatch(call -> String.join(" ", call).contains(fragment));
        }
    }

    private ServiceSpec spec(Path temp, String name) throws IOException {
        Path home = temp.resolve("home");
        Path serverDir = home.resolve("servers").resolve(name);
        Path appHome = temp.resolve("dist");
        Files.createDirectories(serverDir);
        Files.createDirectories(appHome.resolve("bin"));
        Files.writeString(appHome.resolve("bin/serverloader"), "#!/bin/sh\n");
        Files.writeString(appHome.resolve("bin/serverloader.bat"), "@echo off\n");
        Files.createDirectories(serverDir.resolve("logs"));
        return new ServiceSpec(name, "default", home, serverDir, appHome,
                temp.resolve("jdk/bin/java"), temp.resolve("user"), true, 10, false);
    }

    private ServiceManager manager(Path temp, FakeRunner runner, ServicePlatform platform) {
        return new ServiceManager(ServerLoaderHome.at(temp.resolve("home")), runner, platform);
    }

    @Test
    void dryRunWritesNothingAndRunsNothing(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceSpec spec = spec(temp, "surv");

        ServiceManager.InstallResult result = manager(temp, runner, ServicePlatform.MACOS)
                .install(spec, true);

        assertTrue(result.unit().path().toString().endsWith("io.serverloader.surv.plist"));
        assertFalse(Files.exists(result.unit().path()));
        assertTrue(runner.calls.isEmpty());
        assertTrue(manager(temp, runner, ServicePlatform.MACOS).installed().isEmpty());
        assertFalse(Files.exists(temp.resolve("home/config.json")));
    }

    @Test
    void installAndUninstallLaunchdRecordsConfigAndCleansUp(@TempDir Path temp)
            throws IOException {
        FakeRunner runner = new FakeRunner();
        runner.overrides.put("launchctl print", new CommandRunner.Result(0,
                "state = running\npid = 42\n"));
        ServiceManager manager = manager(temp, runner, ServicePlatform.MACOS);
        ServiceSpec spec = spec(temp, "surv");

        ServiceManager.InstallResult result = manager.install(spec, false);

        assertTrue(result.started());
        assertTrue(Files.isRegularFile(result.unit().path()));
        assertTrue(runner.called("launchctl bootstrap"));
        Config saved = Config.load(temp.resolve("home/config.json"));
        Config.Service record = saved.service("surv").orElseThrow();
        assertEquals("macos", record.platform());
        assertEquals("default", record.profile());
        assertEquals(result.unit().path().toString(), record.unitPath());
        assertEquals(record, manager.config().service("surv").orElseThrow());

        ServiceManager.Status status = manager.status("surv");
        assertTrue(status.recorded());
        assertTrue(status.unitFileExists());

        ServiceManager.UninstallResult removed = manager.uninstall("surv");

        assertFalse(Files.exists(removed.removed()));
        assertTrue(runner.called("launchctl bootout"));
        assertTrue(Config.load(temp.resolve("home/config.json")).services().isEmpty());
        assertFalse(manager.status("surv").recorded());
    }

    @Test
    void launchdTransitionalStateIsNotRunning(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        runner.overrides.put("launchctl print", new CommandRunner.Result(0,
                "state = running\npid = 42\n"));
        ServiceManager manager = manager(temp, runner, ServicePlatform.MACOS);

        manager.install(spec(temp, "surv"), false);
        runner.overrides.put("launchctl print", new CommandRunner.Result(0,
                "state = SIGTERMed\npid = 42\n"));

        ServiceManager.Status status = manager.status("surv");

        assertTrue(status.loaded());
        assertFalse(status.running());
    }

    @Test
    void installLinuxEnablesAndUninstallDisables(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceManager manager = manager(temp, runner, ServicePlatform.LINUX);
        ServiceSpec spec = spec(temp, "surv");

        manager.install(spec, false);

        assertTrue(runner.called("systemctl --user daemon-reload"));
        assertTrue(runner.called("systemctl --user enable --now serverloader-surv.service"));
        assertTrue(Files.isRegularFile(ServiceUnits.systemdPath(spec)));

        ServiceManager.Status status = manager.status("surv");
        assertTrue(status.recorded());

        manager.uninstall("surv");

        assertTrue(runner.called("systemctl --user disable --now serverloader-surv.service"));
        assertFalse(Files.exists(ServiceUnits.systemdPath(spec)));
    }

    @Test
    void launchdFirstRunFailureIsReported(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        runner.overrides.put("launchctl print", new CommandRunner.Result(0,
                "state = spawn\nlast exit code = 126\n"));
        ServiceManager manager = manager(temp, runner, ServicePlatform.MACOS);

        ServiceManager.InstallResult result = manager.install(spec(temp, "surv"), false);

        assertFalse(result.started());
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("126")));
        assertTrue(manager.status("surv").recorded());
    }

    @Test
    void failedBootstrapRollsBackFileAndRecord(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        runner.overrides.put("launchctl bootstrap", new CommandRunner.Result(1, "bad plist"));
        runner.overrides.put("launchctl load", new CommandRunner.Result(1, "bad plist"));
        ServiceManager manager = manager(temp, runner, ServicePlatform.MACOS);
        ServiceSpec spec = spec(temp, "surv");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> manager.install(spec, false));

        assertTrue(error.getMessage().contains("bad plist"));
        assertFalse(Files.exists(temp.resolve("user/Library/LaunchAgents/io.serverloader.surv.plist")));
        assertTrue(Config.load(temp.resolve("home/config.json")).services().isEmpty());
    }

    @Test
    void duplicateInstallAndMissingUninstallAreClear(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceManager manager = manager(temp, runner, ServicePlatform.MACOS);
        ServiceSpec spec = spec(temp, "surv");
        manager.install(spec, false);

        assertThrows(ServerLoaderException.class, () -> manager.install(spec, false));
        assertThrows(ServerLoaderException.class, () -> manager.uninstall("nope"));
    }

    @Test
    void existingUnitWithoutRecordIsNotOverwritten(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceManager manager = manager(temp, runner, ServicePlatform.MACOS);
        ServiceSpec spec = spec(temp, "surv");
        Path plist = ServiceUnits.launchdPath(spec);
        Files.createDirectories(plist.getParent());
        Files.writeString(plist, "old");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> manager.install(spec, false));

        assertTrue(error.getMessage().contains("уже существует"));
        assertEquals("old", Files.readString(plist));
    }

    @Test
    void unsupportedSystemAndMacSystemAreRefused(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceSpec spec = spec(temp, "surv");

        assertThrows(ServerLoaderException.class,
                () -> manager(temp, runner, ServicePlatform.UNSUPPORTED).install(spec, true));

        ServiceSpec system = new ServiceSpec("surv", "default", spec.home(), spec.serverDir(),
                spec.appHome(), spec.javaPath(), spec.userHome(), true, 10, true);
        assertThrows(ServerLoaderException.class,
                () -> manager(temp, runner, ServicePlatform.MACOS).install(system, true));
    }

    @Test
    void linuxSystemRequiresRoot(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceSpec spec = new ServiceSpec("surv", "default", temp.resolve("home"),
                temp.resolve("srv"), temp.resolve("dist"), temp.resolve("java"),
                temp.resolve("user"), true, 10, true);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> manager(temp, runner, ServicePlatform.LINUX).install(spec, false));

        assertTrue(error.getMessage().contains("root"));
        assertFalse(Files.exists(Path.of("/etc/systemd/system/serverloader-surv.service")));
    }

    @Test
    void missingLauncherIsRefusedBeforeWriting(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceSpec spec = spec(temp, "surv");
        Files.delete(spec.appHome().resolve("bin/serverloader"));

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> manager(temp, runner, ServicePlatform.LINUX).install(spec, false));

        assertTrue(error.getMessage().contains("installDist"));
        assertFalse(Files.exists(ServiceUnits.systemdPath(spec)));
    }

    @Test
    void statusParsesSystemdProperties(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceManager manager = manager(temp, runner, ServicePlatform.LINUX);
        ServiceSpec spec = spec(temp, "surv");
        manager.install(spec, false);
        runner.overrides.put("systemctl --user show", new CommandRunner.Result(0,
                "LoadState=loaded\nActiveState=active\nSubState=running\nNRestarts=2\n"
                        + "ExecMainStatus=1\nUnitFileState=enabled\n"));

        ServiceManager.Status status = manager.status("surv");

        assertTrue(status.loaded());
        assertTrue(status.running());
        assertEquals(2, status.restarts());
        assertEquals(1, status.lastExit());
        assertTrue(status.detail().contains("ActiveState=active"));
    }

    @Test
    void statusParsesLaunchdPrint(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceManager manager = manager(temp, runner, ServicePlatform.MACOS);
        ServiceSpec spec = spec(temp, "surv");
        manager.install(spec, false);
        runner.overrides.put("launchctl print", new CommandRunner.Result(0,
                "gui/501/io.serverloader.surv = {\n\tstate = running\n\tpid = 42\n"
                        + "\truns = 3\n\tlast exit code = 137\n}"));

        ServiceManager.Status status = manager.status("surv");

        assertTrue(status.running());
        assertEquals(2, status.restarts());
        assertEquals(137, status.lastExit());
    }

    @Test
    void statusOfUnknownAndForeignRecords(@TempDir Path temp) throws IOException {
        FakeRunner runner = new FakeRunner();
        ServiceManager manager = manager(temp, runner, ServicePlatform.MACOS);

        ServiceManager.Status missing = manager.status("surv");
        assertFalse(missing.recorded());
        assertTrue(missing.detail().contains("не установлен"));

        Config config = Config.defaults().withService(new Config.Service("old", "default",
                "linux", "/tmp/old.service", temp.resolve("srv").toString(), true, false, null));
        ServerLoaderHome.at(temp.resolve("home")).saveConfig(config);

        ServiceManager.Status foreign = manager(temp, runner, ServicePlatform.MACOS)
                .status("old");
        assertTrue(foreign.recorded());
        assertTrue(foreign.detail().contains("другой") || foreign.detail().contains("запись с"));
    }

    @Test
    void configRoundTripsServices(@TempDir Path temp) {
        Path file = temp.resolve("config.json");
        Config config = Config.defaults()
                .withDefaultJava(25)
                .withService(new Config.Service("surv", "prod", "macos",
                        "/p/io.serverloader.surv.plist", "/s", false, false,
                        java.time.Instant.parse("2026-12-16T08:00:00Z")));

        config.save(file);
        Config loaded = Config.load(file);

        assertEquals(Integer.valueOf(25), loaded.defaultJava());
        assertEquals(config.services(), loaded.services());
        assertTrue(loaded.withoutService("surv").services().isEmpty());
    }
}
