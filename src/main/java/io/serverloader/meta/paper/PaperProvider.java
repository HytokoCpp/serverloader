package io.serverloader.meta.paper;

import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreId;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.meta.JavaRequirement;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import io.serverloader.util.Versions;
import java.util.List;

/**
 * Paper и Velocity из одного API: {@code https://fill.papermc.io/v3/projects/{project}/...}.
 * Старый v2 (api.papermc.io/v2) отвечает 410 sunset, поэтому используется только v3.
 */
public final class PaperProvider implements CoreProvider {

    private static final String API = "https://fill.papermc.io/v3/projects/";

    private final Http http;
    private final CoreId coreId;
    private final String project;

    public PaperProvider(Http http, CoreId coreId, String project) {
        this.http = http;
        this.coreId = coreId;
        this.project = project;
    }

    public static PaperProvider paper(Http http) {
        return new PaperProvider(http, CoreId.PAPER, "paper");
    }

    public static PaperProvider velocity(Http http) {
        return new PaperProvider(http, CoreId.VELOCITY, "velocity");
    }

    @Override
    public CoreId id() {
        return coreId;
    }

    @Override
    public List<String> listVersions() {
        String body = http.getString(API + project);
        return PaperBuilds.parseVersions(body).stream().filter(Versions::isStable).toList();
    }

    @Override
    public List<String> listBuilds(String version) {
        return builds(version).stream().map(build -> Integer.toString(build.id())).toList();
    }

    @Override
    public String latestVersion() {
        return listVersions().stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("PaperMC не отдал версий для " + project));
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        List<PaperBuilds.Build> builds = builds(version);
        PaperBuilds.Build chosen = choose(builds, build);
        int javaMajor = coreId == CoreId.VELOCITY
                ? JavaRequirement.forVelocity(version)
                : JavaRequirement.forMinecraft(version);
        return new CoreArtifact(
                version,
                Integer.toString(chosen.id()),
                chosen.url(),
                Checksum.sha256(chosen.sha256()),
                chosen.fileName(),
                javaMajor,
                InstallKind.JAR);
    }

    private List<PaperBuilds.Build> builds(String version) {
        String body = http.getString(API + project + "/versions/" + version + "/builds");
        List<PaperBuilds.Build> builds = PaperBuilds.parse(body);
        if (builds.isEmpty()) {
            throw new io.serverloader.cli.ServerLoaderException(
                    "У " + project + " " + version + " нет ни одного билда");
        }
        return builds;
    }

    private static PaperBuilds.Build choose(List<PaperBuilds.Build> builds, String requested) {
        if (requested != null && !requested.isBlank()) {
            try {
                int id = Integer.parseInt(requested.trim());
                return builds.stream()
                        .filter(build -> build.id() == id)
                        .findFirst()
                        .orElseThrow(() -> new io.serverloader.cli.ServerLoaderException(
                                "Билд " + id + " не найден. Последний: "
                                        + builds.getFirst().id()));
            } catch (NumberFormatException e) {
                throw new io.serverloader.cli.ServerLoaderException(
                        "Номер билда ожидается числом, получено: " + requested);
            }
        }
        return builds.stream()
                .filter(PaperBuilds.Build::isStable)
                .findFirst()
                .orElse(builds.getFirst());
    }
}
