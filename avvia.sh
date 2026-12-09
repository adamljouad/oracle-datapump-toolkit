#!/bin/bash
# Avvia Oracle Data Pump Toolkit. Sul server Oracle usa il JDK dentro ORACLE_HOME, se c'e'.
cd "$(dirname "$0")" || exit 1
J=java
[ -n "${ORACLE_HOME:-}" ] && [ -x "$ORACLE_HOME/jdk/bin/java" ] && J="$ORACLE_HOME/jdk/bin/java"
command -v "$J" >/dev/null 2>&1 || { echo "Java non trovato: installare un JRE 8 o successivo."; exit 1; }
exec "$J" -jar DataPumpToolkit.jar "$@"
