# Autostart and crash recovery

`service` puts a server under the system service manager so it starts at boot/login and comes back
after a crash. Every platform gets a native, per-user job; the tool never calls `sudo` and never
writes a system-wide unit unless `--system` is passed explicitly (Linux/Windows only).

```bash
serverloader service install survival
serverloader service install survival --profile prod --no-restart
serverloader service install survival --dry-run
serverloader service install survival --stop          # stop a running server first
serverloader service install survival --bin /opt/serverloader/bin/serverloader
serverloader service status survival
serverloader service list
serverloader service uninstall survival
```

## What is installed

| OS | What is written | Start | Restart on crash |
| --- | --- | --- | --- |
| Linux | `~/.config/systemd/user/serverloader-<name>.service` | `systemctl --user enable --now` | `Restart=on-failure`, `RestartSec` from the profile (10 s by default) |
| macOS | `~/Library/LaunchAgents/io.serverloader.<name>.plist` | `launchctl bootstrap gui/<uid>` with `RunAtLoad` | `KeepAlive → SuccessfulExit=false` |
| Windows | `<server>/.serverloader-service.cmd` + schtasks task `ServerLoader\<name>` | task trigger `ONLOGON` | a retry loop in the `.cmd` launcher, up to 10 attempts, 10 s apart |

`--system` is only meaningful on Linux (unit in `/etc/systemd/system`, `WantedBy=multi-user.target`)
and must be run as root; the tool does not invoke `sudo` itself. On Windows `--system` creates an
`ONSTART` task, which needs administrator rights. On macOS `--system` is refused: system
LaunchDaemons are a different mechanism and are not supported.

The generated job runs `serverloader run <name> --profile <profile>` with an absolute path to the
tool's launcher, an absolute `--java` path (the one `run` would have chosen) and
`SERVERLOADER_HOME` pointing at the tool's home. The working directory is the server directory.

`--no-restart` disables the crash recovery only: the job still starts at boot/login. `--dry-run`
prints the exact unit/launcher content and paths, writes nothing, runs no system command and does
not touch `config.json`. `--stop` stops a running server before installing; without it a running
server is refused, so two processes never fight over the same world.

`config.json` keeps the list of installed services (`services` object: profile, platform, unit path,
server directory, restart flag, install time). `service list` and memory of `service uninstall` come
from that record, not from guessing which files look like ours.

## Status

```bash
$ serverloader service status survival
Сервис survival: установлен (macos / launchd)
  профиль:        default
  файл:           /Users/you/Library/LaunchAgents/io.serverloader.survival.plist
  состояние:      работает
  перезапусков:   1
  последний выход: 137
  детали:         launchd state=running, runs=2, последний выход=137
```

- Linux: `systemctl --user show` — `LoadState`, `ActiveState`, `NRestarts`, `ExecMainStatus`.
- macOS: `launchctl print gui/<uid>/<label>` — `state`, `runs`, `last exit code`.
- Windows: `schtasks /Query /FO LIST /V` — status, last run time, last result.

When a platform command is unavailable, the record is still shown with a warning instead of a made-up
state. A missing unit file is reported as such.

## Removing

`service uninstall <name>` asks the service manager to stop and unload the job, stops the server if
it is still alive, deletes the unit/launcher, runs `daemon-reload` on Linux, removes the record from
`config.json`, and verifies that launchd/schtasks no longer knows the job (a warning is printed if it
does). Logs inside the server folder (`logs/latest.log`, `logs/service.log`) stay as server data; the
rest of the server is untouched.

**Stop a service with `service uninstall`, not `serverloader stop`.** The tool's `stop` kills the
server process directly; from the service manager's point of view that is a crash, so the job starts
the server again. The same applies to `systemctl --user stop` / `launchctl kickstart -k` if you want
to keep the job installed for later.

## Limits and troubleshooting

- Supported: Linux with a working systemd user session, macOS with launchd, Windows with `schtasks`.
  BSD, containers without systemd, WSL without `systemd=true` and similar setups get a clear refusal
  (or a `systemctl` failure that rolls the install back), not a stray file.
- No `sudo`, no system-wide install without `--system`; a `--system` unit runs the server with the
  rights of the account that installed it.
- The server must not be running at install time (`--stop` is available). Uninstall always tries to
  leave no process behind.
- macOS protects `~/Documents`, `~/Desktop` and `~/Downloads`: a launchd agent cannot execute a
  launcher inside them (`Operation not permitted`, exit 126). Install the distribution somewhere
  else (for example `/opt/serverloader` or a folder under your home that is not one of those), or
  pass `--bin` with the real launcher path.
- Linux restart-on-crash uses the profile's `restartDelaySec` (default 10, exponential backoff is the
  tool's own `autoRestart`, not the unit).
- Windows `schtasks /TR` has a command-length limit; the generated `.cmd` wrapper keeps the task
  command short and holds the absolute paths.
- Logs: launchd writes both stdout and stderr to `servers/<name>/logs/service.log`; systemd writes to
  the user journal (`journalctl --user -u serverloader-<name>`); Windows writes to the same
  `service.log`.
