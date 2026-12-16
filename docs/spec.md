# Спецификация ServerLoader (milestone 1)

Сжатое изложение согласованной спецификации: что считается готовым продуктом и какие решения
приняты. Полная версия — в брифе milestone 1; здесь то, по чему проверяется реализация.

## 1. Продукт

Кроссплатформенная консольная утилита (macOS, Linux, Windows) для обычного пользователя:
готовит окружение, скачивает серверное ядро Minecraft, настраивает и запускает сервер.
Все пути — `java.nio.file.Path`; никаких вызовов shell-утилит, поэтому Windows работает так же.

## 2. Дом утилиты

`$SERVERLOADER_HOME`, по умолчанию `~/.serverloader` (`%USERPROFILE%\.serverloader` на Windows):

```
javas/<major>/   JDK
servers/<name>/  серверы
cache/           проверенные загрузки
config.json      {"schema":1, "defaultJava":<major|null>}
```

Отдельный сервер может жить в произвольной папке (`create --dir`).

## 3. Java

- Источник JDK — Adoptium Temurin: `https://api.adoptium.net/v3/assets/latest/{feature}/hotspot?os=&architecture=&image_type=jdk&vendor=eclipse`,
  оттуда `package.link` + `package.checksum` (sha256). Распаковка в `javas/<major>/`.
- Дефолт «с запасом» — самая новая известная версия (сейчас 25).
- Приоритет выбора для запуска: `--java` → требование ядра → `config.json defaultJava` →
  самая новая установленная → системная из PATH.
- Требование ядра: Vanilla — `javaVersion.majorVersion` из version json; остальные — таблица
  по версии игры; Velocity — по своей версии.
- Нет нужной Java — не падать, а сказать какая нужна и предложить `java install <major>`.
- Команды: `java list`, `java install [major]`, `java default <major|auto>`, `java path <major>`.

## 4. Ядра (ровно пять)

| id | Источник | Контрольная сумма | Особенность |
| --- | --- | --- | --- |
| vanilla | Mojang version_manifest_v2 → version json | sha1 | без билдов |
| paper | `fill.papermc.io/v3/projects/paper` | sha256 | v2 API выключен (410) |
| purpur | `api.purpurmc.org/v2/purpur` | md5 | md5 выдаётся на конкретный билд |
| fabric | `meta.fabricmc.net` + инсталлятор Maven Fabric | sha1 | установка инсталлятором, «build» = версия загрузчика |
| velocity | `fill.papermc.io/v3/projects/velocity` | sha256 | прокси, без `nogui` |

Абстракция: `CoreProvider.listVersions()`, `.listBuilds(version)`, `.resolve(version, build)` →
`CoreArtifact{url, checksum(algo+value), javaMajor, build, kind}`. Все скачивания — в `cache/`
с проверкой суммы и атомарной подменой файла.

Вне milestone 1: forge, neoforge, quilt, spigot/BuildTools, folia, bungeecord, waterfall.

## 5. Манифест и профили

`servers/<name>/server.json`, schema 1:

```json
{"schema":1,"managedBy":"serverloader","name":"...",
 "core":{"id":"paper","version":"1.21.11","build":"133"},
 "jar":{"file":"server.jar","algo":"sha256","checksum":"..."},
 "created":"...","updated":"...","defaultProfile":"default",
 "profiles":{"default":{"java":"auto","memory":{"min":"2G","max":"2G"},
   "jvmArgs":[],"serverArgs":[],"port":null,"autoRestart":false,"restartDelaySec":10}}}
```

- Профили — разные наборы памяти/Java/аргументов у одного сервера. Команды `profiles list|add|set|remove|use`.
- Папка без `server.json` — чужой сервер: `list` помечает её как unmanaged и не меняет.
  Автоматическое подключение чужих серверов (`adopt`) — milestone 2.
- Команды: `create`, `list`, `update`, `profiles *`, `eula *`.

## 6. Запуск

`java <jvmArgs> -Xms<min> -Xmx<max> -jar <jar> <serverArgs> [nogui]`, где `nogui` добавляется всем
ядрам кроме Velocityи и не дублируется, если уже есть в `serverArgs`.

- stdout/stderr сервера идут в консоль как есть, stdin прокидывается в сервер.
- Ctrl-C (SIGINT) → shutdown-hook пишет в stdin `stop`, ждёт выхода (до 120s), затем завершает
  принудительно; код выхода утилиты — 0.
- Автоперезапуск по профилю: только для ненулевого выхода, задержка `restartDelaySec` удваивается,
  максимум 300s и 10 попыток, каждая попытка отмечается в логе.
- `stop` использует SIGTERM (сервер сохраняет мир и выходит), ждёт 120s, затем SIGKILL.
- `status` читает pid-файл и дополнительно проверяет командную строку процесса, чтобы
  переиспользованный PID не считался живым сервером.
- `restart` останавливает и поднимает сервер в фоне, лог — `logs/latest.log`.
- EULA: `eula=true` только при явном `--accept-eula` или `eula accept <name>`; без этого `run`
  отказывается стартовать с понятным сообщением.

## 7. Окружение

`doctor` — таблица проверок: дом и права на запись, свободное место, JDK в `javas/`, Java в PATH,
Java по умолчанию, для каждого сервера наличие jar/EULA и занятость порта. Код выхода 1 при проблемах.

`setup` — создаёт дом, `cache/`, `config.json`, ставит JDK по умолчанию (`--skip-java` — без скачивания).

`list` — таблица: имя, ядро, версия, build, java, профиль по умолчанию, статус (работает/остановлен);
чужие папки — отдельным блоком.

## 8. Обновление

`update <name> [--build N]` меняет только jar ядра и `server.json`. Мир, плагины, конфиги и
`server.properties` не трогаются. Порядок: скачать в `cache/` → проверить сумму → атомарно
подменить jar. Если сервер запущен — отказ с сообщением. Для Vanilla билдов нет, поэтому
`update` там идемпотентен и подсказывает, если вышла новая версия игры.

## 9. Распространение

Основной артефакт — `installDist` (Gradle application plugin): `bin/serverloader`, `lib/*.jar`
и тонкие лаунчеры `bin/serverloader.sh` / `bin/serverloader.bat`, которые ищут Java в `javas/`,
затем в PATH и подсказывают установку, если Java нет. Нативные бинарники (jpackage) и GraalVM —
не в этом milestone.

## 10. Тесты

- JUnit 5 без сети на фикстурах `src/test/resources/fixtures`: манифест Mojang, version json,
  билды Paper и Velocity, Purpur, Fabric meta, Adoptium; сравнение версий, таблица Java,
  память, профили и `server.json`, eula, `server.properties`, выбор Java по приоритету,
  сборка командной строки запуска, распаковка архивов.
- Smoke-тест с сетью: `create` + `run` до строки `Done` + `stop` для paper, fabric и velocity.
