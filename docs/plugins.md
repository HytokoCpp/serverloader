# Plugins and mods from Modrinth and Hangar

Content comes from two public APIs: Modrinth v2 (`https://api.modrinth.com/v2`) for plugins, mods and
datapacks, and Hangar (`https://hangar.papermc.io/api/v1`) for Paper, Velocity and Waterfall plugins.
SpigotMC's API is closed and is not used. A jar copied into `plugins/` or `mods/` by hand stays
unmanaged and is only shown by `plugins list`.

## Commands

```bash
serverloader plugins search luckperms --type plugin --limit 5
serverloader plugins search viaversion --source hangar
serverloader plugins add survival luckperms
serverloader plugins add survival hangar:ViaVersion
serverloader plugins add survival ViaVersion --source hangar
serverloader plugins add survival viabackwards            # required ViaVersion is added too
serverloader plugins add survival chunky --no-deps
serverloader plugins add survival luckperms --version v5.5.95-bukkit
serverloader plugins add survival lithium --game-version 1.21.11
serverloader plugins add survival luckperms --dry-run
serverloader plugins list survival
serverloader plugins update survival
serverloader plugins update survival luckperms --dry-run
serverloader plugins remove survival luckperms
serverloader plugins config survival ViaVersion --list
serverloader plugins config survival ViaVersion --get check-for-updates
serverloader plugins config survival ViaVersion --set check-for-updates false
```

- `search` queries both sources by default and shows an `ИСТОЧНИК` column (`modrinth`/`hangar`).
  `--source modrinth|hangar` narrows it. Hangar has only plugins; `--type mod` or `--type datapack`
  with `--source hangar` returns nothing. `--limit` caps the combined result list.
- `add` accepts a slug, `hangar:<slug>`, `--source hangar`, or a Modrinth/Hangar project URL. Hangar
  requires the bare project slug (for example `hangar:ViaVersion`); Modrinth URLs are understood as before.
- `--version` means a Modrinth `version_number`/id or a Hangar version name (`5.12.3`).
- `--game-version` overrides the game-version filter for both sources.
- `--no-deps` turns off required-dependency resolution (see below).
- `--dry-run` prints the choice, dependencies and platform without downloading or writing anything.
- `remove` accepts a managed slug or a file name/path inside the content folder; a manually placed
  file is removed with an explicit warning.
- `list` shows the type of every file (`плагин`/`мод`) next to its name, version, source and state;
  the type comes from the jar metadata, not from the folder, so hybrid servers stay readable.
- `update` checks every managed project, or one slug, against the source recorded in `server.json`,
  selects the newest suitable version and keeps the old file under
  `.serverloader-plugin-backup/<slug>/<timestamp>/` before replacing it. `--dry-run` prints the
  versions and changes nothing.
- All writes refuse a running server unless `--stop` is passed; with `--stop` the server is stopped
  cleanly and the command continues.

## Where content goes

| Core | Folder | Modrinth loaders accepted | Hangar platform |
| --- | --- | --- | --- |
| paper, leaf, leaves, gale, canvas, lophine, pufferfish | `plugins/` | paper, spigot, bukkit | PAPER |
| purpur | `plugins/` | purpur, paper, spigot, bukkit | PAPER |
| folia | `plugins/` | folia, paper, spigot, bukkit | PAPER |
| spigot | `plugins/` | spigot, bukkit | — |
| craftbukkit | `plugins/` | bukkit | — |
| velocity | `plugins/` | velocity | VELOCITY |
| bungeecord | `plugins/` | bungeecord | — |
| waterfall | `plugins/` | waterfall, bungeecord | WATERFALL |
| travertine | `plugins/` | travertine, bungeecord | — |
| fabric, legacyfabric | `mods/` | fabric | — |
| quilt | `mods/` | quilt, fabric | — |
| forge | `mods/` | forge | — |
| neoforge | `mods/` | neoforge | — |

Hangar is refused for spigot, craftbukkit, bungeecord, travertine, Fabric/Quilt/Forge/NeoForge and
hybrids; use Modrinth there. Hangar's PAPER platform covers Paper and the Paper-compatible forks, but
individual plugins may still exclude Folia or Purpur; the tool does not scan plugin metadata for that.

