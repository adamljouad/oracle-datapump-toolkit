#!/bin/bash
# TARGET, come oracle. Ruoli, profili e db link: prima si genera il DDL da rivedere, poi si importa se confermi.
# Da lanciare PRIMA di 50_import.sh (gli schemi possono dipendere dai ruoli).
set -u
impdp __TGT_DB_USER__@__TGT_TNS__ directory=__TGT_DP_DIR__ dumpfile=extra___DUMP__.dmp full=y \
  sqlfile=extra___DUMP__.sql logfile=imp_extra_sql___DUMP__.log || exit 1
echo "DDL generato: __TGT_DP_PATH__/extra___DUMP__.sql  (leggerlo: ruoli, profili, db link)"
read -r -p "Importare ruoli, profili e db link? [s/N] " r
[ "$r" = "s" ] || { echo "Saltato."; exit 0; }
impdp __TGT_DB_USER__@__TGT_TNS__ directory=__TGT_DP_DIR__ dumpfile=extra___DUMP__.dmp full=y \
  logfile=imp_extra___DUMP__.log
