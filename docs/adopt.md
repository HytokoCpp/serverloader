# Adopting a server that was installed by hand

`serverloader adopt <path> [--name <name>] [--core <id>] [--version <version>] [--java <major|path>]`
connects an existing folder. It writes exactly one file — `server.json` — and never moves, rewrites
or deletes the world, `server.properties`, `eula.txt`, jars, libraries, plugins or mods. If the folder
is outside `$SERVERLOADER_HOME/servers/` (or the name differs from the folder name), the name and
path are added to `adopted.json` in the home so `run`, `status`, `backup` and `list` find it.

## What it detects

| Family | Evidence used |
| --- | --- |
| Paper, Folia, Purpur, Leaf, Leaves, Gale, Canvas, Lophine, Pufferfish | `META-INF/versions.list` in the root jar (`paper-26.4.jar`, `spigot-26.4-R0.1-SNAPSHOT.jar`, `*spigot-…`) |
| Spigot, CraftBukkit | `versions.list` marker, or pom `org.spigotmc:spigot` / `org.bukkit:craftbukkit` in old jars |
| Vanilla | `version.json` plus `Main-Class: net.minecraft.server.MinecraftServer` / `net.minecraft.bundler.Main` |
| Fabric / LegacyFabric | `fabric-server-launch.jar`, `libraries/net/fabricmc/fabric-loader/<ver>`, MC version from `server.jar/version.json` or `intermediary/<mc>` |
| Quilt | `quilt-server-launch.jar`, `libraries/org/quiltmc/quilt-loader/<ver>` |
| Forge | `libraries/net/minecraftforge/forge/<mc>-<build>`; launch is `unix_args.txt`/`win_args.txt` or the root shim jar |
| NeoForge | `libraries/net/neoforged/neoforge/<build>`; MC version is derived from the loader version |
| BungeeCord, Waterfall, Travertine | pom (`bungeecord-bootstrap`, `waterfall-bootstrap`, `travertine-bootstrap`) |
| Velocity | jar manifest title/version |
| SpongeVanilla, Mohist, Youer, Arclight, Crucible | the matching section of the jar manifest |
| Cardboard | `fabric.mod.json` id `cardboard` and `Fabric-Minecraft-Version` |
| NanoLimbo | `Main-Class: ua.nanit.limbo.NanoLimbo` (core only, version is not stored) |

Explicit `--core`, `--version` and `--java` override what was found. If the core or the version is not
determined, adopt writes nothing and prints what it found, followed by the exact
`serverloader adopt … --core … --version …` line to use.

The `server.json` gets `status: "adopted"`, the detected file as the launch file, `jar.algo: "none"`
(no checksum was published for this hand-installed jar), memory `2G`, Java `auto` unless `--java` was
given, and the port from an existing `server.properties`. `list` shows adopted servers next to owned
ones with `ИСТОЧНИК` = `принят`. `update` refuses adopted servers: it will not rewrite somebody
else's core jar.

## Known limits

- Vanilla folders older than the version that added `version.json` (checked: 1.13.2 and 1.12.2) have
  no game version in the jar. Fabric/LegacyFabric in the same folder are fine because
  `intermediary/<mc>` gives the version; a lone old vanilla jar asks for `--version`.
- NanoLimbo does not store its version in the jar (only a `BuildConfig` class), so adopt asks for
  `--version`.
- A real Cardboard installation is a Fabric server with the Cardboard mod in `mods/`. Adopt honestly
  calls it `fabric`; only a standalone Cardboard mod jar is detected as `cardboard` (and such a jar
  is not a runnable server by itself). Mods inside `mods/` are not inspected.
- Forge/NeoForge folders without `unix_args.txt`/`win_args.txt` and without a root shim jar, or a
  jar with an unknown `Main-Class`, are not guessed; the findings list the evidence and adopt asks
  for `--core`/`--version`.
- Proxy jars built from BungeeCord show their calendar version (`26.1-R0.1-SNAPSHOT` → `26.1`)
  rather than the game line PaperMC uses (`1.21`). The catalog's Java requirement for Waterfall and
  Travertine is fixed at 17, matching the BungeeCord family.
