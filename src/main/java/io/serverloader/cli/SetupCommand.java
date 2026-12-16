package io.serverloader.cli;

import io.serverloader.home.Config;
import io.serverloader.meta.JavaRequirement;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code setup}: создаёт дом утилиты, config.json и ставит Java по умолчанию. */
@Command(name = "setup", description = "Подготовить дом утилиты и поставить Java по умолчанию")
public final class SetupCommand extends BaseCommand implements Callable<Integer> {

    @Option(names = "--skip-java", description = "Не скачивать JDK (только папки и конфиг)")
    private boolean skipJava;

    @Option(names = "--java", paramLabel = "<major>",
            description = "Мажорная версия JDK для установки (по умолчанию " + JavaRequirement.NEWEST_KNOWN + ")")
    private String javaMajor;

    @Override
    public Integer call() {
        home().ensureLayout();
        Console.ok("Дом утилиты: " + home().root());
        Console.info("серверы: " + home().serversDir());
        Console.info("JDK:     " + home().javasDir());
        Console.info("кэш:     " + home().cacheDir());

        Config config = services().config();
        if (!java.nio.file.Files.isRegularFile(home().configFile())) {
            home().saveConfig(config);
            Console.ok("Создан config.json");
        } else {
            Console.info("config.json уже есть");
        }

        if (skipJava) {
            Console.warn("Установка Java пропущена (--skip-java)");
            return 0;
        }
        int major = javaMajor == null || javaMajor.isBlank()
                ? JavaRequirement.NEWEST_KNOWN
                : io.serverloader.javaenv.JavaResolver.parseMajor(javaMajor);
        var runtime = services().javaInstaller().install(major);
        home().saveConfig(services().config().withDefaultJava(runtime.major()));
        Console.ok("Java по умолчанию: " + runtime.major() + " (" + runtime.executable() + ")");
        Console.line("");
        Console.line("Дальше: serverloader create survival --core paper --version latest --accept-eula");
        return 0;
    }
}
