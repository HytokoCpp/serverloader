# Everyday use: properties, worlds, plugin metadata and colors

This page covers the commands that are useful between installs: edit `server.properties`, inspect
and back up worlds, read a plugin's metadata and config paths, and set up shell completion. The
server must be managed by `serverloader` (it has `server.json`) for all of them.

## server.properties: `props`

```bash
serverloader props survival get                      # all keys in file order
serverloader props survival get motd                 # one raw value
serverloader props survival set motd "My server"
serverloader props survival unset resource-pack
serverloader props survival set motd "New" --stop    # running server: stop, edit, start again
```

- `set` rewrites only matching lines; comments, blank lines, unrelated keys and their order stay in
  place. New keys are appended at the end. Values are written as-is after the first `=`, so `=` inside
  a value is allowed; a key is letters, digits, `.`, `-` and `_`.
- `unset` removes matching lines only. A missing key is reported and is not an error.
- `get` without a key prints a two-column table; `get <key>` prints just the value, which is convenient
  in scripts. A missing key exits with code 1.
- A running server is refused: Minecraft reads these values at startup, so a live edit would look
  applied but do nothing. `--stop` stops the server, edits the file and starts it again in the
  background with the profile from `--profile` (default profile otherwise). If the edit fails after
  the stop, the command tries to start the server again.
- `server-port` is also used by `run`/`status`/`doctor`; changing it while the server is stopped is
  safe, but the profile port warning may appear on the next `run`.

## Worlds: `worlds`

```bash
serverloader worlds survival list
serverloader worlds survival info world
serverloader worlds survival backup world --keep 5
serverloader worlds survival delete world_test_nether --yes
```

`list` finds:

- the folder named by `level-name` in `server.properties` (`world` by default), including a path;
- its `DIM-1` and `DIM1` folders (vanilla nether/end layout);
- Paper's `dimensions/<namespace>/<name>` folders, including `overworld`, `the_nether` and `the_end`;
- top-level `*_nether` and `*_the_end` folders used by Bukkit/Spigot-style worlds.

For the main world the nested dimension folders are counted separately, so the table does not count
the same bytes twice. `info` adds the absolute path, file count and whether `level.dat` exists.
`В БЭКАПЕ` says whether the world is not excluded by the normal backup filter (worlds are included;
logs, cache, libraries and the core jar are not).

`backup` uses the same zip format as `backup create`, with `backup-manifest.json` and sha256 of the
world files. Archives are stored under `backups/<server>/worlds/<world>/<stamp>-<world>.zip` and are
deliberately **not** listed by `backup list`: restoring a partial archive with `backup restore` would
swap the whole server folder, so world archives are separate. To restore one by hand, stop the server
and unzip it over the server directory after making a normal backup.

The server may be running during `worlds backup`, but the command warns that region files can change
mid-copy; stop it for a consistent archive. `delete` requires `--yes` and a stopped server. It only
deletes a folder that `worlds list` reported inside the server directory, refuses a symbolic link, and
reports the size and file count. Deleting the current `level-name` world is allowed: Minecraft will
generate a fresh one on the next start, which is useful for a reset but irreversible.

## Plugin metadata and configs

```bash
serverloader plugins info survival ViaVersion
serverloader plugins info survival ViaVersion-5.13.0.jar
serverloader plugins config survival ViaVersion
serverloader plugins config survival ViaVersion --list
serverloader plugins config survival ViaVersion --get limits.max-homes
serverloader plugins config survival ViaVersion --set limits.max-homes 5 --dry-run
```

`plugins info` opens the installed jar and reads `plugin.yml`, `paper-plugin.yml` or both. It shows:

- `name`, `version`, `main`, `api-version`, and Paper's `bootstrapper`/`loader` when present;
- Bukkit `depend` and `softdepend` (a list or a comma-separated scalar), plus Paper
  `dependencies.server` entries: `required: true` becomes `depend`, `required: false` becomes
  `softdepend`;
- whether required dependencies have a matching installed plugin name in `plugins/` (or `mods/` for
  a modded core), excluding the plugin itself.

The lookup accepts a slug, a plugin name or a jar file name. A missing or ambiguous match lists the
available jars. Reading metadata does not contact Modrinth/Hangar and does not trust `server.json`.

`plugins config` prints existing config files (`.yml`, `.yaml`, `.json`, `.toml`, `.conf`,
`.properties`, `.ini`, `.cfg`) under `plugins/<name>/`, `config/<name>/` and the jar-name variants. If
a folder does not exist yet, it prints the expected `config.yml` path; starting the plugin once is
usually what creates its config directory.

`--list` adds the top-level keys of every YAML config. `--get <key>` prints one value and
`--set <key> <value>` replaces one YAML scalar, keeping comments, order, indentation, line endings
and the existing quote style; dotted keys address nested values (`limits.max-homes`). The key must
match exactly one line in one file, otherwise the candidates are listed and nothing changes. Lists,
block scalars and multi-document files are refused, as is `--set` on a running server unless
`--stop` stops, edits and starts it again. The original file is copied to
`.serverloader-config-backup/<timestamp>/`, and a broken YAML file is reported with its line instead
of being fixed silently. `--dry-run` prints the changed line as a diff and writes nothing. Editing is
YAML-only; `.json`, `.toml`, `.properties` and `.conf` configs are listed but not edited. Full rules:
[docs/plugins.md](plugins.md#editing-plugin-configs).

Limits: mods (`fabric.mod.json`, `mods.toml`) and Velocity/BungeeCord metadata are not parsed by this
command yet; a jar without `plugin.yml`/`paper-plugin.yml` is reported as such.

## Colors and completion

Status lines (`[ok]`, `[!]`, `[x]` and errors) are colored only when stdout is a terminal. Colors are
disabled automatically when output is redirected, when `NO_COLOR` is set (any value), and when
`TERM=dumb`; `--no-color` does the same unconditionally:

```bash
serverloader --no-color doctor
NO_COLOR=1 serverloader list
```

`completion bash|zsh|fish` prints a script built from the actual picocli command tree, so command
names and options stay in sync with the CLI:

```bash
# bash: current shell or ~/.bashrc
eval "$(serverloader completion bash)"

# zsh
serverloader completion zsh > "${fpath[1]}/_serverloader"

# fish
serverloader completion fish | source
```

The scripts were syntax-checked with `bash -n` and `zsh -n`; the fish script was inspected
but fish is not installed on the test machine, so it was not syntax-checked there. Bash completion
completes commands, their options and server names from `$SERVERLOADER_HOME/servers` (or
`~/.serverloader/servers`). Zsh and fish complete commands; zsh falls back to normal file completion
for the server argument after `props`/`worlds`, and fish was not available on the test machine.
