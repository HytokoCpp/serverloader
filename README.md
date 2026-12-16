# ServerLoader

CLI-загрузчик серверов Minecraft на Java: ставит, обновляет и запускает сервер в одной папке.
Цель — не держать в голове ссылки на API Mojang и PaperMC и не собирать сервер руками.

## Статус

Milestone 1 в работе. Сейчас готов фундамент: сборка, структура проекта, тестовая инфраструктура.
Набор команд CLI, раскладка папки установки, формат `loader.json` и логика `eula` ещё согласуются
с пользователем, поэтому в коде их пока нет — точка входа печатает только версию.

## Требования

- JDK 21 или новее (проверено на OpenJDK 25). Gradle ставить не нужно: в репозитории лежит wrapper,
  он сам скачает Gradle 9.9.4.
- Сеть при первой сборке (Maven Central) и при установке серверов.

## Сборка и запуск

```bash
./gradlew build      # компиляция + тесты + jar и дистрибутивы в build/
./gradlew test       # только тесты
./gradlew run        # запуск приложения
./gradlew run --args="<аргументы CLI>"
```

Готовый дистрибутив: `build/install/ServerLoader/bin/ServerLoader` (результат `./gradlew installDist`).

Байткод собирается с `--release 21`, поэтому jar запускается на любом JDK 21+,
даже если сборка шла на более новом JDK.

## Структура

```
build.gradle.kts            сборка (плагины application + java, toolchain-настройки, JUnit 6)
settings.gradle.kts         имя проекта
gradle/wrapper/             wrapper: Gradle 9.9.4, checksum дистрибутива закреплён
src/main/java/io/serverloader/
    Main.java               точка входа
    Version.java            версия приложения
    util/Hashing.java       sha1/sha256 для проверки скачанных файлов
src/test/java/...           JUnit 5/6 тесты
```

## Планируемые команды (черновик, не финальная спецификация)

```bash
serverloader create <name> --type vanilla|paper --version <ver>|--latest [--accept-eula]
serverloader start <name> [--memory 2G]
serverloader list
serverloader update <name>
```

## Источники серверов

- Vanilla: `version_manifest_v2.json` Mojang → JSON конкретной версии → `downloads.server.url` + `sha1`,
  sha1 проверяется после скачивания.
- Paper: PaperMC v3 API (`https://fill.papermc.io/v3/projects/paper/versions/{version}/builds`).
  Важное уточнение: старый v2 API (`api.papermc.io/v2/...`) выключен и отвечает `410 sunset`,
  поэтому интеграция целится в v3; в v3 уже отдаётся `sha256` файла, и он тоже будет проверяться.

## Вне scope milestone 1

Fabric/Forge/NeoForge, менеджер плагинов, GUI, RCON, бэкапы, systemd/Windows-сервисы,
авторизация и мультипользовательский режим.
