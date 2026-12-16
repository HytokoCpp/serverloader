package io.serverloader.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreCatalog;
import io.serverloader.meta.source.ForgeInstallerSource;
import io.serverloader.util.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Разбор готовой папки сервера для {@code adopt}: определяет ядро, версию и файл запуска по
 * библиотекам загрузчика, имени шрифта в {@code META-INF/versions.list}, манифесту и pom-файлам
 * внутри jar. Ничего не скачивает и ничего не пишет; всё, что не удалось понять, возвращает
 * списком находок, чтобы команда попросила явные флаги вместо догадки.
 */
public final class AdoptScanner {

    private static final Pattern LEADING_VERSION = Pattern.compile("^(\\d+(?:\\.\\d+)*)");
    private static final Pattern ANY_VERSION = Pattern.compile("(\\d+(?:\\.\\d+)+)");
    private static final String FABRIC_LAUNCH = "fabric-server-launch.jar";
    private static final String QUILT_LAUNCH = "quilt-server-launch.jar";

    private AdoptScanner() {
    }

    public record Detection(String coreId, String version, String build, String launchFile,
                             List<String> findings) {

        public boolean determined() {
            return coreId != null && version != null;
        }
    }

    private record JarIdentity(String coreId, String version, String build, String launchFile) {
    }

    public static Detection scan(Path dir, CoreCatalog catalog) {
        Path serverDir = dir.toAbsolutePath().normalize();
        if (!Files.isDirectory(serverDir)) {
            throw new ServerLoaderException("Папка не найдена: " + serverDir);
        }
        List<String> findings = new ArrayList<>();
        Detection forge = forge(serverDir, findings);
        if (forge != null) {
            return forge;
        }
        Detection neoforge = neoforge(serverDir, findings);
        if (neoforge != null) {
            return neoforge;
        }
        Detection modloader = modloader(serverDir, findings);
        if (modloader != null) {
            return modloader;
        }
        List<Path> jars = jars(serverDir);
        for (Path jar : jars) {
            JarIdentity identity = inspect(jar, catalog, findings);
            if (identity != null) {
                return new Detection(identity.coreId(), identity.version(), identity.build(),
                        identity.launchFile(), findings);
            }
        }
        if (jars.isEmpty()) {
            findings.add("jar-файлов в корне папки нет");
        }
        return new Detection(null, null, null, null, findings);
    }

    private static Detection forge(Path dir, List<String> findings) {
        Path forgeDir = dir.resolve("libraries/net/minecraftforge/forge");
        List<Path> versions = subdirs(forgeDir);
        if (versions.isEmpty()) {
            Path root = rootJar(dir, "forge-");
            if (root == null) {
                return null;
            }
            Matcher matcher = Pattern.compile("^forge-(\\d+(?:\\.\\d+)*)-(.+?)(?:-shim)?\\.jar$")
                    .matcher(root.getFileName().toString());
            if (!matcher.find()) {
                return null;
            }
            findings.add("jar " + root.getFileName() + " (Forge " + matcher.group(2) + ")");
            return new Detection("forge", matcher.group(1), matcher.group(2),
                    root.getFileName().toString(), findings);
        }
        Path versionDir = pickVersionDir(versions);
        String raw = versionDir.getFileName().toString();
        int dash = raw.lastIndexOf('-');
        if (dash <= 0) {
            findings.add("libraries/net/minecraftforge/forge/" + raw + ": не разобрал версию");
            return null;
        }
        String minecraft = raw.substring(0, dash);
        String build = raw.substring(dash + 1);
        String launch = launchFile(dir, versionDir, "forge-");
        findings.add("libraries/net/minecraftforge/forge/" + raw + " (Forge " + build + ")");
        if (launch == null) {
            findings.add("не нашёл файл запуска Forge: нет unix_args.txt и jar в корне");
        }
        return new Detection("forge", minecraft, build, launch, findings);
    }