Hybrid cores (Arclight, Crucible, Mohist, Youer, Banner, Cardboard), vanilla and standalone
(NanoLimbo, Minestom) are not mapped automatically: their config/loader layout differs, put files
manually. `plugins search --type datapack` works on Modrinth, but adding datapacks into a world is not
implemented.

## How a version is selected

Modrinth:

1. Versions are filtered by loader: a Paper server accepts `paper`, `spigot` and `bukkit`; Fabric
   accepts `fabric`, Quilt accepts `quilt` and `fabric`; proxies accept their own loader and the
   BungeeCord fallback.
2. For game servers the current core version is required in `game_versions` (Paper 26.2 → `26.2`);
   proxies ignore the proxy version because Modrinth game versions are Minecraft versions. Use
   `--game-version X` to override the filter.
3. `release` versions are preferred; if only beta/alpha exist, the newest one is used with a warning.
4. `--version` picks an exact `version_number` or version id and skips the newest-version choice, but
   still requires a compatible loader and warns when the version does not list the server's game
   version.

Hangar:

1. The query asks for versions of the mapped platform (`PAPER`, `VELOCITY` or `WATERFALL`) and filters
   them by the server's game version when the core is a game server. Proxies use the platform version
   list as-is.
2. `channel=Release` is queried first; only if no compatible release exists are snapshots/betas used,
   with a warning.
3. `--version` fetches that exact Hangar version name and checks its platform download and game-version
   list.

If no version supports the game version, the error lists what the newest version supports and the
`--game-version` hint. If a Modrinth project is client-only (`client_side=required`,
`server_side=unsupported`), it is refused before downloading. Modrinth files must publish sha512;
Hangar must publish sha256. A file without a hash is not installed.

## Dependencies

Modrinth versions list `required`, `optional` and `incompatible` dependencies. By default `plugins add`
resolves required dependencies recursively:

- depth is limited to 5 levels; a deeper chain is refused before anything is written;
- project ids already installed in `server.json → content` are left untouched (not updated, not
  re-downloaded); cycles and repeated projects are skipped;
- a dependency's pinned `version_id` is used when it fits the loader and game version, otherwise the
  newest compatible version is chosen;
- optional dependencies are printed by name but not installed;
- `incompatible` dependencies refuse the whole operation with the conflicting project named;
- the whole set is planned first, all files are downloaded, and only then written. If any dependency
  is missing for the current game version/loader, or a download fails, no file and no `content` entry
  is left behind.

Hangar versions publish dependencies per platform (`platformDependencies`). When the chosen platform
entry lists dependencies, required ones are resolved recursively the same way: depth 5, platform
filter (`PAPER`/`VELOCITY`/`WATERFALL`), cycles, already installed and already planned projects
skipped, newest compatible version when no pinned version is used. Optional Hangar dependencies are
reported as warnings unless they are already part of the same plan or installed. A required Hangar
dependency that cannot be installed fails the whole add and leaves nothing behind. `plugins info`
prints the platform dependency list and marks required dependencies that are not installed.

Plugins and mods are read from the jar: `plugin.yml`/`paper-plugin.yml`, `fabric.mod.json`,
`quilt.mod.json`, `META-INF/mods.toml` or `META-INF/neoforge.mods.toml`. `plugins info` shows the
type, id/name, version, loader and dependencies. Platform pseudo-dependencies (`minecraft`,
`fabricloader`, `forge`, `neoforge`, ...) are displayed but never reported as missing; the
`depend` check compares against the plugin/mod names installed in the same content folder.

`--no-deps` skips Modrinth and Hangar dependencies entirely; incompatible Modrinth dependencies still
refuse the add, optional ones are still reported.

## Editing plugin configs

```bash
serverloader plugins config survival ViaVersion --list
serverloader plugins config survival ViaVersion --get limits.max-homes
serverloader plugins config survival ViaVersion --set limits.max-homes 5
serverloader plugins config survival Essentials --set max-players 30      # .properties
serverloader plugins config survival SomePlugin --set limits.max-homes 5  # .json
serverloader plugins config survival SomePlugin --set storage.type sqlite # .toml
serverloader plugins config survival ViaVersion --set check-for-updates false --dry-run
serverloader plugins config survival ViaVersion --set check-for-updates false --stop
```

