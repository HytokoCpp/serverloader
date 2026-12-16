package io.serverloader.content;

import java.time.Instant;
import java.util.List;

/** Минимальный набор Modrinth API, который нужен каталогу контента; тесты подменяют реализацию. */
public interface Modrinth {

    List<SearchHit> search(String query, String projectType, int limit);

    Project project(String idOrSlug);

    List<Version> versions(String idOrSlug);

    default Version version(String id) {
        throw new UnsupportedOperationException("получение версии по id не поддержано");
    }

    record SearchHit(String projectId, String slug, String title, String description, int downloads,
                     String clientSide, String serverSide, List<String> categories,
                     List<String> gameVersions, List<String> projectTypes) {
    }

    record Project(String id, String slug, String title, String projectType,
                   List<String> projectTypes, String clientSide, String serverSide,
                   List<String> loaders, List<String> gameVersions, int downloads) {

        public boolean clientOnly() {
            return "required".equals(clientSide) && "unsupported".equals(serverSide);
        }
    }

    record Version(String id, String projectId, String name, String versionNumber,
                   String versionType, List<String> gameVersions, List<String> loaders,
                   Instant published, List<File> files, List<Dependency> dependencies) {

        public File primaryFile() {
            return files.stream().filter(File::primary).findFirst()
                    .orElse(files.isEmpty() ? null : files.getFirst());
        }
    }

    record File(String url, String filename, boolean primary, long size, String sha512) {
    }

    record Dependency(String versionId, String projectId, String type) {
    }
}
