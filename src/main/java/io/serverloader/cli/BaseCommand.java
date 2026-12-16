package io.serverloader.cli;

import io.serverloader.home.ServerLoaderHome;
import io.serverloader.server.ServerRegistry;
import java.util.concurrent.Callable;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

/** Общая база команд: доступ к зависимостям и поиск сервера по имени. */
public abstract class BaseCommand implements Callable<Integer> {

    @Spec
    protected CommandSpec spec;

    protected Services services() {
        return ((ServerLoaderCli) spec.root().userObject()).services();
    }

    protected ServerLoaderHome home() {
        return services().home();
    }

    protected ServerRegistry.Entry requireServer(String name) {
        return services().registry().find(name)
                .orElseThrow(() -> new ServerLoaderException("Сервер '" + name + "' не найден.\n"
                        + "Что есть: serverloader list"));
    }

    protected ServerRegistry.Entry requireManagedServer(String name) {
        ServerRegistry.Entry entry = requireServer(name);
        if (!entry.managed()) {
            throw new ServerLoaderException("Папка " + entry.layout().dir()
                    + " не управляется утилитой (нет server.json).\n"
                    + "Создайте свой сервер: serverloader create <имя> --core paper --version latest");
        }
        return entry;
    }
}
