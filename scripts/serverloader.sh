#!/bin/sh
# Тонкий лаунчер ServerLoader для macOS/Linux.
# Ищет Java так же, как сама утилита: сначала javas/<major>/ в доме, потом PATH.
# Работает, даже если системной Java нет: главное, чтобы хоть какая-то была в доме.

set -u

APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
MAIN_CLASS=io.serverloader.cli.ServerLoaderCli
SL_HOME=${SERVERLOADER_HOME:-$HOME/.serverloader}

find_java_in_home() {
    [ -d "$SL_HOME/javas" ] || return 1
    # Самый свежий мажор: сортируем числовые имена папок.
    newest=$(ls -1 "$SL_HOME/javas" 2>/dev/null | grep -E '^[0-9]+$' | sort -n | tail -n 1)
    [ -n "$newest" ] || return 1
    candidate="$SL_HOME/javas/$newest/bin/java"
    [ -x "$candidate" ] || return 1
    printf '%s' "$candidate"
}

JAVA_BIN=$(find_java_in_home || true)
if [ -z "$JAVA_BIN" ]; then
    if command -v java >/dev/null 2>&1; then
        JAVA_BIN=$(command -v java)
    elif [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
        JAVA_BIN="$JAVA_HOME/bin/java"
    fi
fi

if [ -z "$JAVA_BIN" ]; then
    echo "ServerLoader: Java не найдена." >&2
    echo "Поставьте JDK и повторите, например:" >&2
    echo "  java -version            # проверить, есть ли Java в PATH" >&2
    echo "  brew install openjdk@25  # macOS (или apt install openjdk-25-jdk / winget install Microsoft.OpenJDK.25)" >&2
    exit 1
fi

exec "$JAVA_BIN" -Dfile.encoding=UTF-8 -cp "$APP_HOME/lib/*" "$MAIN_CLASS" "$@"
