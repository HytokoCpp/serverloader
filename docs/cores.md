# Adding a core

Supported cores are data, not code: the registry is one file,
[`src/main/resources/cores.json`](../src/main/resources/cores.json). A new core of an existing
source type is one entry there — no Java changes.

The catalog contains the audited list (67 cores), including dead ones: they are kept so
`cores list` is complete, marked with `status` and a reason in `notes`, and `create` refuses them
with that reason instead of a broken download.

Removed on 2026-12-16 after a second check: 17 entries that never existed (Pearl, AsPaper, KeYi,
Mint, Tentacles, Quesadilla, RageSpigot, Rainforest, RocketMC, RubberBukkit, QuartzPowered, Rush,
JettPack, Akarin, FoxSpigot, Petal, Luminol) and 5 that are not server cores (Pufferfish+,
NullCordX, KibblePatcher, BungeeCord BotFilter, Glowstone++).

`serverloader cores list` prints the catalog with family, status and source type,
`serverloader cores versions <id>` prints the versions the source returns.

## Entry format

```json
{
  "id": "leaf",
  "name": "Leaf",
  "family": "paper",
  "sourceType": "github-releases",
  "source": { "repo": "Winds-Studio/Leaf" },
  "versions": {
    "url": "https://api.github.com/repos/Winds-Studio/Leaf/releases?per_page=100",
    "stripPrefix": "ver-"
  },
  "artifact": { "template": "{url}", "assetRegex": "leaf-.*\\.jar" },
  "checksum": { "algo": "none", "where": "none" },
  "java": "minecraft",
  "noGui": true,
  "notes": "checked 2026-12-16: tag ver-26.3, file leaf-26.3-39.jar",
  "docs": "https://github.com/Winds-Studio/Leaf"
}
```

| Field | Meaning |
| --- | --- |
| `id` | kebab-case identifier used in `create --core`, `list` and `server.json` |
| `name` | name shown in the console |
| `status` | `alive`, `stale`, `build` (needs a build/installer) or `dead`; only `alive`/`stale` with a source are downloadable |
| `family` | `vanilla`, `paper`, `spigot`, `proxy`, `modloader`, `hybrid`, `standalone` or `other`; used to group |
| `sourceType` | which provider resolves the core, see the table below |
| `source` | provider settings: `api`, `project`, `repo`, `base`, `meta`, `maven` |
| `versions` | where the version list comes from, see below; `mode: "builds"` means the version *is* the build number |
| `artifact` | `template` for the download URL and the rule to pick a file |
| `checksum` | `algo` (`sha1`, `sha256`, `md5`, `none`) and `where` it comes from |
| `java` | `minecraft` (table by game version), `proxy` (rules for proxies) or a number |
| `noGui` | pass `nogui` to the server; `false` for proxies |
| `install` | how the artifact becomes a runnable server: `jar` (default), `fabric_installer`, `quilt_installer`, `profile_installer`, `forge_installer`, `build_tools` |
| `notes` | free text, keep the verification date here |
| `docs` | link for the user |

`versions`:
- `url` — endpoint that returns the version list,
- `template` — endpoint for the builds of one version, placeholders `{version}` and fields from `source`,
- `jobs` — for Jenkins only: explicit map `game version → job name`,
- `mode` — `jobs` (default) or `builds`: with `builds` the job is a single one in `source.job` and the
  version is the build number (Canvas, BungeeCord),
- `path` — for `static-url` only: dotted path to the array inside the JSON,
- `channel` — for `papermc-v3` only: `STABLE` (default), `ALPHA`, `BETA`; `latest` picks the newest
  version that actually has a build in that channel, an alpha build needs `--channel alpha`,
- `from` — for `github-releases` only: `tag` (default) or `asset`; with `asset` the version is taken
  from the release asset name by `versionRegex` (Arclight and Crucible do not put the game version
  into the tag),
- `stripPrefix`, `versionRegex` — how to turn a release tag (or asset name) into a version,
- `prerelease` — `"false"` to skip GitHub releases marked as pre-release (they are included by default,
  forks often mark every release as pre-release).

`artifact`:
- `template` — URL with placeholders (see the table below); `{url}` means the URL that came from the source,
- `assetRegex` — regex to pick a file among release assets or Jenkins artifacts,
- `asset` — key inside the API response (`server:default`, `application`),
- `fileName` — name for the cached file when the source does not give one.

## Source types

