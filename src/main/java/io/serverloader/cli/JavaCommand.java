package io.serverloader.cli;

import io.serverloader.home.Config;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.javaenv.JavaRuntime;
import io.serverloader.meta.JavaRequirement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code java}: управление JDK в доме утилиты. */
@Command(name = "java", description = "Установленные JDK и Java по умолчанию",
        subcommands = {
                JavaCommand.JavaList.class,
                JavaCommand.JavaInstall.class,
                JavaCommand.JavaDefault.class,
                JavaCommand.JavaPath.class
        })
public final class JavaCommand implements Runnable {

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    @Command(name = "list", description = "Что установлено в javas/ и что есть в системе")
    static final class JavaList extends BaseCommand implements Callable<Integer> {

        @Override
        public Integer call() {
            var installed = services().installedJavas().list();
            Integer defaultJava = services().config().defaultJava();
            List<String> headers = List.of("MAJOR", "ВЕРСИЯ", "ИСТОЧНИК", "ПУТЬ");
            List<List<String>> rows = new ArrayList<>();
            for (JavaRuntime runtime : installed) {
                rows.add(List.of(
                        Integer.toString(runtime.major()),
                        runtime.version() == null ? "-" : runtime.version(),
                        defaultJava != null && defaultJava == runtime.major() ? "по умолчанию" : "javas/",
                        runtime.home().toString()));
            }
            JavaRuntime.findOnPath().ifPresent(system -> rows.add(List.of(
                    Integer.toString(system.major()),
                    system.version() == null ? "-" : system.version(),
                    "PATH",
                    system.home().toString())));
            if (rows.isEmpty()) {
                Console.line("Java не найдена. Поставить: serverloader java install "
                        + JavaRequirement.NEWEST_KNOWN);
                return 0;
            }
            Console.table(headers, rows);
            Console.line("");
            Console.line("javas/: " + home().javasDir());
            return 0;
        }
    }

    @Command(name = "install", description = "Скачать JDK из Adoptium и распаковать в javas/<major>")
    static final class JavaInstall extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", arity = "0..1", paramLabel = "<major>",
                description = "Мажорная версия JDK (по умолчанию " + JavaRequirement.NEWEST_KNOWN + ")")
        String major;

        @Override
        public Integer call() {
            int version = major == null || major.isBlank()
                    ? JavaRequirement.NEWEST_KNOWN
                    : JavaResolver.parseMajor(major);
            home().ensureLayout();
            JavaRuntime runtime = services().javaInstaller().install(version);
            Console.ok("JDK " + runtime.major() + " готов: " + runtime.executable());
            return 0;
        }
    }

    @Command(name = "default", description = "Java по умолчанию для новых серверов")
    static final class JavaDefault extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<major|auto>", description = "Мажорная версия или auto")
        String major;

        @Override
        public Integer call() {
            Config config = services().config();
            if ("auto".equalsIgnoreCase(major)) {
                services().home().saveConfig(config.withDefaultJava(null));
                Console.ok("Java по умолчанию сброшена в auto (самая новая установленная)");
                return 0;
            }
            int version = JavaResolver.parseMajor(major);
            boolean installed = services().installedJavas().find(version).isPresent();
            services().home().saveConfig(config.withDefaultJava(version));
            Console.ok("Java по умолчанию: " + version);
            if (!installed) {
                Console.warn("JDK " + version + " не установлен в javas/. Поставить: serverloader java install " + version);
            }
            return 0;
        }
    }

    @Command(name = "path", description = "Путь к java выбранной версии")
    static final class JavaPath extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<major|path>", description = "Мажорная версия, путь или auto")
        String major;

        @Override
        public Integer call() {
            JavaResolver.Choice choice = services().javaResolver().resolve(major, null);
            Console.line(choice.runtime().executable().toString());
            return 0;
        }
    }
}
