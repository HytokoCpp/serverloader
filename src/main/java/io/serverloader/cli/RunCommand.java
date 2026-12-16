package io.serverloader.cli;

import io.serverloader.javaenv.JavaResolver;
import io.serverloader.meta.CoreId;
import io.serverloader.meta.JavaRequirement;
import io.serverloader.run.ServerRunner;
import io.serverloader.server.Eula;
import io.serverloader.server.Profile;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerProperties;
import io.serverloader.server.ServerRegistry;
import java.nio.file.Files;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code run}: запускает сервер в текущем терминале, Ctrl-C превращается в штатный stop. */
@Command(name = "run", description = "Запустить сервер в текущем терминале (Ctrl-C = stop)")
public final class RunCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера или путь к его папке")
    private String name;

    @Option(names = "--profile", paramLabel = "<profile>", description = "Профиль запуска")
    private String profileName;

    @Option(names = "--java", paramLabel = "<major|path>", description = "Переопределить Java из профиля")
    private String java;

    @Override
    public Integer call() {
        ServerRegistry.Entry entry = requireManagedServer(name);
        ServerManifest manifest = entry.manifest();
        Profile profile = manifest.profile(profileName);
        String effectiveProfile = profileName == null ? manifest.defaultProfile() : profileName;

        Eula.requireAccepted(entry.layout());
        if (!Files.isRegularFile(entry.layout().jarFile(manifest.jarFile()))) {
            throw new ServerLoaderException("Нет файла ядра " + manifest.jarFile() + " в " + entry.layout().dir()
                    + "\nПереустановите: serverloader update " + name);
        }
        if (io.serverloader.run.ProcessControl.isRunning(entry.layout())) {
            throw new ServerLoaderException("Сервер " + name + " уже запущен (pid "
                    + io.serverloader.run.ProcessControl.info(entry.layout()).map(info -> info.pid()).orElse(0L)
                    + "). Остановите: serverloader stop " + name);
        }

        int propertiesPort = ServerProperties.port(entry.layout());
        if (profile.port() != null && profile.port() != propertiesPort) {
            Console.warn("В профиле порт " + profile.port() + ", а в server.properties " + propertiesPort
                    + " — сервер использует значение из server.properties");
        }

        int required = requiredJava(manifest);
        JavaResolver.Choice choice = services().javaResolver()
                .resolve(java != null ? java : profile.java(), required);
        Console.line("Сервер: " + name + " (" + manifest.core().id() + " " + manifest.core().version()
                + (manifest.core().build() == null ? "" : " build " + manifest.core().build()) + ")");
        Console.line("Профиль: " + effectiveProfile + ", память " + profile.memory() + ", Java " + choice.describe());
        Console.line("");

        ServerRunner runner = new ServerRunner(choice.runtime(), entry.layout(), manifest,
                effectiveProfile, profile, false);
        int exitCode = runner.run();
        if (exitCode != 0) {
            Console.warn("Сервер завершился с кодом " + exitCode);
        }
        return exitCode;
    }

    static int requiredJava(ServerManifest manifest) {
        String coreId = manifest.core() == null ? "" : manifest.core().id();
        String version = manifest.core() == null ? null : manifest.core().version();
        if (CoreId.VELOCITY.id().equalsIgnoreCase(coreId)) {
            return JavaRequirement.forVelocity(version);
        }
        return JavaRequirement.forMinecraft(version);
    }
}
