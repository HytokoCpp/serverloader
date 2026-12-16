package io.serverloader.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ServiceUnitsTest {

    private ServiceSpec spec(Path home, String serverName, boolean restart, boolean system) {
        Path userHome = home.resolve("user");
        return new ServiceSpec(serverName, "default", home.resolve("slhome"),
                home.resolve("slhome").resolve("servers").resolve(serverName),
                home.resolve("dist"), home.resolve("jdk").resolve("bin").resolve("java"),
                userHome, restart, 10, system);
    }

    @Test
    void systemdUnitHasRestartAndAbsolutePaths(@org.junit.jupiter.api.io.TempDir Path temp) {
        ServiceSpec spec = spec(temp, "surv", true, false);

        ServiceUnit unit = ServiceUnits.forPlatform(ServicePlatform.LINUX, spec);

        assertEquals(temp.resolve("user/.config/systemd/user/serverloader-surv.service"),
                unit.path());
        String content = unit.content();
        assertTrue(content.contains("[Unit]\nDescription=ServerLoader: surv\n"
                + "After=network-online.target\nWants=network-online.target\n"));
        assertTrue(content.contains("WorkingDirectory=" + ServiceUnits.quote(
                spec.serverDir().toString())));
        assertTrue(content.contains("Environment=" + ServiceUnits.quote(
                "SERVERLOADER_HOME=" + spec.home())));
        assertTrue(content.contains("ExecStart=" + ServiceUnits.quote(
                spec.appHome().resolve("bin/serverloader").toString())
                + " run " + ServiceUnits.quote("surv") + " --profile "
                + ServiceUnits.quote("default") + " --java "
                + ServiceUnits.quote(spec.javaPath().toString())));
        assertTrue(content.contains("Restart=on-failure\nRestartSec=10\nTimeoutStopSec=180\n"));
        assertTrue(content.endsWith("WantedBy=default.target\n"));
    }

    @Test
    void systemdNoRestartAndSystemPaths(@org.junit.jupiter.api.io.TempDir Path temp) {
        ServiceSpec spec = spec(temp, "surv", false, true);

        ServiceUnit unit = ServiceUnits.forPlatform(ServicePlatform.LINUX, spec);

        assertEquals(Path.of("/etc/systemd/system/serverloader-surv.service"), unit.path());
        assertTrue(unit.content().contains("Restart=no\n"));
        assertTrue(unit.content().endsWith("WantedBy=multi-user.target\n"));
    }

    @Test
    void systemdEscapesSpacesAndSpecifiers(@org.junit.jupiter.api.io.TempDir Path temp) {
        Path spaced = temp.resolve("my home");
        ServiceSpec spec = new ServiceSpec("my surv", "default profile", spaced.resolve("sl home"),
                spaced.resolve("sl home").resolve("servers").resolve("my surv"),
                spaced.resolve("dist"), spaced.resolve("jdk").resolve("bin").resolve("java"),
                spaced.resolve("user"), true, 15, false);

        String content = ServiceUnits.forPlatform(ServicePlatform.LINUX, spec).content();

        assertTrue(content.contains("WorkingDirectory=" + ServiceUnits.quote(
                spaced.resolve("sl home").resolve("servers").resolve("my surv").toString())));
        assertTrue(content.contains("run " + ServiceUnits.quote("my surv") + " --profile "
                + ServiceUnits.quote("default profile")));
        assertEquals("a%%b", ServiceUnits.quote("a%b").replace("\"", ""));
    }

    @Test
    void launchdPlistHasLabelKeepAliveAndLogs(@org.junit.jupiter.api.io.TempDir Path temp) {
        ServiceSpec spec = spec(temp, "surv", true, false);

        ServiceUnit unit = ServiceUnits.forPlatform(ServicePlatform.MACOS, spec);

        assertEquals(temp.resolve("user/Library/LaunchAgents/io.serverloader.surv.plist"),
                unit.path());
        String content = unit.content();
        assertTrue(content.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"));
        assertTrue(content.contains("<key>Label</key>\n    <string>io.serverloader.surv</string>"));
        assertTrue(content.contains("<string>run</string>"));
        assertTrue(content.contains("<string>--java</string>\n        <string>"
                + spec.javaPath() + "</string>"));
        assertTrue(content.contains("<key>RunAtLoad</key>\n    <true/>"));
        assertTrue(content.contains("<key>KeepAlive</key>\n    <dict>\n"
                + "        <key>SuccessfulExit</key>\n        <false/>"));
        assertTrue(content.contains("<key>StandardOutPath</key>\n    <string>"
                + spec.logFile() + "</string>"));
        assertTrue(content.contains("<key>EnvironmentVariables</key>"));
        assertTrue(content.contains("<key>ThrottleInterval</key>\n    <integer>10</integer>"));
    }

    @Test
    void launchdNoRestartUsesFalseKeepAlive(@org.junit.jupiter.api.io.TempDir Path temp) {
        String content = ServiceUnits.forPlatform(ServicePlatform.MACOS,
                spec(temp, "surv", false, false)).content();

        assertTrue(content.contains("<key>KeepAlive</key>\n    <false/>"));
        assertFalse(content.contains("SuccessfulExit"));
    }

    @Test
    void launchdEscapesXml(@org.junit.jupiter.api.io.TempDir Path temp) {
        ServiceSpec spec = new ServiceSpec("a&b<c", "default", temp.resolve("h"),
                temp.resolve("s"), temp.resolve("d"), temp.resolve("j"), temp.resolve("u"),
                true, 10, false);

        String content = ServiceUnits.forPlatform(ServicePlatform.MACOS, spec).content();

        assertTrue(content.contains("<string>a&amp;b&lt;c</string>"));
        assertFalse(content.contains("a&b<c"));
    }

    @Test
    void windowsLauncherRestartsWithLimit(@org.junit.jupiter.api.io.TempDir Path temp) {
        ServiceSpec spec = spec(temp, "surv", true, false);

        ServiceUnit unit = ServiceUnits.forPlatform(ServicePlatform.WINDOWS, spec);

        assertEquals(spec.serverDir().resolve(".serverloader-service.cmd"), unit.path());
        assertEquals("ServerLoader\\surv", unit.taskName());
        String content = unit.content();
        assertTrue(content.startsWith("@echo off\r\n"));
        assertTrue(content.contains("set \"SERVERLOADER_HOME=" + spec.home() + "\"\r\n"));
        assertTrue(content.contains("call \"" + spec.appHome().resolve("bin/serverloader.bat")
                + "\" run \"surv\" --profile \"default\" --java \"" + spec.javaPath() + "\""));
        assertTrue(content.contains(":serverloader_run\r\n"));
        assertTrue(content.contains("if %SERVERLOADER_TRIES% GEQ 10"));
        assertTrue(content.contains("timeout /t 10 /nobreak >nul"));
    }

    @Test
    void windowsLauncherWithoutRestartRunsOnce(@org.junit.jupiter.api.io.TempDir Path temp) {
        String content = ServiceUnits.forPlatform(ServicePlatform.WINDOWS,
                spec(temp, "surv", false, false)).content();

        assertFalse(content.contains(":serverloader_run"));
        assertFalse(content.contains("goto serverloader_run"));
        assertTrue(content.contains("exit /b %ERRORLEVEL%"));
    }

    @Test
    void unsupportedPlatformIsRefused(@org.junit.jupiter.api.io.TempDir Path temp) {
        assertThrows(ServerLoaderException.class,
                () -> ServiceUnits.forPlatform(ServicePlatform.UNSUPPORTED,
                        spec(temp, "surv", true, false)));
    }

    @Test
    void detectsKnownPlatforms() {
        assertEquals(ServicePlatform.LINUX, ServicePlatform.detect("Linux"));
        assertEquals(ServicePlatform.MACOS, ServicePlatform.detect("Mac OS X"));
        assertEquals(ServicePlatform.WINDOWS, ServicePlatform.detect("Windows 11"));
        assertEquals(ServicePlatform.UNSUPPORTED, ServicePlatform.detect("FreeBSD"));
    }
}
