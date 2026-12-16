# Plugins and mods from Modrinth

Content is managed through the public Modrinth v2 API (`https://api.modrinth.com/v2`): search,
project, versions and files. SpigotMC's API is closed and Hangar only has Paper plugins, so neither
is used; a jar copied into `plugins/` or `mods/` by hand stays unmanaged and is only shown by
`plugins list`.

## Commands

```bash
serverloader plugins search luckperms --type plugin --limit 5
serverloader plugins add survival luckperms
serverloader plugins add survival luckperms --version v5.5.95-bukkit
serverloader plugins add survival lithium --game-version 1.21.11
serverloader plugins add survival luckperms --dry-run
serverloader plugins list survival
serverloader plugins update survival
serverloader plugins update survival luckperms --dry-run
serverloader plugins remove survival luckperms
```

- `search` shows name, slug, downloads, the newest supported game version with the number of
  versions, loader tags from the catalog and whether the server side is required/optional/unsupported.
- `add` accepts a slug or `https://modrinth.com/plugin/<slug>` / `/mod/<slug>` URL, downloads the
  primary file, verifies its sha512 from the API and atomically puts it into `plugins/` or `mods/`.
  `--dry-run` prints the choice without downloading or writing.
- `remove` accepts a managed slug or a file name/path inside the content folder; a manually placed
  file is removed with an explicit warning.
- `update` checks every managed project, or one slug, selects the newest suitable version and keeps
  the old file under `.serverloader-plugin-backup/<slug>/<timestamp>/` before replacing it.
  `--dry-run` prints the versions and changes nothing.
- All writes refuse a running server unless `--stop` is passed; with `--stop` the server is stopped
  cleanly and the command continues.

## Where content goes

| Core | Folder | Modrinth loaders accepted |
| --- | --- | --- |
| paper, leaf, leaves, gale, canvas, lophine, pufferfish | `plugins/` | paper, spigot, bukkit |
| purpur | `plugins/` | purpur, paper, spigot, bukkit |
| folia | `plugins/` | folia, paper, spigot, bukkit |
| spigot | `plugins/` | spigot, bukkit |
| craftbukkit | `plugins/` | bukkit |
| velocity | `plugins/` | velocity |
| bungeecord | `plugins/` | bungeecord |
| waterfall | `plugins/` | waterfall, bungeecord |
| travertine | `plugins/` | travertine, bungeecord |
| fabric, legacyfabric | `mods/` | fabric |
| quilt | `mods/` | quilt, fabric |
| forge | `mods/` | forge |
| neoforge | `mods/` | neoforge |

Hybrid cores (Arclight, Crucible, Mohist, Youer, Banner, Cardboard), vanilla and standalone
(NanoLimbo, Minestom) are not mapped automatically: their config/loader layout differs, put files
manually. `plugins search --type datapack` works, but adding datapacks into a world is not implemented.

## How a version is selected

1. Versions are filtered by loader: a Paper server accepts `paper`, `spigot` and `bukkit`; Fabric
   accepts `fabric`, Quilt accepts `quilt` and `fabric`; proxies accept their own loader and the
   BungeeCord fallback.
2. For game servers the current core version is required in `game_versions` (Paper 26.2 → `26.2`);
   proxies ignore the proxy version because Modrinth game versions are Minecraft versions. Use
   `--game-version X` to override the filter.
3. `release` versions are preferred; if only beta/alpha exist, the newest one is used with a warning.
4. `--version` picks an exact `version_number` or version id and skips the newest-version choice, but
   still requires a compatible loader and warns when the version does not list the server's game
   version. `--game-version` applies to any of these paths.

If no version supports the game version, the error lists what the newest version supports and the
`--game-version` hint. If a project is client-only (`client_side=required`,
`server_side=unsupported`), it is refused before downloading. Modrinth files must publish sha512;
a file without one is not installed.

## Accounting

`server.json` gets a `content` array; each entry is:

```json
{
  "slug": "luckperms",
  "projectId": "Vebnzrzj",
  "name": "LuckPerms",
  "version": "v5.5.95-bukkit",
  "gameVersions": ["26.4", "26.3", "26.2"],
  "loaders": ["bukkit", "folia", "paper", "spigot"],
  "file": "plugins/LuckPerms-Bukkit-5.5.95.jar",
  "sha512": "…",
  "installedAt": "2026-12-16T08:10:00Z"
}
```

`plugins list` compares `gameVersions` with the current `server.json` core version and marks each
managed item as supported/not (`—` for proxies). Files that are not in `content` are shown with
`ИСТОЧНИК` = `вручную` and no version. The old file on update is stored below the server directory,
so backups and `.serverloader-plugin-backup/` are hidden from `backup create`.

## What is not done

- No dependency resolution: Modrinth `required` dependencies are only printed (project ids) and have
  to be installed separately. Fabric API/Lithium-style optional dependencies are not touched.
- No SpigotMC/Hangar sources, no manual jar upload, no datapack installation, no config editing and
  no plugin metadata reading from the jar: a managed file is trusted from the Modrinth record.
- Files placed by hand are never updated automatically; `plugins update` only walks `content`.
- Hybrid servers need manual files; a Cardboard folder is reported as `fabric` by `adopt`.
