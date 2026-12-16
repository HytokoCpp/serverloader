package io.serverloader.cli;

import io.serverloader.home.Config;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.javaenv.JavaRuntime;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.server.Memory;
import io.serverloader.server.ServerInstaller;
import io.serverloader.server.ServerManifest;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code create}: ставит сервер выбранного ядра и пишет server.json. */
@Command(name = "create", description = "Создать сервер и скачать ядро")
public final class CreateCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
    private String name;

    @Option(names = "--core", required = true, paramLabel = "<id>",
            description = "Ядро: vanilla, paper, purpur, fabric, velocity")
    private String core;

    @Option(names = "--version", paramLabel = "<ver|latest>", defaultValue = "latest",
            description = "Версия Minecraft (или прокси); latest — самая свежая стабильная")
    private String version;

    @Option(names = "--build", paramLabel = "<N>",
            description = "Билд Paper/Purpur, версия загрузчика Fabric (по умолчанию последний)")
    private String build;

    @Option(names = "--dir", paramLabel = "<path>",
            description = "Папка сервера (по умолчанию $SERVERLOADER_HOME/servers/<name>)")
    private Path dir;

    @Option(names = "--java", paramLabel = "<major|path>", defaultValue = "auto",
            description = "Java для запуска: номер мажорной версии, путь к JDK или auto")
    private String java;

    @Option(names = "--memory", paramLabel = "<2G|1G:2G>", defaultValue = "2G",
            description = "Память: 2G, 512M или минимум:максимум")
    private String memory;

    @Option(names = "--channel", paramLabel = "<stable|alpha|beta>",
            description = "Канал сборки для PaperMC-ядер (по умолчанию stable)")
    private String channel;

    @Option(names = "--accept-eula", description = "Сразу принять Minecraft EULA (eula=true)")
    private boolean acceptEula;

    @Option(names = "--motd", description = "motd в server.properties", defaultValue = "")
    private String motd;

    @Override
    public Integer call() {
        CoreDefinition definition = services().providers().catalog().require(core);
        Memory requestedMemory = Memory.parse(memory);
        Path target = dir != null ? dir : home().serverDir(name);
        if (!name.matches("[A-Za-z0-9._-]+")) {
            throw new ServerLoaderException("Имя сервера может содержать только буквы, цифры, точку, дефис"
                    + " и подчёркивание: " + name);
        }
        home().ensureLayout();

        ServerInstaller installer = services().installer();
        ServerInstaller.Result result = installer.create(new ServerInstaller.CreateRequest(
                name, definition.id(), version, build, target, java, requestedMemory, acceptEula,
                motd.isBlank() ? "ServerLoader: " + name : motd, channel));

        ServerManifest manifest = result.manifest();
        Console.line("");
        Console.ok("Сервер " + name + " создан: " + result.layout().dir());
        Console.info("ядро:     " + definition.name() + " " + manifest.core().version()
                + (manifest.core().build() == null ? "" : " build " + manifest.core().build()));
        Console.info("jar:      " + manifest.jarFile());
        Console.info("память:   " + requestedMemory);
        Console.info("Java:     " + describeJava(manifest));
        if (!acceptEula) {
            Console.warn("EULA не принята. Перед первым запуском: serverloader eula accept " + name);
        } else {
            Console.info("EULA:     принята (eula=true)");
        }
        Console.line("");
        Console.line("Запуск: serverloader run " + name);
        return 0;
    }

    private String describeJava(ServerManifest manifest) {
        try {
            JavaResolver.Choice choice = services().javaResolver()
                    .resolve(manifest.profile(null).java(), services().requiredJava(manifest));
            return choice.describe();
        } catch (ServerLoaderException e) {
            return "не найдена — " + e.getMessage().lines().findFirst().orElse("нужна установка");
        }
    }
}
