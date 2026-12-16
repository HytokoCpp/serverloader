package io.serverloader.cli;

import java.util.Locale;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code completion}: печатает скрипт автодополнения для bash, zsh или fish. */
@Command(name = "completion", description = "Скрипт автодополнения: bash, zsh или fish")
public final class CompletionCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<bash|zsh|fish>", description = "Оболочка")
    private String shell;

    @Override
    public Integer call() {
        String normalized = shell.toLowerCase(Locale.ROOT);
        String script = switch (normalized) {
            case "bash" -> CompletionScripts.bash(spec.root());
            case "zsh" -> CompletionScripts.zsh(spec.root());
            case "fish" -> CompletionScripts.fish(spec.root());
            default -> throw new ServerLoaderException("Оболочка '" + shell
                    + "': поддерживаются bash, zsh и fish");
        };
        Console.line(script);
        return 0;
    }
}
