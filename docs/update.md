# Updating an existing server to another game version

`serverloader update <name> --to <version>` changes only the core jar (or the loader launch file)
and the `core`/`jar` fields of `server.json`. The world, `server.properties`, plugins, mods and
profiles are not touched. To move to a new build of the same game version, use `update <name>`
without `--to` — that path is unchanged.

## The plan

Before changing anything the tool builds a plan and prints it:

```
План обновления survival:
  сейчас:  paper 26.2 build 135, Java 25
  будет:   paper 26.3 build 277, Java 25
  файл:    paper-26.3-277.jar (52.8 MiB), уже в кэше
  шаги:    backup create → точка отката → скачать и проверить → заменить paper-26.3-277.jar
  Java:    25 (25.0.2) (системная, ядро просит 25, в javas/ нужной версии нет)
```

- `--to` must be a version the core's source actually lists: Paper forks use the STABLE channel by
  default, so a version that only has ALPHA builds is refused with the `--channel alpha` hint.
- `--build N` pins a build/loader of the target version.
- The download size comes from an HTTP `HEAD` (`Content-Length`); a file already in `cache/` is
  shown as "уже в кэше" and no network call for the body is made.
- The required Java is `artifact.javaMajor()` for the target. If no suitable JDK exists in `javas/`
  or `PATH`, the command stops before changing anything and prints
  `serverloader java install <major>`. If the profile pins an older `--java`, it is refused as well.
- `--dry-run` prints the plan and exits; it never stops the server, makes a backup or writes files.
- If `plugins/` or `mods/` exist, the plan warns that some of them may not support the new version.

## Backup and rollback point

Every `--to` update makes a normal `backup create` (streaming zip of the world, configs, plugins and
mods) before touching the jar. `--no-backup` skips it and prints that the world may become
incompatible. Then the previous root `*.jar` files and `server.json` are copied into the hidden
`.serverloader-rollback/` directory of the server. That directory is excluded from backups.

If the server is running, `update --to` refuses unless `--stop` is passed; with `--stop` it sends
`stop`, waits for a clean exit and continues. A forced kill is reported.

After a successful update the rollback point stays until the next `--to` update. To return the
previous jar and the `core`/`jar` fields:

```bash
serverloader update survival --rollback
```

Rollback also refuses a running server without `--stop`, makes a backup of the current state first
(unless `--no-backup`) and deletes the rollback point after restoring. It restores only the jar and
the core fields; profiles, the world and configs stay current. The point is created only by
`update --to`, not by an ordinary build update.

`--to` is refused for Forge and NeoForge: their installer rewrites `libraries/`, and a jar-only
rollback point cannot return those files. Create a separate server for a different Forge line.
Fabric/Quilt/LegacyFabric save their root launch jars and the vanilla `server.jar`, which is enough
to switch back while the old loader libraries remain in `libraries/`.