    private static Detection neoforge(Path dir, List<String> findings) {
        Path neoforgeDir = dir.resolve("libraries/net/neoforged/neoforge");
        List<Path> versions = subdirs(neoforgeDir);
        if (versions.isEmpty()) {
            Path root = rootJar(dir, "neoforge-");
            if (root == null) {
                return null;
            }
            Matcher matcher = Pattern.compile("^neoforge-(.+?)(?:-shim)?\\.jar$")
                    .matcher(root.getFileName().toString());
            if (!matcher.find()) {
                return null;
            }
            String build = matcher.group(1);
            String minecraft = ForgeInstallerSource.minecraftVersionOf(build);
            findings.add("jar " + root.getFileName() + " (NeoForge " + build + ")");
            return new Detection("neoforge", minecraft, build, root.getFileName().toString(), findings);
        }
        Path versionDir = pickVersionDir(versions);
        String build = versionDir.getFileName().toString();
        String minecraft = ForgeInstallerSource.minecraftVersionOf(build);
        String launch = launchFile(dir, versionDir, "neoforge-");
        findings.add("libraries/net/neoforged/neoforge/" + build + " (NeoForge " + build + ")");
        if (launch == null) {
            findings.add("не нашёл файл запуска NeoForge: нет unix_args.txt и jar в корне");
        }
        return new Detection("neoforge", minecraft, build, launch, findings);
    }

    private static Detection modloader(Path dir, List<String> findings) {
        Path libraries = dir.resolve("libraries");
        Path quiltLoader = libraries.resolve("org/quiltmc/quilt-loader");
        Path quiltLaunch = dir.resolve(QUILT_LAUNCH);
        if (Files.isRegularFile(quiltLaunch) || Files.isDirectory(quiltLoader)) {
            String build = newestSubdir(quiltLoader);
            String minecraft = minecraftVersion(dir);
            findings.add("Quilt" + (build == null ? "" : " (загрузчик " + build + ")")
                    + (minecraft == null ? "" : ", Minecraft " + minecraft));
            String launch = Files.isRegularFile(quiltLaunch) ? QUILT_LAUNCH : null;
            if (launch == null) {
                findings.add("нет " + QUILT_LAUNCH + " — файл запуска не найден");
            }
            return new Detection("quilt", minecraft, build, launch, findings);
        }
        Path fabricLoader = libraries.resolve("net/fabricmc/fabric-loader");
        Path fabricLaunch = dir.resolve(FABRIC_LAUNCH);
        if (Files.isRegularFile(fabricLaunch) || Files.isDirectory(fabricLoader)) {
            boolean legacy = Files.isDirectory(libraries.resolve("net/legacyfabric"));
            String core = legacy ? "legacyfabric" : "fabric";
            String build = newestSubdir(fabricLoader);
            String minecraft = minecraftVersion(dir);
            findings.add((legacy ? "LegacyFabric" : "Fabric")
                    + (build == null ? "" : " (загрузчик " + build + ")")
                    + (minecraft == null ? "" : ", Minecraft " + minecraft));
            String launch = Files.isRegularFile(fabricLaunch) ? FABRIC_LAUNCH : null;
            if (launch == null) {
                findings.add("нет " + FABRIC_LAUNCH + " — файл запуска не найден");
            }
            return new Detection(core, minecraft, build, launch, findings);
        }
        return null;
    }

    private static String minecraftVersion(Path dir) {
        String fromJar = versionFromJar(dir.resolve("server.jar"));
        if (fromJar != null) {
            return fromJar;
        }
        String legacy = newestSubdir(dir.resolve("libraries/net/legacyfabric/intermediary"));
        if (legacy != null) {
            return legacy;
        }
        String fabric = newestSubdir(dir.resolve("libraries/net/fabricmc/intermediary"));
        if (fabric != null) {
            return fabric;
        }
        return null;
    }

    private static String versionFromJar(Path jar) {
        if (!Files.isRegularFile(jar)) {
            return null;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            String text = text(zip, "version.json");
            return versionFromJson(text);
        } catch (IOException e) {
            return null;
        }
    }

