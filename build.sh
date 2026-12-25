#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"
echo "SiegeKills wird gebaut (JAR erstellen)..."
if ! command -v mvn >/dev/null 2>&1; then
    echo "FEHLER: Maven wurde nicht gefunden. Bitte Maven installieren."
    exit 1
fi
mvn -q clean package
echo
echo "FERTIG! Die fertige Datei liegt hier:"
echo "   $(pwd)/target/SiegeKills.jar"
echo "Kopiere sie in den plugins-Ordner deines Servers."
