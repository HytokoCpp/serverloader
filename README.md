# serverloader

[![build](https://github.com/HytokoCpp/serverloader/actions/workflows/build.yml/badge.svg)](https://github.com/HytokoCpp/serverloader/actions/workflows/build.yml)

Console tool for Minecraft servers. It creates a server directory, downloads the server core,
installs the JDK that core needs and runs the server with it.

The catalog lists the audited set of Minecraft server cores (67 entries) with their status; 22 entries that never existed or were not server cores were removed after a second check.
Ready-made jars are downloaded and installed directly: vanilla, paper, folia, purpur, leaf, leaves,
gale, canvas, lophine, pufferfish, nanolimbo, spongevanilla, mohist, youer, cardboard, bungeecord,
fabric, velocity, waterfall, travertine, arclight and crucible. Installer cores are set up by their
own installers: quilt (`quilt-installer`), legacyfabric (fabric-meta server profile), forge and
neoforge (`--installServer`). Spigot and craftbukkit are built locally by BuildTools — 5-10 minutes
and a JDK that matches the game version, no direct download links. The rest are marked as dead.
`serverloader cores list` prints all of them with status and source.

The core registry is data: each core is one entry in
[`src/main/resources/cores.json`](src/main/resources/cores.json), see [docs/cores.md](docs/cores.md).
Switching to a different fork of the same family is a catalog entry, not a code change.

Early stage. Commands and the `server.json` layout can still change. Console messages are printed in
Russian; the code and documentation are in English.

## Requirements

- Java 21 or newer to run the tool. Server JDKs are downloaded by the tool itself.
- Network access to Mojang, PaperMC, Purpur, Fabric, Forge/NeoForge, Quilt, LegacyFabric,
  SpigotMC (for BuildTools), Adoptium and Modrinth APIs. BuildTools also needs `git` in PATH.

## Install

Download the latest release from
[Releases](https://github.com/HytokoCpp/serverloader/releases/latest) and unpack it; no build is
needed. The zip and tar contain the launchers and the libraries: use
`serverloader-0.2.0.zip` on Windows or as a portable folder, `serverloader-0.2.0.tar` on Linux/macOS.
The standalone `serverloader-0.2.0-all.jar` runs with `java -jar` when the tool itself needs Java 21+.

```bash
tar -xf serverloader-0.2.0.tar -C /opt
ln -s /opt/serverloader-0.2.0/bin/serverloader /usr/local/bin/serverloader
serverloader setup
serverloader --version
```

On Windows unpack the zip and run `bin\serverloader.bat setup`. The release archive is built with
the commit hash and the `release` marker in `--version`; a build from source prints its own short
commit or `dev`.

`bin/serverloader` and `bin/serverloader.sh` look for Java in `<home>/javas` first and then in `PATH`;
`bin/serverloader.bat` does the same on Windows.

## Build from source

```bash
./gradlew build          # compile, run tests, build distributions
./gradlew installDist    # unpacked distribution in build/install/serverloader
build/install/serverloader/bin/serverloader --help
./gradlew fatJar         # one executable jar in build/libs
```

`./gradlew test` runs 308 tests and does not need the network: API responses are checked in under
`src/test/resources/fixtures`. Gradle comes from the wrapper, nothing has to be installed.

## Usage

```console
$ serverloader setup
  [ok] Дом утилиты: /Users/you/.serverloader
  серверы: /Users/you/.serverloader/servers
  JDK:     /Users/you/.serverloader/javas
  кэш:     /Users/you/.serverloader/cache
  [ok] Java по умолчанию: 25 (/Users/you/.serverloader/javas/25/bin/java)

$ serverloader create survival --core paper --version latest --accept-eula
  Ядро: Paper 26.4 build 70, нужна Java 25
  Скачивание paper-26.4-70.jar
  Ядро установлено: /Users/you/.serverloader/servers/survival/server.jar

  [ok] Сервер survival создан: /Users/you/.serverloader/servers/survival
  ядро:     Paper 26.3 build 277
  jar:      server.jar
  память:   2G
  Java:     25 (25.0.5.1) (требует ядро)
  EULA:     принята (eula=true)

$ serverloader list
  ИМЯ       ИСТОЧНИК  ЯДРО   ВЕРСИЯ  BUILD  JAVA  ПРОФИЛЬ  СТАТУС
  --------  --------  -----  ------  -----  ----  -------  ----------
  survival  наш       paper  26.3    277    auto  default  остановлен

$ serverloader run survival
```

`run` stays in the terminal, prints the server log as it comes and forwards stdin to the server.
Ctrl-C writes `stop` to the server, waits for a clean exit and leaves the tool with code 0.
A server started with `restart` runs in the background and writes to `servers/<name>/logs/latest.log`.

Other commands:

```bash
serverloader adopt /srv/mc                    # ready folder: only server.json is created
serverloader update survival                  # new build of the core, world and configs untouched
serverloader update survival --to 26.4 --dry-run # plan a game-version move, change nothing
serverloader update survival --to 26.4         # backup + rollback point + new core jar
serverloader update survival --rollback        # previous jar and core fields back
serverloader stop survival                    # SIGTERM, wait, then SIGKILL
serverloader status survival                  # pid and profile from the pid file
serverloader profiles add survival prod --memory 4G --java 25
serverloader run survival --profile prod
serverloader eula accept survival             # if create was called without --accept-eula
serverloader backup create survival --keep 5   # world, configs, plugins, mods in one zip
serverloader backup list survival
serverloader backup restore survival 20261216-074622-432.zip
serverloader plugins search luckperms         # Modrinth + Hangar search
serverloader plugins add survival luckperms  # choose the version for the core and verify sha512
serverloader plugins add survival hangar:ViaVersion
serverloader plugins add survival viabackwards  # required dependencies too
serverloader plugins add survival chunky --no-deps
serverloader plugins list survival             # managed vs manually placed files
serverloader plugins update survival           # old files under .serverloader-plugin-backup/
serverloader plugins remove survival luckperms
serverloader plugins info survival ViaVersion  # plugin or mod metadata from the jar
serverloader plugins config survival ViaVersion --get check-for-updates
serverloader plugins config survival SomePlugin --set limits.max-homes 12   # YAML, JSON, TOML
serverloader plugins config survival Essentials --set max-players 30        # .properties
serverloader plugins config survival ViaVersion --set check-for-updates false --stop
serverloader props survival get motd           # raw value
serverloader props survival set motd "Мой сервер" --stop
serverloader worlds survival list              # main world, dimensions, size, backup flag
serverloader worlds survival backup world --keep 5
serverloader worlds survival restore world 20261216-171105-942-world.zip
serverloader worlds survival delete world_test_nether --yes
serverloader completion bash                   # also zsh and fish
serverloader rcon enable survival --stop       # random password, port 25575
serverloader rcon status survival
serverloader cmd survival say hello           # one command through RCON
serverloader console survival                 # line-by-line console over RCON
serverloader players survival                 # online list, parsed from list
serverloader logs survival --lines 100        # logs/latest.log
serverloader logs survival --follow           # last 200 lines, then tail -f
serverloader service install survival          # autostart + restart on crash
serverloader service status survival
serverloader service list
serverloader service uninstall survival        # stop and remove the job
serverloader java install 21
serverloader cores list                        # catalog: id, status, source
serverloader cores list --available            # only what can be downloaded right now
serverloader cores versions paper
serverloader doctor                           # java, permissions, disk, ports, missing jars
```

## Where files go

`$SERVERLOADER_HOME`, `~/.serverloader` by default (`--home` or the environment variable overrides it):

```
~/.serverloader/
├── javas/25/          JDKs installed by the tool
├── servers/survival/  servers
├── backups/survival/  zip backups: world, configs, plugins, mods
├── cache/             downloaded and verified jars
├── adopted.json       adopted servers whose folders are outside servers/
└── config.json        {"schema": 1, "defaultJava": 25}
```

A server directory holds `server.jar`, `server.json` (core, checksum, profiles, content),
`server.properties`, `eula.txt`, `plugins/` or `mods/` and `logs/`. During an `update --to` it also
temporarily holds `.serverloader-rollback/` (previous jars and `server.json`), and updated plugins
keep their old file under `.serverloader-plugin-backup/`; both are excluded from backups.
`create --dir /srv/mc` puts a server outside the home directory.

`adopt <path>` connects a server that was installed by hand. It reads the core and version from the
folder itself: Forge/NeoForge version directories and `*_args.txt`, `fabric-server-launch.jar` plus
`libraries/net/{fabricmc,legacyfabric}`, `quilt-server-launch.jar`, `META-INF/versions.list` of
Paper-family and Spigot/CraftBukkit bundlers, pom files (BungeeCord, Waterfall, Travertine, old
Spigot), jar manifests (Velocity, SpongeVanilla, Mohist, Youer, Arclight, Crucible), `version.json`,
and `fabric.mod.json` (Cardboard). Only `server.json` is written; existing worlds, configs and jars
are not moved or changed. If something is not recognised, adopt prints what it found and asks for
`--core`/`--version` instead of guessing. `update` refuses adopted servers: the tool does not rewrite
someone else's core jar. Details and known limits: [docs/adopt.md](docs/adopt.md).

`backup create <name> [--keep 5]` writes a streaming zip with the world, configs, plugins and mods;
logs, cache, downloaded libraries, the core jar and `server.json` are excluded. Inside the archive
`backup-manifest.json` keeps the core version, profile, file count, size and a sha256 of the content.
`backup restore <name> <file>` refuses a running server, makes a backup of the current state, verifies
the archive and swaps the folder through a temporary directory; logs, cache, libraries, the core jar
and `server.json` stay as they are.

`update <name> --to <version>` first prints a plan (current and target core/build, required Java,
download size or cache hit), refuses to start if the target has no STABLE build or a suitable JDK is
missing, and changes nothing with `--dry-run`. A real run stops the server (`--stop`, otherwise a
running server is refused), makes `backup create`, copies the root jars and `server.json` into the
hidden `.serverloader-rollback/`, verifies the downloaded jar and atomically replaces it. The world,
configs, plugins and mods are not touched; `plugins/` and `mods/` only produce a compatibility
warning. `--no-backup` is possible but warns that the world may become incompatible.
`update <name> --rollback` returns the previous jars and the `core`/`jar` fields, with a backup of the
current state first. See [docs/update.md](docs/update.md).

`plugins search|add|list|update|remove` uses Modrinth v2 and Hangar. Modrinth covers plugins, mods and
datapacks for every supported core; Hangar adds Paper, Velocity and Waterfall plugins
(`hangar:<slug>` or `--source hangar`), searched together by default. `add` picks a loader/platform
that the core supports (`paper`/`spigot`/`bukkit`, `fabric`/`quilt`, `forge`, `neoforge`,
`velocity`, `bungeecord`/`waterfall`, Hangar `PAPER`/`VELOCITY`/`WATERFALL`), filters by the server's
game version, verifies the published sha512 (Modrinth) or sha256 (Hangar) and writes into `plugins/`
or `mods/`. Required Modrinth dependencies are resolved recursively (depth 5, cycles skipped, already
installed left alone), optional ones are reported, incompatible ones refuse the whole add; a missing
dependency rolls everything back (`--no-deps` turns resolution off). Hangar `platformDependencies`
are resolved the same way from the chosen platform. `server.json → content` records
each managed file with `source`, `platform` and `hashAlgorithm`; files placed by hand are shown as
unmanaged. `update` uses the recorded source, picks the newest suitable version and keeps the previous
file in the hidden `.serverloader-plugin-backup/`. Writes refuse a running server unless `--stop`;
`--dry-run` is available for add and update. See [docs/plugins.md](docs/plugins.md).

`rcon enable|disable|status` edits `server.properties` (`enable-rcon`, `rcon.port`, `rcon.password`)
without touching comments or other keys, keeps the password/port in `server.json → rcon`, and
generates a new random 16-character password on every enable. A running server is refused unless
`--stop`; the change applies after a restart. `cmd` sends one command through the built-in Source
RCON client (login/command/response, multipacket responses joined, timeouts and clear errors for a
stopped server, disabled RCON, a wrong password and a busy port) and `players` parses the answer of
`list`. `console` is an interactive line-by-line session over the same client: server commands plus
`:help`, `:players` and `:quit`; Ctrl-C leaves the console without stopping the server, and history /
arrow keys work in a terminal. `logs [--lines N] [--follow]` reads `logs/latest.log`, with a follower that survives a
missing, rotated or truncated file. RCON is unencrypted and listens on all interfaces: keep the
port behind a firewall. See [docs/rcon.md](docs/rcon.md).

`props` reads and edits `server.properties` without dropping comments, blank lines or unrelated keys;
`props <server> get [key]` and `set`/`unset` refuse a running server unless `--stop`, which stops it,
edits and starts it again. `worlds <server> list|info|backup|restore|delete` finds the `level-name`
world, `DIM-1`/`DIM1`, Paper `dimensions/...`, and `*_nether`/`*_the_end` folders. World backups keep
the newest `--keep N` archives under `backups/<server>/worlds/<world>/`, so a whole-server
`backup restore` never sees a partial archive. `worlds restore` needs a stopped server, saves the
current world first, verifies the archive manifest and `level.dat`, then swaps in only that world
folder; delete needs `--yes` and a stopped server. `plugins info` reads plugin metadata
(`plugin.yml`, `paper-plugin.yml`) or mod metadata (`fabric.mod.json`, `quilt.mod.json`,
`META-INF/mods.toml`, `META-INF/neoforge.mods.toml`) from the jar, shows the type and compares
`depend` with installed plugin/mod names; `plugins list` adds a `ТИП` column. `plugins config`
prints existing and expected paths and its configs with `--list`; `--get` and `--set` edit one scalar
in YAML, Java properties, JSON or TOML, preserving comments, order and formatting, with a backup under
`.serverloader-config-backup/` and `--dry-run` for the diff. `completion bash|zsh|fish` prints an
autocompletion script built from the real command tree. Status lines are colored only in a
terminal: `--no-color` and `NO_COLOR` disable it, redirected output stays plain. See
[docs/daily.md](docs/daily.md).

`service install|status|uninstall|list` registers the server with the native service manager:
systemd user unit on Linux, launchd agent on macOS, `schtasks` task plus a `.cmd` launcher on Windows.
The job runs `run` at boot/login, keeps the profile, pins absolute paths (launcher, Java,
`SERVERLOADER_HOME`), restarts after a crash unless `--no-restart`, and is recorded in `config.json`.
`--dry-run` prints the unit and writes nothing; a running server is refused unless `--stop`.
`--system` is Linux/Windows only and needs administrator rights; the tool never calls `sudo`.
Uninstall stops the job, deletes it and verifies it is gone; stop a managed service with
`service uninstall`, not `serverloader stop`. See [docs/service.md](docs/service.md).

Java for a run is chosen in this order: `--java`, the requirement of the core, `defaultJava` from
`config.json`, the newest JDK in `javas/`, then `java` from `PATH`.

## Sources

- Vanilla: Mojang version manifest and version JSON, sha1 check.
- Paper and Velocity: PaperMC v3 API (`fill.papermc.io`), sha256 check. The old v2 API is shut down
  and answers `410`, so it is not used.
- Purpur: `api.purpurmc.org/v2`, md5 check.
- Leaf, Gale: GitHub releases, the file is picked by regex from the release assets.
- Pufferfish: Jenkins job per game line (`ci.pufferfish.host`), the build artifact is the jar.
- Fabric: version metadata from `meta.fabricmc.net`, server jar is produced by the official Fabric
  installer in the server directory (`fabric-server-launch.jar`).
- Folia, Waterfall, Travertine: same PaperMC v3 API as Paper and Velocity.
- Leaves, Lophine, NanoLimbo: GitHub releases; the file is picked by regex from release assets.
- Canvas: Jenkins builds; BungeeCord: last successful Jenkins artifact (its anonymous API is closed).
- SpongeVanilla: Maven repository, sha1 from the sidecar file.
- Mohist, Youer, Banner: api.mohistmc.com, sha256 from the build metadata.
- Cardboard: Modrinth project versions, sha1/sha512 from the file entry.
- PaperMC builds default to the STABLE channel: a fresh game version with only alpha builds is not
  picked by `--version latest` until it has a stable one, `--channel alpha` forces alpha.
- JDKs: Adoptium Temurin, sha256 check, unpacked into `javas/<major>`.
- Plugins and mods: Modrinth v2 search/project/version APIs, sha512 check; Hangar v1 project/version
  APIs, sha256 check, platforms PAPER/VELOCITY/WATERFALL.

Downloads go to `cache/`, are checked against their checksum when the source publishes one and only
then atomically replace the jar in the server directory. Sources without published checksums
(Leaf, Gale, Pufferfish) print a warning and are stored unverified.

## What is next

These are the known gaps, not a roadmap promise:

- `plugins config` edits existing scalars only: no YAML sequences/block scalars, JSON arrays or TOML
  arrays/tables, and no `.conf`/`.ini`/`.cfg`; Velocity/BungeeCord metadata is not parsed;
- SpigotMC has no usable public API, so it is not a content source; Hangar covers only Paper,
  Velocity and Waterfall plugins;
- autostart and crash recovery are verified end to end on macOS; on Linux and Windows they are covered
  by unit tests and CI, not by a live system service run;
- `update --to` is live-tested for Paper, Fabric, Quilt and Spigot; Spigot goes through BuildTools
  (slow and machine-dependent), Forge/NeoForge deliberately refuse because a jar rollback cannot
  restore `libraries/`;
- no GUI, no interactive file transfer; the console is one command per line, colors are limited to
  status markers.

## License

MIT, see [LICENSE](LICENSE).