| `sourceType` | Placeholders available in `artifact.template` | Versions from |
| --- | --- | --- |
| `mojang` | `{serverUrl}` | Mojang `version_manifest_v2.json` |
| `papermc-v3` | `{url}`, `{version}`, `{build}` | project endpoint, builds per version |
| `purpur` | `{api}`, `{version}`, `{build}` | `api.purpurmc.org/v2/purpur` |
| `fabric` | `{maven}`, `{installerVersion}`, `{version}`, `{build}`, `{meta}` | fabric-подобная meta (Fabric, Quilt, LegacyFabric) + loader list |
| `github-releases` | `{url}`, `{tag}`, `{version}`, `{file}` | GitHub releases, versions from tag or asset name |
| `jenkins` | `{base}`, `{job}`, `{build}`, `{file}` | `versions.jobs` in the catalog, or builds of one job |
| `static-url` | `{version}`, `{build}`, `{id}` + fields from `source` | JSON at `versions.url`, array at `versions.path` |
| `artifact-url` | fields from `source` | single file: only `latest` (used when the CI API is closed, e.g. BungeeCord) |
| `sponge-maven` | `{repo}`, `{version}` | `maven-metadata.xml` of the repo |
| `mohist` | `{api}`, `{project}`, `{version}`, `{build}` | api.mohistmc.com (Mohist, Youer, Banner) |
| `modrinth` | `{url}` | Modrinth project versions (Cardboard) |
| `forge-installer` | `{maven}`, `{version}`, `{build}` | Forge: `promotions_slim.json` + maven metadata; NeoForge: maven metadata (`source.kind` = `forge`/`neoforge`) |
| `buildtools` | `{url}`, `{version}` | Mojang version manifest; the artifact is always `BuildTools.jar` |
| `none` | — | no source: dead cores |

## Install kinds

Most cores ship a ready server jar (`install: jar`). The rest are installed by a program:

- `fabric_installer` — official `fabric-installer.jar` (Fabric): runs `server -dir … -mcversion … -loader …
  -downloadMinecraft` and leaves `fabric-server-launch.jar`.
- `quilt_installer` — official `quilt-installer.jar` (Quilt): runs `install server <mc> <loader>
  --install-dir=… --download-server` and leaves `quilt-server-launch.jar`. Quilt loaders have no
  `stable` flag; the newest stable one is picked, a beta only with `--build`.
- `profile_installer` — fabric-meta without an external installer (LegacyFabric): downloads the
  libraries from the server profile (`server/json`), skips client `natives` entries, downloads the
  vanilla server jar from Mojang and writes `fabric-server-launch.jar` with `Main-Class` and
  `Class-Path`. This works on 1.12.2 and older where the official installer fails because the meta
  lists `lwjgl-platform` without a base jar.
- `forge_installer` — Forge/NeoForge installer with `--installServer` (about 1-2 minutes). After it
  finishes, the launch file is detected: a root jar (`forge-…-shim.jar`, old `forge-1.16.5-….jar`) is
  started with `-jar`; when there is none (NeoForge and Forge 1.17+), the file
  `libraries/…/unix_args.txt` is used and `run` starts the server as `java @unix_args.txt` (on Windows
  `win_args.txt`). The installer log is kept in `logs/install-*.log` inside the server folder.
- `build_tools` — Spigot/CraftBukkit: `BuildTools.jar` is downloaded to the cache and run with
  `--rev <version> --compile <spigot|craftbukkit> --output-dir <cache>/buildtools/out`. A build takes
  5-10 minutes (first run longer: git clones and maven dependencies), the output streams to the
  console, and the process has a 30-minute timeout. BuildTools accepts only the Java versions listed
  in `hub.spigotmc.org/versions/<rev>.json` (`javaVersions`), so the right JDK is chosen from
  `javas/` or PATH, and a missing one is reported with `serverloader java install <major>`. Git must
  be in PATH. Finished jars stay in the cache, so a second `create`/`update` of the same version does
  not rebuild. CraftBukkit and Spigot are only built locally — there are no direct download links.

Checksums: `where` is `response` when the API already returns the hash, `sidecar` when there is a
file next to the artifact (`suffix`, e.g. `.sha256`), `none` when the source publishes nothing —
in that case the download is not verified and the console says so.

Every downloaded artifact is additionally checked to be a real jar (zip signature and a manifest or
a class inside): GitHub and Jenkins sometimes answer with a Git LFS pointer, an HTML page or a
mappings zip, and the error says so instead of failing later at `run`.

## Adding a GitHub-releases core

1. `curl -sS https://api.github.com/repos/<owner>/<repo>/releases?per_page=5` and look at `tag_name`
   and `assets[].name`.
2. Check that the jar is really downloadable:
   `curl -sSI <assets[0].browser_download_url>` answers `200`.
3. Add an entry to `cores.json`: `sourceType: github-releases`, `versions.url` pointing at the API,
   `stripPrefix` or `versionRegex` if the tag is not a bare version (or `from: "asset"` when the
   version is only in the asset name), and `assetRegex` matching the jar — not a mappings zip.
4. Run `./gradlew test` (the catalog test checks every entry) and
   `serverloader cores versions <id>`, then `serverloader create test --core <id> --version latest --accept-eula`.

## What not to add

Do not add direct download links for Spigot or CraftBukkit jars: they are built locally by
BuildTools on purpose. A core is added only when `create` and `run` were actually checked on this
machine; keep the verification date in `notes`.
