package io.serverloader.cli;

import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code cores}: каталог ядер и их версии. */
@Command(name = "cores", description = "Каталог серверных ядер",
        subcommands = {CoresCommand.CoresList.class, CoresCommand.CoresVersions.class})
public final class CoresCommand implements Runnable {

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    @Command(name = "list", description = "Все ядра каталога: семейство, статус, источник")
    static final class CoresList extends BaseCommand implements Callable<Integer> {

        @Option(names = "--family", paramLabel = "<family>", description = "Только одно семейство")
        String family;

        @Option(names = "--available", description = "Скрыть недоступные и требующие сборки")
        boolean onlyAvailable;

        @Override
        public Integer call() {
            List<CoreDefinition> definitions = services().providers().catalog().all().stream()
                    .filter(definition -> !onlyAvailable || definition.available())
                    .toList();
            List<String> headers = List.of("ID", "НАЗВАНИЕ", "СЕМЕЙСТВО", "СТАТУС", "ИСТОЧНИК", "ПОСЛЕДНЯЯ");
            List<List<String>> rows = new ArrayList<>();
            for (CoreDefinition definition : definitions) {
                if (family != null && !family.equalsIgnoreCase(definition.family())) {
                    continue;
                }
                String status = definition.status().label();
                String latest = "-";
                if (definition.available()) {
                    try {
                        latest = services().providers().get(definition.id()).latestVersion();
                    } catch (RuntimeException e) {
                        status = "недоступно";
                        latest = e.getMessage() == null ? "?" : firstLine(e.getMessage());
                    }
                }
                rows.add(List.of(definition.id(), definition.name(), definition.family(), status,
                        definition.sourceType().id(), latest));
            }
            Console.table(headers, rows);
            Console.line("");
            Console.line("Каталог: src/main/resources/cores.json, как добавить ядро — docs/cores.md");
            return 0;
        }

        private static String firstLine(String value) {
            String line = value.lines().findFirst().orElse("");
            return line.length() > 60 ? line.substring(0, 57) + "..." : line;
        }
    }

    @Command(name = "versions", description = "Версии конкретного ядра (по умолчанию 20 последних)")
    static final class CoresVersions extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<core>", description = "Идентификатор ядра из каталога")
        String core;

        @Option(names = "--all", description = "Показать все версии")
        boolean all;

        @Override
        public Integer call() {
            CoreProvider provider = services().providers().get(core);
            CoreDefinition definition = provider.definition();
            if (!definition.available()) {
                throw new ServerLoaderException(definition.name() + " недоступен: "
                        + (definition.notes() == null ? "нет источника" : definition.notes())
                        + "\nСписок рабочих ядер: serverloader cores list --available");
            }
            List<String> versions = provider.listVersions();
            int limit = all ? versions.size() : Math.min(20, versions.size());
            Console.line(definition.name() + ": " + versions.size() + " версий");
            for (int i = 0; i < limit; i++) {
                Console.line("  " + versions.get(i) + (i == 0 ? "   (последняя)" : ""));
            }
            if (limit < versions.size()) {
                Console.line("  ... и ещё " + (versions.size() - limit) + " (--all, чтобы показать все)");
            }
            return 0;
        }
    }
}
