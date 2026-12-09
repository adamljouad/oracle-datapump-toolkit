#!/bin/bash
# TARGET, come oracle. Profili, ruoli e utenti (password, quote, grant) dal DDL del passo 26. Dopo 35/38 e PRIMA di 50_import.sh.
# Si puo' rilanciare: gli ORA-01920/01921/02379 (esiste gia') sono normali.
set -u
cd "__TGT_DP_PATH__" || exit 1
FILES="ddl___DUMP___01_profili.sql ddl___DUMP___02_ruoli.sql ddl___DUMP___03_utenti.sql"
for f in $FILES; do [ -f "$f" ] || { echo "Manca $f in __TGT_DP_PATH__ (passi 26 e 40 fatti?)"; exit 1; }; done
echo "DDL da applicare (puo' contenere hash di password: non lasciarlo in giro):"
wc -l $FILES
read -r -p "Applicare profili, ruoli e utenti sul target? [s/N] " r
[ "$r" = "s" ] || { echo "Saltato."; exit 0; }
SEDX='__SEDREMAP__'      # con REMAP_SCHEMA/REMAP_TABLESPACE: nomi tra apici del sorgente -> nomi del target
for f in $FILES; do
  echo "== $f"
  sed -e "$SEDX" "$f" > "rimappato_$f" || exit 1
  sqlplus -s / as sysdba <<SQL
set define off echo off feedback on
whenever sqlerror continue
@rimappato_$f
exit
SQL
  rm -f "rimappato_$f"
done
echo "Fatto."
