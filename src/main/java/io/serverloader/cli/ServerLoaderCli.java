package io.serverloader.cli;

import io.serverloader.Version;
import java.nio.file.Path;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** Точка входа CLI: разбор аргументов picocli и единая обработка ошибок. */
@Command(
        name = "serverloader",
        mixinStandardHelpOptions = true,
        versionProvider = ServerLoaderCli.VersionProvider.class,
        description = "Ставит, обновляет и запускает серверы Minecraft.",
        footer = """
                Примеры:
                  serverloader setup
                  serverloader create survival --core paper --version latest --accept-eula
                  serverloader adopt /srv/mc
                  serverloader backup create survival
                  serverloader plugins search lithium
                  serverloader plugins add survival luckperms
                  serverloader service install survival --profile default
                  serverloader rcon enable survival --stop
                  serverloader cmd survival say hello
                  serverloader console survival
                  serverloader logs survival --lines 50
                  serverloader run survival
                  serverloader list
                  serverloader java install 21
                """,
        subcommands = {
                CreateCommand.class,
                AdoptCommand.class,
                BackupCommand.class,
                PluginsCommand.class,
                RconCommand.class,
                ServiceCommand.class,
                CmdCommand.class,
                ConsoleCommand.class,
                PlayersCommand.class,
                LogsCommand.class,
                RunCommand.class,
                StopCommand.class,
                RestartCommand.class,
                StatusCommand.class,
                ListCommand.class,
                UpdateCommand.class,
                ProfilesCommand.class,
                EulaCommand.class,
                JavaCommand.class,
                CoresCommand.class,
                DoctorCommand.class,
                SetupCommand.class
        })
public final class ServerLoaderCli implements Runnable {

    @Option(names = "--home", scope = CommandLine.ScopeType.INHERIT,
            description = "Корень утилиты (по умолчанию $SERVERLOADER_HOME или ~/.serverloader)")
    private Path homeOverride;

    private Services services;

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    public Services services() {
        if (services == null) {
            services = new Services(homeOverride);
        }
        return services;
    }

    public static void main(String[] args) {
        CommandLine commandLine = new CommandLine(new ServerLoaderCli());
        commandLine.setExecutionExceptionHandler((exception, command, parseResult) -> {
            if (exception instanceof ServerLoaderException slException) {
                System.err.println("Ошибка: " + slException.getMessage());
                return slException.exitCode();
            }
            System.err.println("Непредвиденная ошибка: " + exception);
            exception.printStackTrace(System.err);
            return 2;
        });
        commandLine.setParameterExceptionHandler((exception, arguments) -> {
            System.err.println("Ошибка в аргументах: " + exception.getMessage());
            System.err.println();
            exception.getCommandLine().usage(System.err);
            return 2;
        });
        int exitCode = commandLine.execute(args);
        System.exit(exitCode);
    }

    public static final class VersionProvider implements CommandLine.IVersionProvider {

        @Override
        public String[] getVersion() {
            return new String[]{"serverloader " + Version.display()};
        }
    }
}