`plugins config` looks for config files under `plugins/<name>/` (or `mods/<name>/`) and
`config/<name>/`, using the plugin name, the reference and the jar base name; nested folders are
searched up to three levels. `--list` prints every supported file with its top-level keys. `--get`
prints one value; `--set` replaces one scalar value. The format is chosen by extension:

| Extension | Keys | Values |
| --- | --- | --- |
| `.yml`, `.yaml` | YAML paths, `limits.max-homes` | scalar; block/sequence keys are refused |
| `.properties` | exact key before `=` or `:` | scalar, Java-properties escapes are unescaped in `--get` and re-escaped on write |
| `.json` | dotted object paths, `limits.max-homes` | existing scalar; string/number/boolean keeps its type, `null` and paths inside arrays are refused |
| `.toml` | dotted path including the section, `limits.max-homes` | existing scalar; arrays, tables and `[[...]]` sections are refused |

- The key must resolve to exactly one line in exactly one file, otherwise the command lists the
  candidates and changes nothing; duplicate JSON keys or repeated TOML keys are refusals.
- Comments, order, indentation, line endings and existing quote style are preserved. JSON and TOML
  replace the value token only, so the rest of the document is untouched byte for byte. A value that
  needs quoting is quoted and escaped for the format.
- Before writing, the result is parsed with the format's parser (SnakeYAML, `java.util.Properties`,
  Gson and Tomlj). A file that is already broken is refused with its line where the parser reports
  one, and is never "fixed" silently.
- A copy of the original file is kept under `.serverloader-config-backup/<timestamp>/<relative path>`,
  which `backup create` excludes along with the other hidden folders.
- `--dry-run` prints a unified diff of the changed line and writes nothing; it is allowed while the
  server is running.
- A real write refuses a running server; `--stop` stops it cleanly, edits, then starts it again with
  the same profile (`--profile`, `--java` override the relaunch).
- Other extensions (`.conf`, `.ini`, `.cfg`) are shown by the default path listing but cannot be
  edited; `--list` shows only the four supported formats and the command names them instead of
  guessing.

## Accounting

`server.json` gets a `content` array; each entry is:

```json
{
  "slug": "ViaVersion",
  "projectId": "31",
  "name": "ViaVersion",
  "version": "5.13.0",
  "gameVersions": ["1.8", "1.21.11", "26.2", "26.4"],
  "loaders": ["paper"],
  "file": "plugins/ViaVersion-5.13.0.jar",
  "sha512": "f496d232…",
  "hashAlgorithm": "sha256",
  "source": "hangar",
  "platform": "PAPER",
  "installedAt": "2026-12-16T08:52:58Z"
}
```

`sha512` holds the published hash; `hashAlgorithm` says whether it is sha512 (Modrinth) or sha256
(Hangar). Old entries without `source`/`hashAlgorithm` are read as Modrinth/sha512. `plugins list`
shows the source and compares `gameVersions` with the current `server.json` core version, marking each
managed item as supported/not (`—` for proxies). `plugins list` adds a `ТИП` column
(`плагин`/`мод`) read from the jar metadata. Files that are not in `content` are shown with
`ИСТОЧНИК` = `вручную` and no version. The old file on update is stored below the server directory,
so backups and `.serverloader-plugin-backup/` are hidden from `backup create`.

## What is not done

- No SpigotMC source, no manual jar upload and no datapack installation; metadata is read from the
  jar for plugins and mods, but a managed file is still trusted from the source record for updates.
- `plugins config` edits existing scalars only: no new keys, no YAML sequences/block scalars or
  multi-document files, no JSON arrays, no TOML arrays/tables, and no `.conf`/`.ini`/`.cfg` files.
- Files placed by hand are never updated automatically; `plugins update` only walks `content`.
- Hybrid servers need manual files; a Cardboard folder is reported as `fabric` by `adopt`.
