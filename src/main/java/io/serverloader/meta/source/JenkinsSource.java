package io.serverloader.meta.source;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.net.Http;
import io.serverloader.util.Json;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ядра, которые собираются на Jenkins (например Pufferfish на ci.pufferfish.host).
 * Версии берутся из каталога: у Jenkins нет понятия версии игры, только job-ы вроде
 * {@code Pufferfish-1.21}, поэтому соответствие «версия → job» описано в каталоге.
 * Билды — успешные сборки этого job-а.
 */
public final class JenkinsSource implements CoreProvider {

    private static final String TREE = "/api/json?tree=builds%5Bnumber,result,artifacts%5BfileName,relativePath%5D%5D";

    private final CoreDefinition definition;
    private final Http http;

    public JenkinsSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    public record Build(int number, String result, List<Artifact> artifacts) {
    }

    public record Artifact(String fileName, String relativePath) {

        public String path() {
            return relativePath == null || relativePath.isBlank() ? fileName : relativePath;
        }
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        if (definition.versions().buildsMode()) {
            return successfulBuilds(definition.source().get("job")).stream()
                    .map(build -> Integer.toString(build.number()))
                    .toList();
        }
        Map<String, String> jobs = definition.versions().jobs();
        if (jobs.isEmpty()) {
            throw new ServerLoaderException("В каталоге у " + definition.id()
                    + " нет versions.jobs: для Jenkins источник версий задаётся каталогом");
        }
        return List.copyOf(jobs.keySet());
    }

    @Override
    public String latestVersion() {
        return listVersions().stream().findFirst()
                .orElseThrow(() -> new ServerLoaderException("У " + definition.name() + " нет успешных сборок"));
    }

    @Override
    public List<String> listBuilds(String version) {
        if (definition.versions().buildsMode()) {
            return List.of(version);
        }
        return successfulBuilds(version).stream().map(build -> Integer.toString(build.number())).toList();
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        String requestedBuild = definition.versions().buildsMode()
                ? (build == null || build.isBlank() ? version : build)
                : build;
        List<Build> builds = successfulBuilds(jobFor(version));
        if (builds.isEmpty()) {
            throw new ServerLoaderException("У " + definition.name() + " " + version
                    + " нет успешных сборок с файлом ядра");
        }
        Build chosen = requestedBuild == null || requestedBuild.isBlank()
                ? builds.getFirst()
                : builds.stream().filter(candidate -> Integer.toString(candidate.number()).equals(requestedBuild.trim()))
                        .findFirst()
                        .orElseThrow(() -> new ServerLoaderException("Сборки " + requestedBuild + " нет. Последняя: "
                                + builds.getFirst().number()));
        Artifact artifact = chooseArtifact(chosen);
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("base", base());
        variables.put("job", jobFor(version));
        variables.put("build", Integer.toString(chosen.number()));
        variables.put("file", artifact.path());
        variables.put("version", version);
        return new CoreArtifact(version, Integer.toString(chosen.number()),
                Templates.expand(definition.artifact().template(), variables),
                null,
                artifact.fileName(),
                definition.javaRequirement().resolve(version),
                InstallKind.JAR);
    }

    private Artifact chooseArtifact(Build build) {
        String name = Templates.pick(build.artifacts().stream().map(Artifact::fileName).toList(),
                definition.artifact().assetRegex(), "артефактами сборки " + build.number());
        return build.artifacts().stream()
                .filter(artifact -> artifact.fileName().equals(name))
                .findFirst()
                .orElseThrow(() -> new ServerLoaderException("Артефакт " + name + " пропал из ответа Jenkins"));
    }

    private List<Build> successfulBuilds(String job) {
        String url = base() + "/job/" + job + TREE;
        return parseBuilds(http.getString(url), definition.artifact().assetRegex(), definition.id());
    }

    /** Разбор ответа Jenkins вынесен отдельно, чтобы проверяться на фикстуре без сети. */
    public static List<Build> parseBuilds(String body, String assetRegex, String coreId) {
        JsonElement root = Json.parseAny(body);
        if (!root.isJsonObject()) {
            throw new ServerLoaderException("Jenkins вернул не JSON для " + coreId);
        }
        JsonArray builds = root.getAsJsonObject().has("builds")
                ? root.getAsJsonObject().getAsJsonArray("builds") : new JsonArray();
        List<Build> result = new ArrayList<>();
        for (JsonElement element : builds) {
            JsonObject build = element.getAsJsonObject();
            String buildResult = Json.string(build, "result");
            if (!"SUCCESS".equalsIgnoreCase(buildResult)) {
                continue;
            }
            List<Artifact> artifacts = new ArrayList<>();
            JsonArray artifactsJson = build.has("artifacts") ? build.getAsJsonArray("artifacts") : new JsonArray();
            for (JsonElement artifactElement : artifactsJson) {
                JsonObject artifact = artifactElement.getAsJsonObject();
                artifacts.add(new Artifact(Json.requiredString(artifact, "fileName"),
                        Json.string(artifact, "relativePath")));
            }
            boolean matches = assetRegex == null
                    || artifacts.stream().anyMatch(artifact -> artifact.fileName().matches(assetRegex));
            if (!matches) {
                continue;
            }
            result.add(new Build(Json.intValue(build, "number", -1), buildResult, List.copyOf(artifacts)));
        }
        result.sort(Comparator.comparingInt(Build::number).reversed());
        return result;
    }

    private String jobFor(String version) {
        if (definition.versions().buildsMode()) {
            String single = definition.source().get("job");
            if (single == null || single.isBlank()) {
                throw new ServerLoaderException("В каталоге у " + definition.id() + " нет source.job");
            }
            return single;
        }
        String job = definition.versions().jobs().get(version);
        if (job == null) {
            Map<String, String> sorted = new LinkedHashMap<>(definition.versions().jobs());
            throw new ServerLoaderException("У " + definition.name() + " нет версии " + version
                    + ". Доступны: " + String.join(", ", sorted.keySet()));
        }
        return job;
    }

    private String base() {
        String base = definition.source().get("base");
        if (base == null || base.isBlank()) {
            throw new ServerLoaderException("В каталоге у " + definition.id() + " нет source.base");
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    public static String normalizeResult(String result) {
        return result == null ? "" : result.toUpperCase(Locale.ROOT);
    }
}
