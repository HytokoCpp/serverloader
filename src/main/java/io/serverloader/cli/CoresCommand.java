package io.serverloader.cli;

import io.serverloader.meta.CoreId;
import io.serverloader.meta.CoreProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code cores}: какие ядра известны и какие у них версии. */
@Command(name = "cores", description = "Доступные серверные ядра",
        subcommands = {CoresCommand.CoresList.class, CoresCommand.CoresVersions.class})
public final class CoresCommand implements Runnable {

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    @Command(name = "list", description = "Все ядра и их последние версии")
    static final class CoresList extends BaseCommand implements Callable<Integer> {

        @Override
        public Integer call() {
            List<String> headers = List.of("ID", "НАЗВАНИЕ", "ПОСЛЕДНЯЯ ВЕРСИЯ", "ЧТО ЭТО");
            List<List<String>> rows = new ArrayList<>();
            for (CoreId core : CoreId.all()) {
                String latest;
                try {
                    latest = services().providers().get(core).latestVersion();
                } catch (RuntimeException e) {
                    latest = "? (" + e.getMessage() + ")";
                }
                rows.add(List.of(core.id(), core.displayName(), latest, core.description()));
            }
            Console.table(headers, rows);
            return 0;
        }
    }

    @Command(name = "versions", description = "Версии конкретного ядра (по умолчанию 20 последних)")
    static final class CoresVersions extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<core>", description = "Ядро: vanilla, paper, purpur, fabric, velocity")
        String core;

        @Option(names = "--all", description = "Показать все версии")
        boolean all;

        @Override
        public Integer call() {
            CoreProvider provider = services().providers().get(CoreId.require(core));
            List<String> versions = provider.listVersions();
            int limit = all ? versions.size() : Math.min(20, versions.size());
            Console.line(provider.id().displayName() + ": " + versions.size() + " версий");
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
