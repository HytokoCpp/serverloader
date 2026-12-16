package io.serverloader.meta.source;

import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.meta.mojang.MojangManifest;
import io.serverloader.meta.mojang.MojangVersionDetail;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import java.util.List;
import java.util.Map;

/** Vanilla: version_manifest_v2.json → json версии → downloads.server (url + sha1). */
public final class MojangSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;
    private MojangManifest manifest;

    public MojangSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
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
        return latest != null ? latest : CoreProvider.super.latestVersion();
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        MojangManifest.Version entry = manifest().findRelease(version);
        MojangVersionDetail detail = MojangVersionDetail.parse(http.getString(entry.url()));
        String url = Templates.expand(definition.artifact().template(),
                Map.of("serverUrl", detail.serverUrl(), "version", version));
        int javaMajor = definition.javaRequirement().resolve(version);
        if (detail.javaMajor() != null) {
            javaMajor = detail.javaMajor();
        }
        return new CoreArtifact(version, null, url,
                Checksum.sha1(detail.serverSha1()),
                filename(version),
                javaMajor,
                InstallKind.JAR);
    }

    private String filename(String version) {
        String templateName = definition.artifact().fileName();
        return templateName != null && !templateName.isBlank()
                ? Templates.expand(templateName, Map.of("version", version))
                : "minecraft_server-" + version + ".jar";
    }

    public MojangManifest manifest() {
        if (manifest == null) {
            manifest = MojangManifest.parse(http.getString(definition.versions().url()));
        }
        return manifest;
    }
}
