# ServerLoader

Консольная утилита для macOS, Linux и Windows: готовит окружение, скачивает почти любое серверное
ядро Minecraft и настраивает запуск. Один инструмент вместо ручного поиска ссылок на Mojang,
PaperMC и Adoptium.

```
serverloader create survival --core paper --version latest --accept-eula
serverloader run survival
```

## Что умеет (milestone 1)

- Ядра: **Vanilla** (Mojang), **Paper** и **Velocity** (PaperMC v3), **Purpur**, **Fabric**.
- Свой JDK: ставит Temurin из Adoptium в дом утилиты и запускает сервер именно им.
- Профили запуска: разные память/Java/аргументы для одного сервера («тест» и «прод»).
- Обновление ядра без потери мира, конфигов и плагинов.
- Остановка по Ctrl-C через штатный `stop`, автоперезапуск с backoff.
- `doctor`: Java, права, место на диске, порты, EULA.

Fabric/Forge/NeoForge (кроме Fabric), менеджер плагинов, GUI, RCON, бэкапы и systemd-сервисы —
вне milestone 1.

## Требования

- Java 21 или новее — только чтобы запустить саму утилиту (проверено на OpenJDK 25).
  Java для серверов утилита ставит сама.
- Сеть: Maven Central при сборке, API источников и Adoptium при установке.

## Сборка

```bash
./gradlew build           # компиляция + тесты
./gradlew installDist     # готовый дистрибутив в build/install/ServerLoader
./gradlew test            # только тесты (без сети, на сохранённых фикстурах)
```

Gradle ставить не нужно: в репозитории лежит wrapper (Gradle 9.9.4, checksum дистрибутива закреплён).
Байткод собирается с `--release 21`, поэтому сборка на JDK 25 даёт jar, работающий на JDK 21+.

После `installDist`:

```
build/install/ServerLoader/
├── bin/serverloader        сгенерированный лаунчер Gradle
├── bin/serverloader.sh     тонкий лаунчер: Java из javas/ → PATH, иначе подсказка
├── bin/serverloader.bat    то же для Windows
└── lib/*.jar
```

Скрипт `serverloader.sh` ищет Java в `javas/<major>/` дома утилиты, затем `java` в PATH, и если Java
нет совсем — говорит, что установить, вместо стектрейса.

## Дом утилиты

```
$SERVERLOADER_HOME (по умолчанию ~/.serverloader, Windows: %USERPROFILE%\.serverloader)
├── javas/<major>/     установленные JDK
├── servers/<name>/    серверы по умолчанию
├── cache/             скачанные и проверенные ядра и JDK
└── config.json        {"schema": 1, "defaultJava": 25}
```

Другой дом: `--home /path` или переменная `SERVERLOADER_HOME`. Отдельный сервер можно положить
в произвольную папку через `create --dir`.

## Быстрый старт

```bash
./build/install/ServerLoader/bin/serverloader setup          # дом + JDK 25 по умолчанию
./build/install/ServerLoader/bin/serverloader create survival --core paper --version latest --accept-eula
./build/install/ServerLoader/bin/serverloader run survival   # Ctrl-C = штатный stop
```

## Команды

### Серверы

| Команда | Что делает |
| --- | --- |
| `create <name> --core <id> --version <v\|latest> [--build N] [--dir PATH] [--java M] [--memory 2G] [--accept-eula]` | Ставит ядро и создаёт сервер |
| `run <name> [--profile p] [--java M]` | Запуск в текущем терминале, Ctrl-C → `stop` → корректный выход |
| `stop <name>` | Остановить запущенный сервер |
| `restart <name> [--profile p]` | Перезапуск в фоне, лог в `servers/<name>/logs/latest.log` |
| `status <name>` | Жив ли процесс, pid, профиль |
| `list` | Таблица серверов + чужие папки отдельным блоком |
| `update <name> [--build N]` | Обновить только jar ядра и `server.json` |

### Профили

| Команда | Что делает |
| --- | --- |
| `profiles list <name>` | Профили сервера |
| `profiles add <name> <profile> [--memory 1G:2G] [--java 21] [--jvm-arg ...] [--server-arg ...] [--port N] [--auto-restart] [--restart-delay S]` | Добавить профиль |
| `profiles set <name> <profile> [те же опции] [--clear-args]` | Изменить профиль |
| `profiles remove <name> <profile>` | Удалить профиль |
| `profiles use <name> <profile>` | Сделать профиль умолчанием |

### Java

| Команда | Что делает |
| --- | --- |
| `java list` | Что есть в `javas/` и в PATH |
| `java install [major]` | Скачать Temurin из Adoptium в `javas/<major>` (по умолчанию 25) |
| `java default <major\|auto>` | Java по умолчанию |
| `java path <major\|auto>` | Путь к `java` |

### Прочее

| Команда | Что делает |
| --- | --- |
| `eula accept <name>` / `eula status <name>` | Согласие с Minecraft EULA |
| `cores list` / `cores versions <core> [--all]` | Какие ядра и версии доступны |
| `doctor` | Диагностика окружения |
| `setup [--skip-java] [--java M]` | Создать дом, config.json, поставить JDK |

