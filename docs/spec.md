# Specification (milestone 1)

Condensed version of the agreed specification: what counts as done and which decisions were made.

## 1. Product

A cross-platform console tool (macOS, Linux, Windows) for a regular user: it prepares the
environment, downloads a Minecraft server core, configures and runs the server. All paths go
through `java.nio.file.Path`; no shell utilities are invoked, so Windows behaves the same way.

## 2. Tool home

`$SERVERLOADER_HOME`, `~/.serverloader` by default (`%USERPROFILE%\.serverloader` on Windows):

```
javas/<major>/   JDKs
servers/<name>/  servers
cache/           verified downloads
config.json      {"schema":1, "defaultJava":<major|null>}
```

A server can live in an arbitrary directory (`create --dir`).

## 3. Java

- JDK source: Adoptium Temurin,
  `https://api.adoptium.net/v3/assets/latest/{feature}/hotspot?os=&architecture=&image_type=jdk&vendor=eclipse`,
  `package.link` plus `package.checksum` (sha256). Unpacked into `javas/<major>/`.
- Default is the newest known version (currently 25), so a JDK is installed "with headroom".
- Selection order for a run: `--java`, core requirement, `config.json defaultJava`, newest JDK in
  `javas/`, `java` from `PATH`.
- Core requirement: Vanilla uses `javaVersion.majorVersion` from the version JSON; other cores use
  a table keyed by the game version (`1.16` and older → 8, `1.17` → 16, `1.18`–`1.20.4` → 17,
  `1.20.5`–`1.21.x` → 21, `26.x` → 25); Velocity 3.x → 17, 4.x → 21.
- A missing JDK is not a hard failure: the message names the version and suggests `java install <major>`.
- Commands: `java list`, `java install [major]`, `java default <major|auto>`, `java path <major>`.

## 4. Cores

The registry is data: `src/main/resources/cores.json`, one entry per core with `id`, `name`,
`family`, `sourceType`, `source`, `versions`, `artifact`, `checksum`, `java`, `noGui`, `notes`,
`docs`. Providers are chosen by `sourceType`, so a core of an existing type needs no code.
How to add one: `docs/cores.md`.

| sourceType | Cores | Checksum |
| --- | --- | --- |
| `mojang` | vanilla | sha1 from the version JSON |
| `papermc-v3` | paper, folia, velocity, waterfall, travertine | sha256 from the API |
| `purpur` | purpur | md5 per build |
| `fabric` | fabric (installed by the official Fabric installer) | sha1 sidecar |
| `github-releases` | leaf, gale | none published |
| `jenkins` | pufferfish | none published |
| `static-url` | — (supported, no live core yet) | optional sidecar |
| `buildtools` | spigot, craftbukkit | not downloadable, reported as "requires a build" |

Abstraction: `CoreProvider.listVersions()`, `.listBuilds(version)`, `.resolve(version, build)` →
`CoreArtifact{url, checksum(algo+value), javaMajor, build, kind}`. Every download goes to `cache/`,
is verified against its checksum when the source publishes one and only then atomically replaces the
server jar.

Out of milestone 1: forge, neoforge, quilt, bungeecord, a real BuildTools build for spigot.

## 5. Manifest and profiles

`servers/<name>/server.json`, schema 1:

```json
{"schema":1,"managedBy":"serverloader","name":"...",
 "core":{"id":"paper","version":"1.21.11","build":"133"},
 "jar":{"file":"server.jar","algo":"sha256","checksum":"..."},
 "created":"...","updated":"...","defaultProfile":"default",
 "profiles":{"default":{"java":"auto","memory":{"min":"2G","max":"2G"},
   "jvmArgs":[],"serverArgs":[],"port":null,"autoRestart":false,"restartDelaySec":10}}}
```

- Profiles hold memory, Java, JVM and server arguments; commands:
  `profiles list|add|set|remove|use`.
- A directory without `server.json` is somebody else's server: `list` shows it as unmanaged and
  never modifies it. Adopting foreign servers is milestone 2.
- Commands: `create`, `list`, `update`, `profiles *`, `eula *`.

## 6. Running

`java <jvmArgs> -Xms<min> -Xmx<max> -jar <absolute path to jar> <serverArgs> [nogui]`; `nogui` is
added for every core except Velocity and is not duplicated if already present in `serverArgs`.

- Server stdout/stderr go to the console as they are, stdin is forwarded to the server.
- Ctrl-C (SIGINT) runs a shutdown hook: it writes `stop` to stdin, waits for the exit (up to 120s),
  then destroys the process. The tool exits with code 0.
- Auto restart from the profile applies to non-zero exits only; the delay doubles per attempt,
  capped at 300s and 10 attempts, every attempt is logged.
- `stop` uses SIGTERM (the server saves the world and exits), waits 120s, then SIGKILL.
- `status` reads the pid file and additionally checks the process command line, so a reused PID is
  never reported as a live server.
- `restart` stops the server and starts it in the background, output goes to `logs/latest.log`.
- EULA: `eula=true` only after an explicit `--accept-eula` or `eula accept <name>`; otherwise `run`
  refuses to start with an explanation.

## 7. Environment checks

`doctor` prints a table: home and write permissions, free space, JDKs in `javas/`, `java` in `PATH`,
default Java, and per server the presence of the jar, the EULA state and the port. Exit code 1 when
something is wrong.

`setup` creates the home, `cache/`, `config.json` and installs the default JDK (`--skip-java` skips
the download).

`list` prints name, core, version, build, java, default profile and status; unmanaged directories
are listed separately.

## 8. Update

`update <name> [--build N]` replaces the core jar and `server.json` only. Worlds, plugins, configs
and `server.properties` are not touched. Order: download to `cache/`, verify the checksum, atomically
replace the jar. A running server makes the command refuse.

## 9. Distribution

The main artifact is `installDist` (Gradle application plugin): `bin/serverloader`, `lib/*.jar` and
thin launchers `bin/serverloader.sh` / `bin/serverloader.bat` that look for Java in `javas/`, then in
`PATH`, and explain how to install Java when nothing is found. Native images (jpackage) and GraalVM
are out of scope.

## 10. Tests

- JUnit 5, offline, against fixtures in `src/test/resources/fixtures` taken from live API responses:
  Mojang manifest and version JSON, Paper and Velocity builds, Purpur, Fabric meta, Adoptium.
  Covered: version comparison, Java table, memory parsing, profiles and `server.json`, EULA,
  `server.properties`, Java selection order, launch command line, archive extraction.
- Smoke test with network: `create` + `run` until `Done` + `stop` for paper, fabric and velocity.
