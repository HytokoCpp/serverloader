package io.serverloader;

/**
 * Точка входа загрузчика. Пока печатает только версию и подсказку:
 * набор команд CLI согласуется отдельно, чтобы не зафиксировать UX раньше времени.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        System.out.println("ServerLoader " + Version.display());
        System.out.println("Команды CLI ещё не подключены. См. README.md.");
    }
}