    private static JarIdentity inspect(Path jar, CoreCatalog catalog, List<String> findings) {
        String jarName = jar.getFileName().toString();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            List<Map<String, String>> sections = manifestSections(text(zip, "META-INF/MANIFEST.MF"));
            String versionsList = text(zip, "META-INF/versions.list");
            String versionJson = text(zip, "version.json");
            String fabricMod = text(zip, "fabric.mod.json");
            List<Map<String, String>> poms = poms(zip);
            boolean hasServerClass = zip.getEntry("net/minecraft/server/MinecraftServer.class") != null;

            JarIdentity identity = fromVersionsList(jarName, versionsList, catalog, findings);
            if (identity == null) {
                identity = fromPoms(jarName, poms, catalog, findings);
            }
            if (identity == null) {
                identity = fromManifest(jarName, sections, versionJson, catalog, findings);
            }
            if (identity == null) {
                identity = fromFabricMod(jarName, fabricMod, sections, catalog, findings);
            }
            if (identity == null) {
                identity = fromVanilla(jarName, sections, versionJson, hasServerClass, catalog, findings);
            }
            if (identity == null) {
                String main = first(sections, "Main-Class");
                findings.add(jarName + ": не опознан"
                        + (main == null ? "" : " (Main-Class: " + main + ")"));
                return null;
            }
            if (identity.launchFile() == null) {
                identity = new JarIdentity(identity.coreId(), identity.version(), identity.build(), jarName);
            }
            return identity;
        } catch (IOException e) {
            findings.add(jarName + ": не открылся как jar (" + e.getMessage() + ")");
            return null;
        }
    }

    private static JarIdentity fromVersionsList(String jarName, String text, CoreCatalog catalog,
                                                List<String> findings) {
        if (text == null || text.isBlank()) {
            return null;
        }
        List<String> brands = new ArrayList<>(catalog.ids());
        brands.add("server");
        brands.sort(Comparator.comparingInt(String::length).reversed());
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] fields = trimmed.split("\\s+");
            String token = fields[fields.length - 1];
            if (token.startsWith("*")) {
                token = token.substring(1);
            }
            String file = token.substring(token.lastIndexOf('/') + 1);
            if (!file.endsWith(".jar")) {
                continue;
            }
            String base = file.substring(0, file.length() - 4);
            for (String brand : brands) {
                if (!base.startsWith(brand + "-")) {
                    continue;
                }
                Matcher matcher = LEADING_VERSION.matcher(base.substring(brand.length() + 1));
                if (!matcher.find()) {
                    continue;
                }
                String core = "server".equals(brand) ? "vanilla" : brand;
                if (!catalog.find(core).isPresent()) {
                    continue;
                }
                findings.add(jarName + ": " + core + " " + matcher.group(1)
                        + " (versions.list: " + base + ")");
                return new JarIdentity(core, matcher.group(1), null, jarName);
            }
        }
        findings.add(jarName + ": META-INF/versions.list с незнакомым брендом");
        return null;
    }

    private static JarIdentity fromPoms(String jarName, List<Map<String, String>> poms, CoreCatalog catalog,
                                         List<String> findings) {
        for (Map<String, String> pom : poms) {
            String artifact = pom.get("artifactId");
            if (artifact == null) {
                continue;
            }
            String core = switch (artifact) {
                case "bungeecord-bootstrap", "bungeecord-proxy" -> "bungeecord";
                case "waterfall-bootstrap", "waterfall-proxy" -> "waterfall";
                case "travertine-bootstrap", "travertine-proxy" -> "travertine";
                case "craftbukkit" -> "craftbukkit";
                case "spigot" -> "spigot";
                case "spongevanilla" -> "spongevanilla";
                default -> null;
            };
            if (core == null || !catalog.find(core).isPresent()) {
                continue;
            }
            String version = leadingVersion(pom.get("version"));
            findings.add(jarName + ": " + core + (version == null ? "" : " " + version)
                    + " (pom " + artifact + ")");
            return new JarIdentity(core, version, null, jarName);
        }
        return null;
    }

    private static JarIdentity fromManifest(String jarName, List<Map<String, String>> sections,
                                            String versionJson, CoreCatalog catalog, List<String> findings) {
        String minecraft = versionFromJson(versionJson);
        for (Map<String, String> section : sections) {
            String title = first(section, "Implementation-Title");
            if (title == null) {
                title = first(section, "Specification-Title");
            }
            if (title == null) {
                continue;
            }
            String version = first(section, "Implementation-Version");
            if (version == null) {
                version = first(section, "Specification-Version");
            }
            String lower = title.trim().toLowerCase(Locale.ROOT);
            String core = null;
            String resolved = null;
            switch (lower) {
                case "velocity":
                    core = "velocity";
                    resolved = leadingVersion(version);
                    break;
                case "spongevanilla":
                    core = "spongevanilla";
                    resolved = leadingVersion(version);
                    break;
                case "youer":
                    core = "youer";
                    resolved = leadingVersion(version);
                    break;
                case "mohist":
                    core = "mohist";
                    resolved = leadingVersion(version);
                    break;
                case "arclight":
                    core = "arclight";
                    resolved = firstVersion(version);
                    break;
                case "crucible":
                    core = "crucible";
                    resolved = leadingVersion(version);
                    break;
                case "quantumleaper":
                    core = "leaf";
                    resolved = minecraft;
                    break;
                default:
                    continue;
            }
            if (!catalog.find(core).isPresent()) {
                continue;
            }
            findings.add(jarName + ": " + core + (resolved == null ? "" : " " + resolved)
                    + " (" + title + " " + version + ")");
            return new JarIdentity(core, resolved, null, jarName);
        }
        return null;
    }

    private static JarIdentity fromFabricMod(String jarName, String fabricMod,
                                              List<Map<String, String>> sections, CoreCatalog catalog,
                                              List<String> findings) {
        if (fabricMod == null || fabricMod.isBlank()) {
            return null;
        }
        try {
            JsonObject json = Json.parse(fabricMod);
            String id = Json.string(json, "id");
            if (!"cardboard".equals(id) || !catalog.find("cardboard").isPresent()) {
                return null;
            }
            String version = first(sections, "Fabric-Minecraft-Version");
            findings.add(jarName + ": cardboard" + (version == null ? "" : " " + version)
                    + " (fabric.mod.json)");
            return new JarIdentity("cardboard", version, null, jarName);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static JarIdentity fromVanilla(String jarName, List<Map<String, String>> sections,
                                            String versionJson, boolean hasServerClass,
                                            CoreCatalog catalog, List<String> findings) {
        String main = first(sections, "Main-Class");
        boolean vanillaMain = main != null && (main.equals("net.minecraft.server.MinecraftServer")
                || main.equals("net.minecraft.bundler.Main"));
        String minecraft = versionFromJson(versionJson);
        if (!vanillaMain && (minecraft == null || !hasServerClass)) {
            return null;
        }
        if (!catalog.find("vanilla").isPresent()) {
            return null;
        }
        findings.add(jarName + ": vanilla" + (minecraft == null ? " (версия не найдена)" : " " + minecraft)
                + (main == null ? "" : " (Main-Class: " + main + ")"));
        return new JarIdentity("vanilla", minecraft, null, jarName);
    }

    private static String launchFile(Path dir, Path versionDir, String prefix) {
        Path unix = versionDir.resolve("unix_args.txt");
        Path win = versionDir.resolve("win_args.txt");
        if (Files.isRegularFile(unix)) {
            return relative(dir, unix);
        }
        if (Files.isRegularFile(win)) {
            return relative(dir, win);
        }
        Path root = rootJar(dir, prefix);
        return root == null ? null : root.getFileName().toString();
    }

    private static Path rootJar(Path dir, String prefix) {
        List<Path> jars = jars(dir).stream()
                .filter(jar -> jar.getFileName().toString().startsWith(prefix))
                .toList();
        for (Path jar : jars) {
            if (jar.getFileName().toString().endsWith("-shim.jar")) {
                return jar;
            }
        }
        return jars.isEmpty() ? null : jars.get(0);
    }

    private static List<Path> jars(Path dir) {
        List<Path> jars = new ArrayList<>();
        try (Stream<Path> entries = Files.list(dir)) {
            entries.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".jar"))
                    .filter(file -> !file.getFileName().toString().startsWith("."))
                    .forEach(jars::add);
        } catch (IOException e) {
            return jars;
        }
        jars.sort(Comparator.comparing((Path jar) -> !jar.getFileName().toString().equals("server.jar"))
                .thenComparing(jar -> jar.getFileName().toString()));
        return jars;
    }

    private static List<Path> subdirs(Path dir) {
        List<Path> found = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return found;
        }
        try (Stream<Path> entries = Files.list(dir)) {
            entries.filter(Files::isDirectory).forEach(found::add);
        } catch (IOException e) {
            return found;
        }
        found.sort(Comparator.comparing((Path path) -> path.getFileName().toString()));
        return found;
    }

    private static Path pickVersionDir(List<Path> versions) {
        for (Path version : versions) {
            if (Files.isRegularFile(version.resolve("unix_args.txt"))
                    || Files.isRegularFile(version.resolve("win_args.txt"))) {
                return version;
            }
        }
        return versions.get(versions.size() - 1);
    }

    private static String newestSubdir(Path dir) {
        List<Path> subdirs = subdirs(dir);
        return subdirs.isEmpty() ? null : subdirs.get(subdirs.size() - 1).getFileName().toString();
    }

    private static String relative(Path base, Path child) {
        return base.relativize(child).toString().replace('\\', '/');
    }

    private static List<Map<String, String>> manifestSections(String text) {
        List<Map<String, String>> sections = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return sections;
        }
        Map<String, String> current = new LinkedHashMap<>();
        String lastKey = null;
        for (String line : text.split("\\R")) {
            if (line.isBlank()) {
                if (!current.isEmpty()) {
                    sections.add(current);
                    current = new LinkedHashMap<>();
                    lastKey = null;
                }
                continue;
            }
            if (line.startsWith(" ") && lastKey != null) {
                current.put(lastKey, current.get(lastKey) + " " + line.trim());
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            lastKey = line.substring(0, colon).trim();
            current.put(lastKey, line.substring(colon + 1).trim());
        }
        if (!current.isEmpty()) {
            sections.add(current);
        }
        return sections;
    }

    private static List<Map<String, String>> poms(ZipFile zip) {
        List<Map<String, String>> poms = new ArrayList<>();
        var entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (!name.startsWith("META-INF/maven/") || !name.endsWith("pom.properties")
                    || entry.getSize() > 16 * 1024) {
                continue;
            }
            Map<String, String> properties = properties(text(zip, entry));
            if (!properties.isEmpty()) {
                poms.add(properties);
            }
        }
        return poms;
    }

    private static Map<String, String> properties(String text) {
        Map<String, String> properties = new LinkedHashMap<>();
        if (text == null) {
            return properties;
        }
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int equals = trimmed.indexOf('=');
            if (equals > 0) {
                properties.put(trimmed.substring(0, equals).trim(), trimmed.substring(equals + 1).trim());
            }
        }
        return properties;
    }

    private static String text(ZipFile zip, String name) {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.getSize() > 1024 * 1024) {
            return null;
        }
        return text(zip, entry);
    }

    private static String text(ZipFile zip, ZipEntry entry) {
        try (InputStream in = zip.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static String first(Map<String, String> section, String key) {
        String value = section.get(key);
        return value == null || value.isBlank() ? null : value;
    }

    private static String first(List<Map<String, String>> sections, String key) {
        for (Map<String, String> section : sections) {
            String value = section.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String versionFromJson(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            JsonElement root = Json.parseAny(text);
            if (!root.isJsonObject()) {
                return null;
            }
            String id = Json.string(root.getAsJsonObject(), "id");
            return id == null || id.isBlank() ? null : id;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String leadingVersion(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Matcher matcher = LEADING_VERSION.matcher(value.trim());
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String firstVersion(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Matcher matcher = ANY_VERSION.matcher(value);
        return matcher.find() ? matcher.group(1) : null;
    }
}
