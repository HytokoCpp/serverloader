package io.serverloader.javaenv;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.Config;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Выбор Java по приоритету из спецификации:
 * явный --java → требование ядра → config.json defaultJava → самая новая установленная → системная из PATH.
 * Если нужной версии нет, это не ошибка запуска «наглухо»: сообщение подсказывает {@code java install <major>}.
 */
public final class JavaResolver {

    public enum Source {
        EXPLICIT("--java"),
        CORE("требует ядро"),
        CONFIG("config.json"),
        INSTALLED("установленная"),
        SYSTEM("системная");

        private final String label;

        Source(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Choice(JavaRuntime runtime, Source source, String note) {

        public String describe() {
            return runtime.display() + " (" + source.label() + (note == null ? "" : ", " + note) + ")";
        }
    }

    private final InstalledJavas installed;
    private final Config config;
    private final Supplier<Optional<JavaRuntime>> systemJava;

    public JavaResolver(InstalledJavas installed, Config config) {
        this(installed, config, JavaRuntime::findOnPath);
    }

    JavaResolver(InstalledJavas installed, Config config, Supplier<Optional<JavaRuntime>> systemJava) {
        this.installed = installed;
        this.config = config;
        this.systemJava = systemJava;
    }

    public Choice resolve(String explicit, Integer requiredMajor) {
        if (explicit != null && !explicit.isBlank() && !"auto".equalsIgnoreCase(explicit)) {
            return fromExplicit(explicit);
        }
        if (requiredMajor != null) {
            Optional<JavaRuntime> exact = installed.find(requiredMajor);
            if (exact.isPresent()) {
                return new Choice(exact.get(), Source.CORE, null);
            }
            Optional<JavaRuntime> newer = installed.newestAtLeast(requiredMajor);
            if (newer.isPresent()) {
                return new Choice(newer.get(), Source.CORE, "ядро просит " + requiredMajor + ", взят более новый");
            }
            Optional<JavaRuntime> system = systemJava.get().filter(runtime -> runtime.major() >= requiredMajor);
            if (system.isPresent()) {
                return new Choice(system.get(), Source.SYSTEM, "ядро просит " + requiredMajor
                        + ", в javas/ нужной версии нет");
            }
            throw missingJava(requiredMajor);
        }
        if (config.defaultJava() != null) {
            Optional<JavaRuntime> configured = installed.find(config.defaultJava());
            if (configured.isPresent()) {
                return new Choice(configured.get(), Source.CONFIG, null);
            }
        }
        Optional<JavaRuntime> newest = installed.newest();
        if (newest.isPresent()) {
            return new Choice(newest.get(), Source.INSTALLED, null);
        }
        Optional<JavaRuntime> system = systemJava.get();
        if (system.isPresent()) {
            return new Choice(system.get(), Source.SYSTEM, "в javas/ пусто");
        }
        throw new ServerLoaderException("Java не найдена ни в javas/, ни в PATH.\n"
                + "Поставьте её командой: serverloader java install 25");
    }

    /**
     * Java в допустимом диапазоне: BuildTools отказывается работать на чужой версии
     * («эта версия требует Java 21-22, а вы запустили 25»), поэтому берём ближайшую к минимуму
     * из диапазона. Если явный --java вне диапазона — понятная ошибка, а не непонятный отказ сборки.
     */
    public Choice resolveRange(String explicit, int minMajor, int maxMajor) {
        if (explicit != null && !explicit.isBlank() && !"auto".equalsIgnoreCase(explicit)) {
            Choice choice = fromExplicit(explicit);
            if (choice.runtime().major() >= minMajor && choice.runtime().major() <= maxMajor) {
                return choice;
            }
            throw new ServerLoaderException("Для сборки нужна Java " + rangeLabel(minMajor, maxMajor)
                    + ", а --java указывает на Java " + choice.runtime().major() + ".\n"
                    + "Поставьте подходящую: serverloader java install " + minMajor + " или уберите --java");
        }
        Optional<JavaRuntime> fromInstalled = this.installed.list().stream()
                .filter(runtime -> runtime.major() >= minMajor && runtime.major() <= maxMajor)
                .min(java.util.Comparator.comparingInt(JavaRuntime::major));
        if (fromInstalled.isPresent()) {
            return new Choice(fromInstalled.get(), Source.CORE, null);
        }
        Optional<JavaRuntime> system = systemJava.get()
                .filter(runtime -> runtime.major() >= minMajor && runtime.major() <= maxMajor);
        if (system.isPresent()) {
            return new Choice(system.get(), Source.SYSTEM, "из PATH");
        }
        throw new ServerLoaderException("Для сборки нужна Java " + rangeLabel(minMajor, maxMajor)
                + ", но в javas/ и в PATH её нет.\nПоставьте её: serverloader java install " + minMajor);
    }

    private static String rangeLabel(int minMajor, int maxMajor) {
        return minMajor == maxMajor ? Integer.toString(minMajor) : minMajor + "-" + maxMajor;
    }

    public Choice fromExplicit(String explicit) {
        String trimmed = explicit.trim();
        if (trimmed.matches("\\d+")) {
            int major = Integer.parseInt(trimmed);
            Optional<JavaRuntime> found = installed.find(major);
            if (found.isPresent()) {
                return new Choice(found.get(), Source.EXPLICIT, null);
            }
            Optional<JavaRuntime> system = systemJava.get().filter(runtime -> runtime.major() == major);
            if (system.isPresent()) {
                return new Choice(system.get(), Source.SYSTEM, "--java " + major + ", из PATH");
            }
            throw missingJava(major);
        }
        Path path = Path.of(trimmed).toAbsolutePath().normalize();
        Path home;
        if (Files.isDirectory(path) && Files.isRegularFile(JavaRuntime.javaExecutable(path))) {
            home = path;
        } else if (Files.isRegularFile(path)) {
            home = path.getParent().getParent();
        } else {
            throw new ServerLoaderException("По пути '" + trimmed + "' нет ни JDK, ни java");
        }
        return new Choice(JavaRuntime.of(home), Source.EXPLICIT, null);
    }

    public static ServerLoaderException missingJava(int major) {
        return new ServerLoaderException("Нужна Java " + major + ", но в javas/ и в PATH её нет.\n"
                + "Поставьте её: serverloader java install " + major
                + "\nили укажите другую: --java <major|путь к JDK>");
    }

    public static int parseMajor(String value) {
        if (value == null || value.isBlank()) {
            throw new ServerLoaderException("Версия Java не указана");
        }
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        if (trimmed.startsWith("jdk")) {
            trimmed = trimmed.substring(3);
        }
        if (!trimmed.matches("\\d+")) {
            throw new ServerLoaderException("Номер версии Java ожидается числом, получено: " + value);
        }
        return Integer.parseInt(trimmed);
    }
}
