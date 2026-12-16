ServerLoader 0.2.0 adds an interactive console, a second content source and safer dependency
handling, on top of the 0.1.0 server installer, updater, backups, RCON and autostart.

This is still an early release: commands and the `server.json` layout can change. Console messages are
in Russian; the code and documentation are in English.

What is new in 0.2.0:

- `console <server>` opens a line-by-line console over RCON against a running server, including one
  started by a service. Server commands are sent as typed; `:help`, `:players` and `:quit` are local.
  Ctrl-C leaves the console without stopping the server. History and arrow keys work in a terminal,
  and piped input works in scripts.
- Hangar (`https://hangar.papermc.io/api/v1`) is a second content source next to Modrinth. Search
  queries both and shows the source; `hangar:<slug>` or `--source hangar` installs from Hangar on
  Paper-family cores, Velocity and Waterfall, with sha256 verification. `plugins update` follows the
  source recorded in `server.json`, and content entries now carry `source`, `platform` and
  `hashAlgorithm`.
- Required Modrinth dependencies are resolved recursively before anything is written: depth limit 5,
  cycles and already installed projects skipped, optional dependencies reported, incompatible ones
  refused. A missing dependency or failed download rolls the whole add back; `--no-deps` turns
  resolution off.
- `doctor` now checks Java per server core, RCON on running servers, and installed autostart services
  that are present but not loaded.
- Autostart and crash recovery from 0.1.0 (`service install|status|uninstall|list`) are unchanged:
  systemd user units on Linux, launchd agents on macOS, `schtasks` plus a `.cmd` launcher on Windows.
- Release assets now include a separate `.sha256` file for the zip, the tar and the standalone jar.

What it can do today, in short: create servers from 67 audited cores, adopt servers installed by
hand, back up and restore worlds, update the core with a plan, backup and rollback point, manage
plugins and mods from Modrinth and Hangar, enable RCON, send commands, read logs, and run a server
under the system service manager.

Not there yet: editing plugin configs from the CLI, SpigotMC as a source (its API is closed), Hangar
`pluginDependencies` are reported but not installed, no GUI or colored output, no interactive file
transfer. Autostart is verified end to end on macOS; Linux and Windows are covered by unit tests and
CI but not by a live service run. `update --to` is live-tested for Paper, Fabric, Quilt and Spigot;
Spigot goes through BuildTools, so it needs `hub.spigotmc.org` and a few minutes per version.
Forge/NeoForge deliberately refuse a jar rollback.

Requirements: Java 21 or newer to run ServerLoader (server JDKs are downloaded by the tool), network
access to Mojang, PaperMC, Purpur, Fabric, Forge/NeoForge, Quilt, LegacyFabric, SpigotMC, Adoptium,
Modrinth and Hangar, and `git` in PATH only for Spigot/CraftBukkit builds.

Install: download `serverloader-0.2.0.zip` or `serverloader-0.2.0.tar`, unpack it, and run
`bin/serverloader setup` followed by `bin/serverloader --version`. The `serverloader-0.2.0-all.jar`
is a standalone build for `java -jar`.
