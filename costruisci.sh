#!/bin/bash
# Ricostruisce DataPumpToolkit.jar dai sorgenti. Serve un JDK (javac), versione 8 o successiva.
# Uso: ./costruisci.sh        (crea DataPumpToolkit.jar nella cartella corrente)
set -e
cd "$(dirname "$0")"
D=$(mktemp -d)
if javac -version 2>&1 | grep -q ' 1\.8'; then OPT="-source 8 -target 8"; else OPT="--release 8"; fi
javac $OPT -encoding UTF-8 -d "$D" src/dpkit/*.java
cp -r res/* "$D"/
jar cfe DataPumpToolkit.jar dpkit.Main -C "$D" .
echo "Creato DataPumpToolkit.jar"
