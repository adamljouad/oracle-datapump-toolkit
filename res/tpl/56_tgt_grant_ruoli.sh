#!/bin/bash
# TARGET, come oracle. Grant dei ruoli custom (sistema, ruoli annidati, oggetti) e grant sugli oggetti dei tuoi utenti. DOPO 50_import.sh: gli oggetti devono esistere.
# Si puo' rilanciare: gli ORA-01920/01921/02379 (esiste gia') sono normali.
set -u
cd "__TGT_DP_PATH__" || exit 1
FILES="ddl___DUMP___04_grant_ruoli.sql"
for f in $FILES; do [ -f "$f" ] || { echo "Manca $f in __TGT_DP_PATH__ (passi 26 e 40 fatti?)"; exit 1; }; done
echo "DDL da applicare (puo' contenere hash di password: non lasciarlo in giro):"
wc -l $FILES
read -r -p "Applicare le grant dei ruoli sul target? [s/N] " r
[ "$r" = "s" ] || { echo "Saltato."; exit 0; }
for f in $FILES; do
  echo "== $f"
  sqlplus -s / as sysdba <<SQL
set define off echo off feedback on
whenever sqlerror continue
@$f
exit
SQL
done
echo "Fatto."
