package io.serverloader.cli;

import io.serverloader.javaenv.JavaResolver;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.server.ServerAdopter;
import io.serverloader.server.ServerManifest;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code adopt}: принимает готовую папку сервера, создавая только server.json. */
@Command(name = "adopt", description = "Принять готовую папку сервера, не меняя её файлы")
public final class AdoptCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<path>", description = "Папка существующего сервера")
    private Path dir;

    @Option(names = "--name", paramLabel = "<имя>", description = "Имя сервера (по умолчанию имя папки)")
    private String name;

    @Option(names = "--core", paramLabel = "<id>", description = "Ядро, если не определилось")
    private String core;

    @Option(names = "--version", paramLabel = "<ver>", description = "Версия Minecraft, если не определилась")
    private String version;

    @Option(names = "--java", paramLabel = "<major|path>", defaultValue = "auto",
            description = "Java для запуска: номер мажорной версии, путь к JDK или auto")
    private String java;

    @Override
    public Integer call() {
        ServerAdopter.Outcome outcome = ServerAdopter.adopt(home(),
                services().providers().catalog(),
                new ServerAdopter.Request(dir, name, core, version, java));
        ServerManifest manifest = outcome.manifest();
        CoreDefinition definition = services().providers().catalog().require(manifest.core().id());
        Console.line("");
        Console.ok("Сервер " + manifest.name() + " принят: " + outcome.layout().dir());
        Console.info("ядро:     " + definition.name() + " " + manifest.core().version()
                + (manifest.core().build() == null ? "" : " build " + manifest.core().build()));
        Console.info("запуск:   " + manifest.jarFile());
        Console.info("профиль:  " + manifest.defaultProfile()
                + ", память " + manifest.profile(null).memory()
                + (manifest.profile(null).port() == null ? "" : ", порт " + manifest.profile(null).port()));
        Console.info("Java:     " + describeJava(manifest));
        Console.line("  найдено:");
        outcome.detection().findings().forEach(line -> Console.info("    " + line));
        Console.line("");
        Console.warn("Файлы сервера не менялись: записан только " + ServerManifest.FILE_NAME);
        if (outcome.indexed()) {
            Console.info("Папка вне servers/: имя внесено в adopted.json");
        }
        Console.line("Запуск: serverloader run " + manifest.name());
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
