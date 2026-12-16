# RCON and logs

`serverloader` can turn on the RCON remote console of a server, send one command through it and show
the players online. The client is built in: the Source RCON protocol is implemented in
`io.serverloader.run.RconClient` / `RconPacket`, no external jar or `mcrcon` binary is needed.
The same section also covers `logs`, which reads `logs/latest.log` without `tail`/`less`.

RCON is a plain TCP protocol with password authentication and **no encryption**. The server listens
on all interfaces (`0.0.0.0`), so keep the RCON port behind a firewall and never reuse a password
from somewhere else. The password is generated locally and stored twice: in `server.properties`
(Minecraft needs it there) and in `server.json` (so `status`, `cmd` and `players` do not depend on
hand-editing properties).

## Commands

```bash
serverloader rcon enable survival            # random 16-char password, port 25575
serverloader rcon enable survival --port 25576
serverloader rcon enable survival --stop     # stop a running server first
serverloader rcon disable survival           # enable-rcon=false, password and port kept
serverloader rcon status survival
serverloader cmd survival say hello
serverloader cmd survival "whitelist add Steve"
serverloader players survival
serverloader logs survival --lines 100
serverloader logs survival --follow
```

## rcon enable / disable / status

`rcon enable`:

- refuses a running server unless `--stop` is passed; with `--stop` the server is stopped cleanly
  first (`rcon enable` needs to change a config file, and the running server would overwrite it on
  shutdown);
- checks that the port is free by binding it on `127.0.0.1` before writing anything;
- generates a new random 16-character password on every `enable` (the old one is replaced);
- edits only `enable-rcon`, `rcon.port` and `rcon.password` in `server.properties`, keeping
  comments, order and every other key, and appends the keys when they are missing;
- writes the same password/port into `server.json → rcon`.

`rcon disable` sets `enable-rcon=false` and keeps `rcon.port` and `rcon.password`, so a later
`rcon enable` is not required to make the old password work again — but `enable` always rotates it.
A running server is refused unless `--stop`.

Both commands print that the change applies on the next start: `serverloader restart survival` (or
`run`).

`rcon status` shows whether RCON is enabled, and the port and password when it is. It reads
`server.properties` first and falls back to `server.json → rcon` when the properties file has no
RCON keys. Without RCON it prints the command that enables it.

## cmd and players

`cmd <server> <command...>` sends the command without a leading `/` through RCON and prints what the
server returned. A command that returns nothing (for example `say`) prints
`Команда выполнена; сервер не вернул текста.` The command must be a server command, not a console
feature: RCON cannot open an interactive console, send file transfers, show colors or read `stdin`.

`players <server>` runs `list` over RCON and parses the vanilla answer
(`There are 0 of a max of 20 players online: ...`). If Minecraft changes that wording the raw reply
is printed with a warning instead of a wrong number.

Both require a running server with RCON enabled. Errors are translated into the next step:

| Situation | Message |
| --- | --- |
| server stopped | `Сервер <name> не запущен.` + `serverloader run <name>` |
| RCON disabled | `RCON у сервера <name> выключен.` + `rcon enable ... --stop`, restart note |
| empty password | asks to run `rcon enable` again |
| wrong password | `Неверный пароль RCON.` + check `rcon.password` |
| nothing listening | `Не удалось подключиться к RCON ...` + check status/port |
| no answer in 10 s | server hung or another process on the port |
| port busy at enable | choose another `--port` |

## Logs

`logs <server> [--lines N] [--follow]` reads `servers/<name>/logs/latest.log`:

- `--lines N` (default 200) prints the last N lines;
- `--follow` prints the same last N lines for context and then streams new lines as the server
  writes them, like `tail -n N -f`. Ctrl-C stops it;
- when the log does not exist yet, `logs` says so; with `--follow` it waits for the file to appear;
- a missing file, an empty file and a truncated/rotated log are handled: after truncation the
  follower restarts from the beginning of the new file, partial lines wait for their newline, and
  UTF-8 characters split across reads are decoded correctly;
- only `latest.log` is read; old rotated logs are not. The file is read as UTF-8 and written by the
  server on its own; `logs` never changes it.

`logs` does not need RCON and works while the server is running or stopped.

## Protocol notes

The client uses the standard packet layout: little-endian length (`10 + body`), request id, packet
type (`3` login, `2` command, `0` response), body and two trailing NUL bytes. Minecraft can split a
big response into several response packets with the same request id; the client reads the first with
a 10-second timeout and then drains further packets for 300 ms, joining them in arrival order. A
wrong password is answered with request id `-1` and becomes a clear error rather than an empty
result. The connection always goes to `127.0.0.1`; the port is taken from the settings above.

## Limits

- RCON must be enabled and the server restarted after the change; there is no hot reload.
- No interactive console or command completion: one command per invocation.
- No file upload/download, no colored output, no access to the server's own console input.
- No player-specific actions beyond commands the server itself provides (`kick`, `op`, ...).
- RCON binds all interfaces; the tool does not open or forward the port for you.
