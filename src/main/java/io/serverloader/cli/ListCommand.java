package io.serverloader.cli;

import io.serverloader.run.ProcessControl;
import io.serverloader.server.ServerRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;

/** {@code list}: свои серверы таблицей и отдельно папки, которые утилита не ведёт. */
@Command(name = "list", description = "Список серверов")
public final class ListCommand extends BaseCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        List<ServerRegistry.Entry> entries = services().registry().all();
        List<String> headers = List.of("ИМЯ", "ИСТОЧНИК", "ЯДРО", "ВЕРСИЯ", "BUILD", "JAVA", "ПРОФИЛЬ", "СТАТУС");
        List<List<String>> rows = new ArrayList<>();
        List<String> unmanaged = new ArrayList<>();
        for (ServerRegistry.Entry entry : entries) {
            if (!entry.managed()) {
                unmanaged.add(entry.name() + "  " + entry.layout().dir());
                continue;
            }
            var manifest = entry.manifest();
            rows.add(List.of(
                    entry.name(),
                    entry.adopted() ? "принят" : "наш",
                    manifest.core() == null ? "-" : manifest.core().id(),
                    manifest.core() == null ? "-" : manifest.core().version(),
                    manifest.core() == null ? "-" : manifest.core().buildOrDash(),
                    manifest.profile(null).java(),
                    manifest.defaultProfile(),
                    ProcessControl.isRunning(entry.layout()) ? "работает" : "остановлен"));
        }
        if (rows.isEmpty()) {
            Console.line("Серверов нет. Создать: serverloader create <имя> --core paper --version latest");
        } else {
            Console.table(headers, rows);
        }
        if (!unmanaged.isEmpty()) {
            Console.line("");
            Console.line("Не управляются утилитой (нет server.json):");
            unmanaged.forEach(line -> Console.line("  " + line));
        }
        Console.line("");
        Console.line("Дом утилиты: " + home().root());
        return 0;
    }
}
