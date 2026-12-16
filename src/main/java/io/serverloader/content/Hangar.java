package io.serverloader.content;

import java.util.List;
import java.util.Map;

/** Минимальный набор Hangar API; тесты подменяют реализацию и парсят фикстуры. */
public interface Hangar {

    List<Project> search(String query, int limit);

    Project project(String slug);

    List<Version> versions(String slug, String platform, String gameVersion, boolean releaseOnly);

    Version version(String slug, String version);

    record Project(String id, String slug, String title, String description, String category,
                   int downloads, Map<String, List<String>> platforms) {

        public Project {
            platforms = platforms == null ? Map.of() : Map.copyOf(platforms);
        }

        public boolean supports(String platform) {
            return platform != null && platforms.containsKey(platform);
        }
    }

    record Version(String id, String name, String channel, Map<String, List<String>> gameVersions,
                   Map<String, Download> downloads, List<Dependency> dependencies) {

        public Version {
            gameVersions = gameVersions == null ? Map.of() : Map.copyOf(gameVersions);
            downloads = downloads == null ? Map.of() : Map.copyOf(downloads);
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
        }

        public Download download(String platform) {
            return downloads.get(platform);
        }

        public List<String> gameVersions(String platform) {
            return gameVersions.getOrDefault(platform, List.of());
        }
    }

    record Download(String url, String filename, long size, String sha256) {
    }

    record Dependency(String name, Integer projectId, boolean required, String platform) {

        public Dependency(String name, Integer projectId, boolean required) {
            this(name, projectId, required, null);
        }
    }
}
