package io.serverloader.cli;

import io.serverloader.javaenv.JavaResolver;
import io.serverloader.run.ServerRunner;
import io.serverloader.server.Eula;
import io.serverloader.server.Profile;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import java.nio.file.Files;

/** Подготовка и фоновый запуск сервера: одна проверка EULA/jar/Java для restart и props --stop. */
final class ServerLaunch {

    record Started(long pid, String profile) {
    }

    private final ServerRunner runner;
    private final String profile;

    private ServerLaunch(ServerRunner runner, String profile) {
        this.runner = runner;
        this.profile = profile;
    }

    static ServerLaunch prepare(Services services, ServerRegistry.Entry entry, String profileName,
                                String java) {
        ServerManifest manifest = entry.manifest();
        Profile profile = manifest.profile(profileName);
        Eula.requireAccepted(entry.layout());
        if (!Files.isRegularFile(entry.layout().jarFile(manifest.jarFile()))) {
            throw new ServerLoaderException("Нет файла ядра " + manifest.jarFile()
                    + " — переустановите: serverloader update " + entry.name());
        }
        JavaResolver.Choice choice = services.javaResolver()
                .resolve(java != null ? java : profile.java(), services.requiredJava(manifest));
        String effective = profileName == null ? manifest.defaultProfile() : profileName;
        ServerRunner runner = new ServerRunner(choice.runtime(), entry.layout(), manifest, effective,
                profile, true, services.addNoGui(manifest));
        return new ServerLaunch(runner, effective);
    }

    Started start() {
        return new Started(runner.startDetached(), profile);
    }
}
