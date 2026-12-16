ServerLoader 0.1.0 is the first public release of the command-line tool for Minecraft servers. It
installs a server into its own folder, downloads the core, picks a Java runtime, runs the server and
keeps the folder up to date, without requiring the sources or Gradle.

This is an early release: commands and the `server.json` layout can still change. Console messages
are in Russian; the code and documentation are in English.

What it can do today:

- Create servers from 67 audited cores in the catalog. Vanilla, Paper, Folia, Purpur, Leaf, Gale,
  Canvas, Pufferfish, NanoLimbo, SpongeVanilla, Mohist, Youer, Cardboard, BungeeCord, Fabric,
  Velocity, Waterfall, Travertine, Arclight and Crucible download a ready jar; Quilt, LegacyFabric,
  Forge and NeoForge run their own installers; Spigot and CraftBukkit are built with BuildTools.
  Proxies, Forge and NeoForge are handled with their own launch files and Java requirements.
- Adopt a server installed by hand. It reads the core and version from the folder and writes only
  `server.json`; worlds, configs and jars are not moved or rewritten. Servers installed by the tool
  can be updated with a plan, an automatic world backup and a rollback point.
- Manage backups (`backup create|list|restore`) as streaming zips of world, configs, plugins and mods.
- Install and update plugins and mods from Modrinth with the loader and game version of the core,
  sha512 verification and a record in `server.json`.
- Enable RCON, send one command (`cmd`), list players (`players`) and read `logs/latest.log` with
  `--lines` and `--follow`.
- Put a server under systemd, launchd or schtasks (`service install|status|uninstall|list`) so it
  starts at boot/login, restarts after a crash and is removed cleanly.
- Inspect the catalog (`cores list|versions`), manage JDKs (`java install`), profiles, EULA and run
  `doctor` for ports, disk, Java and missing jars.

Not there yet: SpigotMC (its API is closed) and Hangar are not integrated, plugin dependencies are
reported but not downloaded, hybrid and standalone cores need manual content placement, there is no
interactive console or GUI, and only `latest.log` is read by the log follower.

Requirements: Java 21 or newer on the machine that runs ServerLoader (server JDKs are downloaded by
the tool), network access to Mojang, PaperMC, Purpur, Fabric, Forge/NeoForge, Quilt, LegacyFabric,
SpigotMC, Adoptium and Modrinth, and `git` in PATH only for Spigot/CraftBukkit builds. Linux with
systemd, macOS with launchd and Windows with schtasks are supported for autostart; other systems can
still create, run and update servers.

Install: download `serverloader-0.1.0.zip` or `serverloader-0.1.0.tar`, unpack it, and run
`bin/serverloader setup` followed by `bin/serverloader --version`. The `serverloader-0.1.0-all.jar`
is a standalone build for `java -jar`.
