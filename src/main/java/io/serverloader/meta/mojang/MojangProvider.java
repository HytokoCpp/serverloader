package io.serverloader.meta.mojang;

import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreId;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.meta.JavaRequirement;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import io.serverloader.util.Versions;
import java.util.List;

/** Vanilla: version_manifest_v2.json → json версии → downloads.server (url + sha1). */
public final class MojangProvider implements CoreProvider {

    private static final String MANIFEST_URL = "https://launchermeta.mojang.com/mc/game/version_manifest_v2.json";

    private final Http http;
    private MojangManifest manifest;

    public MojangProvider(Http http) {
        this.http = http;
    }

    @Override
    public CoreId id() {
        return CoreId.VANILLA;
    }

    @Override
    public List<String> listVersions() {
        return manifest().releases().stream().map(MojangManifest.Version::id).toList();
    }

    @Override
    public List<String> listBuilds(String version) {
        return List.of();
    }

    @Override
    public boolean supportsBuilds() {
        return false;
    }

    @Override
    public String latestVersion() {
        String latest = manifest().latestRelease();
        if (latest == null) {
            return CoreProvider.super.latestVersion();
        }
        return latest;
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        MojangManifest.Version entry = manifest().findRelease(version);
        MojangVersionDetail detail = MojangVersionDetail.parse(http.getString(entry.url()));
        int javaMajor = detail.javaMajor() != null
                ? detail.javaMajor()
                : JavaRequirement.forMinecraft(version);
        return new CoreArtifact(
                version,
                null,
                detail.serverUrl(),
                Checksum.sha1(detail.serverSha1()),
                "minecraft_server-" + version + ".jar",
                javaMajor,
                InstallKind.JAR);
    }

    public MojangManifest manifest() {
        if (manifest == null) {
            manifest = MojangManifest.parse(http.getString(MANIFEST_URL));
        }
        return manifest;
    }

    /** Сравнение версий нужно для подсказки «вышла новая версия» в update. */
    public static int compareVersions(String left, String right) {
        return Versions.compare(left, right);
    }
}
