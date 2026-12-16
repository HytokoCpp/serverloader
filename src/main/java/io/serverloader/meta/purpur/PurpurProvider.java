package io.serverloader.meta.purpur;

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
 * Purpur: api.purpurmc.org/v2. Отдельного sha256 у проекта нет — контрольная сумма md5,
 * её забираем из описания конкретного билда перед скачиванием.
 */
public final class PurpurProvider implements CoreProvider {

    private static final String API = "https://api.purpurmc.org/v2/purpur";

    private final Http http;

    public PurpurProvider(Http http) {
        this.http = http;
    }

    @Override
    public CoreId id() {
        return CoreId.PURPUR;
    }

    @Override
    public List<String> listVersions() {
        return PurpurBuilds.parseVersions(http.getString(API));
    }

    @Override
    public List<String> listBuilds(String version) {
        return PurpurBuilds.parseBuildIds(http.getString(API + "/" + version));
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        String buildsBody = http.getString(API + "/" + version);
        List<String> builds = PurpurBuilds.parseBuildIds(buildsBody);
        if (builds.isEmpty()) {
            throw new ServerLoaderException("У Purpur " + version + " нет билдов");
        }
        String chosen = build == null || build.isBlank()
                ? builds.getFirst()
                : builds.stream().filter(id -> id.equals(build.trim())).findFirst()
                        .orElseThrow(() -> new ServerLoaderException(
                                "Билд " + build + " не найден, последний: " + builds.getFirst()));
        String buildBody = http.getString(API + "/" + version + "/" + chosen);
        String md5 = PurpurBuilds.parseMd5(buildBody);
        return new CoreArtifact(
                version,
                chosen,
                API + "/" + version + "/" + chosen + "/download",
                Checksum.md5(md5),
                "purpur-" + version + "-" + chosen + ".jar",
                JavaRequirement.forMinecraft(version),
                InstallKind.JAR);
    }
}
