# Adding a core

Supported cores are data, not code: the registry is one file,
[`src/main/resources/cores.json`](../src/main/resources/cores.json). A new core of an existing
source type is one entry there — no Java changes.

The catalog contains the whole audited list (88 cores), including dead ones: they are kept so
`cores list` is complete, marked with `status` and a reason in `notes`, and `create` refuses them
with that reason instead of a broken download.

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
| `install` | `fabric_installer` when the artifact is an installer instead of a server jar |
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
- `stripPrefix`, `versionRegex` — how to turn a release tag into a version,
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
| `fabric` | `{maven}`, `{installerVersion}`, `{version}`, `{build}` | `meta.fabricmc.net` + loader list |
| `github-releases` | `{url}`, `{tag}`, `{version}`, `{file}` | GitHub releases, tags filtered by `stripPrefix`/`versionRegex` |
| `jenkins` | `{base}`, `{job}`, `{build}`, `{file}` | `versions.jobs` in the catalog, or builds of one job |
| `static-url` | `{version}`, `{build}`, `{id}` + fields from `source` | JSON at `versions.url`, array at `versions.path` |
| `artifact-url` | fields from `source` | single file: only `latest` (used when the CI API is closed, e.g. BungeeCord) |
| `sponge-maven` | `{repo}`, `{version}` | `maven-metadata.xml` of the repo |
| `mohist` | `{api}`, `{project}`, `{version}`, `{build}` | api.mohistmc.com (Mohist, Youer, Banner) |
| `modrinth` | `{url}` | Modrinth project versions (Cardboard) |
| `forge-installer` | not used | installer only, not implemented |
| `buildtools` | not used | local BuildTools build, not implemented |
| `none` | — | no source: dead cores |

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
   `stripPrefix` or `versionRegex` if the tag is not a bare version, and `assetRegex` matching the jar.
4. Run `./gradlew test` (the catalog test checks every entry) and
   `serverloader cores versions <id>`, then `serverloader create test --core <id> --version latest --accept-eula`.

## What not to add

Only cores with a ready-made jar. Spigot and CraftBukkit are in the catalog as
`sourceType: buildtools` and show up as "требует сборки": there is no downloadable jar, the core is
built locally by BuildTools, which this version does not implement. Do not add a core you could not
download and start, and keep the verification date in `notes`.
