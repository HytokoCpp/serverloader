package io.serverloader.cli;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

class CompletionScriptsTest {

    private static CommandLine cli() {
        return new CommandLine(new ServerLoaderCli());
    }

    @Test
    void bashMentionsEveryTopLevelCommandAndNewCommands() {
        String script = CompletionScripts.bash(cli().getCommandSpec());
        List<String> commands = cli().getSubcommands().keySet().stream().toList();

        assertTrue(script.startsWith("#!/usr/bin/env bash"));
        assertTrue(script.contains("complete -F _serverloader serverloader"));
        for (String command : commands) {
            assertTrue(script.contains("\"" + command + "\")"), command);
        }
        assertTrue(script.contains("\"get\")"));
        assertTrue(script.contains("completion"));
    }

    @Test
    void zshAndFishAreGeneratedFromTheSameTree() {
        CommandLine cli = cli();
        String zsh = CompletionScripts.zsh(cli.getCommandSpec());
        String fish = CompletionScripts.fish(cli.getCommandSpec());

        assertTrue(zsh.startsWith("#compdef serverloader"));
        assertTrue(zsh.contains("'props:"));
        assertTrue(zsh.contains("'worlds:"));
        assertTrue(fish.contains("complete -c serverloader -f"));
        assertTrue(fish.contains("-a 'completion'"));
        assertTrue(fish.contains("-a 'get'"));
    }
}
