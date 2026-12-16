package io.serverloader.cli;

import io.serverloader.content.ContentService;
import io.serverloader.content.Hangar;
import io.serverloader.content.HangarClient;
import io.serverloader.content.Modrinth;
import io.serverloader.content.ModrinthClient;
import io.serverloader.home.Config;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.javaenv.Adoptium;
import io.serverloader.javaenv.InstalledJavas;
import io.serverloader.javaenv.JavaInstaller;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.meta.CoreProviders;
import io.serverloader.net.Downloader;
import io.serverloader.net.Http;
import io.serverloader.server.ServerInstaller;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import java.nio.file.Path;

/**
 * Зависимости команд, собранные один раз: дом, сеть, провайдеры ядер, Java и установщик.
 * Создаётся лениво, поэтому {@code --help} и {@code --version} не трогают ни диск, ни сеть.
 */
public final class Services {

    private final ServerLoaderHome home;
    private Http http;
    private Config config;
    private Downloader downloader;
    private CoreProviders providers;
    private InstalledJavas installedJavas;
    private JavaResolver javaResolver;
    private ServerRegistry registry;
    private ServerInstaller installer;
    private Modrinth modrinth;
    private Hangar hangar;
    private ContentService content;

    public Services(Path homeOverride) {
        this.home = homeOverride == null ? ServerLoaderHome.resolve() : ServerLoaderHome.at(homeOverride);
    }

    public ServerLoaderHome home() {
        return home;
    }

    public Http http() {
        if (http == null) {
            http = new Http();
        }
        return http;
    }

    public Config config() {
        if (config == null) {
            config = Config.load(home.configFile());
        }
        return config;
    }

    public void reloadConfig() {
        config = Config.load(home.configFile());
        javaResolver = null;
    }

    public Downloader downloader() {
        if (downloader == null) {
            downloader = new Downloader(http());
        }
        return downloader;
    }

    public CoreProviders providers() {
        if (providers == null) {
            providers = new CoreProviders(http());
        }
        return providers;
    }

    public InstalledJavas installedJavas() {
        if (installedJavas == null) {
            installedJavas = new InstalledJavas(home.javasDir());
        }
        return installedJavas;
    }

    public JavaResolver javaResolver() {
        if (javaResolver == null) {
            javaResolver = new JavaResolver(installedJavas(), config());
        }
        return javaResolver;
    }

    public ServerRegistry registry() {
        if (registry == null) {
            registry = new ServerRegistry(home);
        }
        return registry;
    }

    public ServerInstaller installer() {
        if (installer == null) {
            installer = new ServerInstaller(home, providers(), downloader(), javaResolver(), http());
        }
        return installer;
    }

    /** Java, которую просит ядро сервера: правила живут в каталоге, а не в коде команды. */
    public int requiredJava(ServerManifest manifest) {
        if (manifest.core() == null) {
            return io.serverloader.meta.JavaRequirement.NEWEST_KNOWN;
        }
        return providers().definition(manifest.core().id()).javaRequirement().resolve(manifest.core().version());
    }

    /** Прокси не понимают аргумент nogui — это свойство записи каталога. */
    public boolean addNoGui(ServerManifest manifest) {
        if (manifest.core() == null) {
            return true;
        }
        return providers().definition(manifest.core().id()).noGui();
    }

    public Modrinth modrinth() {
        if (modrinth == null) {
            modrinth = new ModrinthClient(http());
        }
        return modrinth;
    }

    public Hangar hangar() {
        if (hangar == null) {
            hangar = new HangarClient(http());
        }
        return hangar;
    }

    public ContentService content() {
        if (content == null) {
            content = new ContentService(home, modrinth(), hangar());
        }
        return content;
    }

    public Adoptium adoptium() {
        return new Adoptium(http());
    }

    public JavaInstaller javaInstaller() {
        return new JavaInstaller(home, adoptium(), downloader());
    }
}