## Как выбирается Java

Приоритет ровно такой:

1. `--java` у команды (номер мажорной версии, путь к JDK или `auto`).
2. Требование ядра: у Vanilla — `javaVersion.majorVersion` из version json; у остальных —
   таблица по версии игры (≤1.16 → 8, 1.17 → 16, 1.18–1.20.4 → 17, 1.20.5–1.21.x → 21, 26.x → 25;
   Velocity 3.x → 17, 4.x → 21).
3. `config.json` → `defaultJava`.
4. Самая новая JDK в `javas/`.
5. Системная Java из PATH.

Если нужной версии нет — утилита не падает без объяснений, а пишет
`Поставьте её: serverloader java install <major>`. Если ядро просит 21, а стоит только 25,
берётся 25 (новая Java совместима) — это отмечается в выводе.

## Источники ядер

| Ядро | API | Проверка файла |
| --- | --- | --- |
| vanilla | `launchermeta.mojang.com/.../version_manifest_v2.json` → json версии → `downloads.server` | sha1 |
| paper, velocity | `fill.papermc.io/v3/projects/{project}/...` | sha256 |
| purpur | `api.purpurmc.org/v2/purpur/...` | md5 |
| fabric | `meta.fabricmc.net/v2/...` + инсталлятор из `maven.fabricmc.net` | sha1 |

Про PaperMC: старый v2 API (`api.papermc.io/v2`) **выключен** и отвечает `410 sunset`, поэтому
утилита работает только с v3 (`fill.papermc.io`). У v3 сразу есть sha256, так что проверка
контрольной суммы идёт без дополнительных запросов.

Про Fabric: готового серверного jar в meta больше нет (эндпоинт `/server/jar` отвечает 404),
поэтому скачивается официальный инсталлятор и запускается в папке сервера — он и создаёт
`fabric-server-launch.jar`. В `core.build` у Fabric хранится версия загрузчика.

## Раскладка сервера

```
servers/<name>/
├── server.jar                  файл ядра (у Fabric — fabric-server-launch.jar)
├── server.json                 манифест: ядро, контрольная сумма, профили
├── server.properties           дефолты (создаётся один раз, потом не трогается)
├── eula.txt                    eula=true только после явного согласия
├── logs/latest.log             лог фонового запуска (restart)
└── .serverloader-process.json  pid работающего процесса
```

`server.json` (schema 1):

```json
{
  "schema": 1,
  "managedBy": "serverloader",
  "name": "survival",
  "core": { "id": "paper", "version": "26.4", "build": "70" },
  "jar": { "file": "server.jar", "algo": "sha256", "checksum": "28ba4b33..." },
  "created": "2026-12-16T05:45:14.117117Z",
  "updated": "2026-12-16T05:45:14.117117Z",
  "defaultProfile": "default",
  "profiles": {
    "default": {
      "java": "auto",
      "memory": { "min": "2G", "max": "2G" },
      "jvmArgs": [],
      "serverArgs": [],
      "autoRestart": false,
      "restartDelaySec": 10
    }
  }
}
```

Папка без `server.json` считается **чужой** и управляется вручную: `list` показывает её отдельным
блоком, `run`/`update` для неё отказываются работать.

Отличие от спецификации в одном месте: поле суммы названо `jar.checksum` с явным алгоритмом
`jar.algo`, потому что у Purpur это md5, у Vanilla sha1, у Paper sha256 — поле с именем `sha256`
врало бы для двух ядер из пяти.

## EULA

Утилита не принимает лицензию за вас. `create` без `--accept-eula` пишет `eula=false`, `run`
отказывается стартовать и подсказывает:

```bash
serverloader eula accept survival
```

## Ошибки сети и контрольные суммы

- Все запросы к API — 3 попытки с нарастающей паузой, отдельно обрабатываются 5xx и 429;
  сообщение содержит URL и статус (`410` объясняется как «API выведен из эксплуатации»).
- Ядро сначала приезжает в `cache/`, проверяется по контрольной сумме и только потом атомарно
  подменяет `server.jar`. Оборванная загрузка не оставит сервер без рабочего jar.
- Несовпадение суммы удаляет испорченный файл и печатает ожидаемое и полученное значения.

## Разработка

```
src/main/java/io/serverloader/
├── cli/         picocli-команды и вывод
├── home/        дом утилиты и config.json
├── javaenv/     Adoptium, установка JDK, выбор Java
├── meta/        провайдеры ядер: mojang, paper, purpur, fabric
├── net/         HTTP с повторами и скачивание с проверкой
├── run/         запуск сервера, Ctrl-C, stop/status
├── server/      server.json, профили, eula, server.properties, установщик
└── util/        JSON, контрольные суммы, атомарная запись, распаковка архивов
```

Тесты (`./gradlew test`) работают без сети на фикстурах в `src/test/resources/fixtures`, снятых
с живых ответов API. Спецификация — `docs/spec.md`.
