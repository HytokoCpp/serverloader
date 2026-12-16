package io.serverloader.cli;

import io.serverloader.meta.CoreProvider;
import io.serverloader.server.ServerInstaller;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code update}: меняет только jar ядра и server.json; мир, конфиги и плагины не трогает. */
@Command(name = "update", description = "Обновить jar ядра до последнего билда/загрузчика")
public final class UpdateCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
    private String name;

    @Option(names = "--build", paramLabel = "<N>", description = "Конкретный билд (Paper/Purpur) или загрузчик (Fabric)")
    private String build;

    @Override
    public Integer call() {
        ServerRegistry.Entry entry = requireManagedServer(name);
        ServerManifest manifest = entry.manifest();
        if (manifest.isAdopted()) {
            throw new ServerLoaderException("Сервер " + name + " принят через adopt: update не меняет"
                    + " чужой jar ядра. Обновление ядра — вручную в " + entry.layout().dir());
        }
        ServerInstaller installer = services().installer();
        ServerInstaller.Result result = installer.update(entry.layout(), manifest, build);

        if (!result.changed()) {
            Console.ok("Сервер " + name + " уже на последнем билде: " + manifest.core().id() + " "
                    + manifest.core().version() + " build " + manifest.core().buildOrDash());
        } else {
            Console.ok("Сервер " + name + " обновлён: " + manifest.core().buildOrDash()
                    + " → " + result.artifact().buildOrDash() + " (" + result.artifact().version() + ")");
            Console.info("файл: " + entry.layout().jarFile(result.manifest().jarFile()));
        }

        CoreProvider provider = services().providers().get(manifest.core().id());
        String newer = installer.newerVersionHint(provider, result.manifest());
        if (newer != null) {
            Console.line("");
            Console.warn("Доступна новая версия Minecraft: " + newer
                    + " (установлена " + result.manifest().core().version() + ")");
            Console.info("update меняет только jar в рамках текущей версии."
                    + " Для перехода: serverloader create <имя> --core "
                    + manifest.core().id() + " --version " + newer);
        }
        return 0;
    }
}
