package io.serverloader.meta.source;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.meta.fabric.FabricMeta;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fabric: версии игры и загрузчика из meta.fabricmc.net, серверный jar собирает официальный
 * инсталлятор из Maven Fabric. Готового jar в meta больше нет — эндпоинт
 * {@code /v2/versions/loader/{game}/{loader}/server/jar} отвечает 404.
 */
public final class FabricSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;

    public FabricSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        return FabricMeta.parseGameVersions(http.getString(definition.versions().url()));
    }

    @Override
    public List<String> listBuilds(String version) {
        return loaderVersions(version);
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        List<String> loaders = loaderVersions(version);
        String loader = build == null || build.isBlank()
                ? loaders.getFirst()
                : loaders.stream().filter(candidate -> candidate.equals(build.trim())).findFirst()
                        .orElseThrow(() -> new ServerLoaderException("У " + definition.name() + " для " + version
                                + " нет загрузчика " + build + ". Последний: " + loaders.getFirst()));
        InstallKind kind = definition.install();
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("version", version);
        variables.put("build", loader);
        variables.put("loader", loader);
        String installerVersion = null;
        if (kind != InstallKind.PROFILE_INSTALLER) {
            installerVersion = FabricMeta.parseInstallerVersion(
                    http.getString(definition.source().get("maven") + "/maven-metadata.xml"));
            variables.put("installerVersion", installerVersion);
        }
        String url = Templates.expand(definition.artifact().template(), variables);
        Checksum checksum = kind == InstallKind.PROFILE_INSTALLER ? null : sidecarChecksum(url);
        String fileName = definition.artifact().fileName() != null
                ? Templates.expand(definition.artifact().fileName(), variables)
                : "fabric-installer-" + installerVersion + ".jar";
        return new CoreArtifact(version, loader, url, checksum, fileName,
                definition.javaRequirement().resolve(version), kind);
    }

    private Checksum sidecarChecksum(String url) {
        if (!definition.checksum().enabled() || definition.checksum().suffix() == null) {
            return null;
        }
        String body = http.getString(url + definition.checksum().suffix()).trim();
        String value = body.split("\\s+")[0].toLowerCase(Locale.ROOT);
        if (value.length() < 32) {
            throw new ServerLoaderException("Не удалось прочитать контрольную сумму " + definition.id()
                    + " по адресу " + url + definition.checksum().suffix());
        }
        return new Checksum(Checksum.Algorithm.fromId(definition.checksum().algo()), value);
    }

    private List<String> loaderVersions(String version) {
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("version", version);
        String template = definition.versions().template() != null
                ? definition.versions().template()
                : definition.source().get("meta") + "/versions/loader/{version}";
        List<String> loaders = FabricMeta.parseLoaderVersions(http.getString(Templates.expand(template, variables)));
        if (loaders.isEmpty()) {
            throw new ServerLoaderException("У " + definition.name() + " нет серверного загрузчика для " + version
                    + ". Проверьте версию: serverloader cores versions " + definition.id());
        }
        return loaders;
    }
}
