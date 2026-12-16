ServerLoader 0.3.0 adds editing of plugin YAML configs from the CLI and automatic installation of
Hangar dependencies, on top of the 0.2.0 console, Hangar source and dependency handling.

This is still an early release: commands and the `server.json` layout can change. Console messages are
in Russian; the code and documentation are in English.

What is new in 0.3.0:

- `plugins config <server> <plugin> --list|--get <key>|--set <key> <value>` edits YAML plugin
  configs in place under `plugins/<name>/` and `config/<name>/`. Keys are YAML paths such as
  `limits.max-homes`; the key must match exactly one line in one file, otherwise the candidates are
  listed and nothing changes. Comments, key order, indentation, line endings and the existing quote
  style are preserved, and a value that needs quoting is quoted and escaped automatically.
- Only scalar values are edited: mappings, sequences, block scalars and multi-document files are
  refused with a clear message. Every write is parsed with SnakeYAML before it lands, and a file that
  is already broken is reported with its line instead of being repaired silently. The original file
  is copied to `.serverloader-config-backup/<timestamp>/`, which backups skip.
- `--dry-run` prints a one-line unified diff and writes nothing, even while the server is running. A
  real edit refuses a running server; `--stop` stops it cleanly, edits and starts it again with the
  same profile, while `--profile` and `--java` override the relaunch. Live check: setting
  `check-for-updates` in ViaVersion's `config.yml` restarted the server to `Done` with the new value,
  and a corrupt file was refused with its line.
- Hangar `platformDependencies` are installed recursively like Modrinth required dependencies:
  depth 5, platform filter (PAPER/VELOCITY/WATERFALL), cycles, installed and already planned
  projects skipped, optional ones reported but not installed, and a failure rolls back every file and
  `content` entry. `--no-deps` skips them. Live check: `plugins add hangar:ViaRewind` installed
  ViaRewind, ViaBackwards and ViaVersion, and the server enabled all three.
- `plugins info` prints Hangar platform dependencies with required/optional markers and warns about
  required ones that are not installed.
- The test suite now has 291 tests, all offline.

What it can do today, in short: create servers from 67 audited cores, adopt servers installed by
hand, back up and restore worlds, update the core with a plan, backup and rollback point, manage
plugins and mods from Modrinth and Hangar including their required dependencies, edit plugin YAML
configs, enable RCON, send commands, read logs, and run a server under the system service manager.

Not there yet: `plugins config` edits YAML scalars only (no lists, block scalars, TOML, JSON or
properties), SpigotMC has no usable public API, Hangar covers only Paper, Velocity and Waterfall
plugins, and there is no GUI or interactive file transfer. Autostart is verified end to end on macOS;
Linux and Windows are covered by unit tests and CI but not by a live service run. `update --to` is
live-tested for Paper, Fabric, Quilt and Spigot; Spigot goes through BuildTools, so it needs
`hub.spigotmc.org` and a few minutes per version. Forge/NeoForge deliberately refuse a jar rollback.

Requirements: Java 21 or newer to run ServerLoader (server JDKs are downloaded by the tool), network
access to Mojang, PaperMC, Purpur, Fabric, Forge/NeoForge, Quilt, LegacyFabric, SpigotMC, Adoptium,
Modrinth and Hangar, and `git` in PATH only for Spigot/CraftBukkit builds.

Install: download `serverloader-0.3.0.zip` or `serverloader-0.3.0.tar`, unpack it, and run
`bin/serverloader setup` followed by `bin/serverloader --version`. The `serverloader-0.3.0-all.jar`
is a standalone build for `java -jar`.
