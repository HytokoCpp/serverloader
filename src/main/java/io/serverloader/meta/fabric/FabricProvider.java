package io.serverloader.meta.fabric;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreId;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.meta.JavaRequirement;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import java.util.List;

/**
 * Fabric: meta.fabricmc.net отдаёт версии игры и загрузчика, а серверный jar собирается
 * официальным инсталлятором из Maven Fabric. Готового jar в meta больше нет —
 * эндпоинт {@code /v2/versions/loader/{game}/{loader}/server/jar} отвечает 404,
 * поэтому «build» для Fabric — это версия загрузчика, а установка идёт в два шага.
 */
public final class FabricProvider implements CoreProvider {

    private static final String META = "https://meta.fabricmc.net/v2";
    private static final String MAVEN = "https://maven.fabricmc.net/net/fabricmc/fabric-installer";

    private final Http http;

    public FabricProvider(Http http) {
        this.http = http;
    }

    @Override
    public CoreId id() {
        return CoreId.FABRIC;
    }

    @Override
    public List<String> listVersions() {
        return FabricMeta.parseGameVersions(http.getString(META + "/versions/game"));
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
                        .orElseThrow(() -> new ServerLoaderException(
                                "У Fabric для " + version + " нет загрузчика " + build
                                        + ". Последний: " + loaders.getFirst()));
        String installerVersion = FabricMeta.parseInstallerVersion(
                http.getString(MAVEN + "/maven-metadata.xml"));
        String installerUrl = MAVEN + "/" + installerVersion + "/fabric-installer-" + installerVersion + ".jar";
        String sha1 = http.getString(installerUrl + ".sha1").trim();
        if (sha1.length() < 40) {
            throw new ServerLoaderException("Fabric Maven не отдал sha1 инсталлятора " + installerVersion);
        }
        return new CoreArtifact(
                version,
                loader,
                installerUrl,
                Checksum.sha1(sha1.substring(0, 40)),
                "fabric-installer-" + installerVersion + ".jar",
                JavaRequirement.forMinecraft(version),
                InstallKind.FABRIC_INSTALLER);
    }

    private List<String> loaderVersions(String version) {
        List<String> loaders = FabricMeta.parseLoaderVersions(
                http.getString(META + "/versions/loader/" + version));
        if (loaders.isEmpty()) {
            throw new ServerLoaderException("У Fabric нет серверного загрузчика для " + version
                    + ". Проверьте версию: serverloader cores versions fabric");
        }
        return loaders;
    }
}
