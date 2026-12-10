#!/bin/bash
# SORGENTE, come oracle. Crea la cartella del dump e il directory object.
# Prima: export ORACLE_SID=<sid dell'istanza di questo nodo>  e  ORACLE_HOME
set -u
if [ -d "__DP_PATH__" ]; then
  echo "La cartella __DP_PATH__ esiste gia': non l'ha creata il toolkit."
else
  mkdir -p "__DP_PATH__" || exit 1
  echo "creata dal toolkit il $(date '+%F %T') per __DUMP__" > "__DP_PATH__/.dpkit_creata"
fi
sqlplus -s / as sysdba <<'SQL'
whenever sqlerror exit failure
set feedback off linesize 200
col directory_path for a60
create or replace directory __DP_DIR__ as '__DP_PATH__';
grant read, write on directory __DP_DIR__ to __DB_USER__;
select directory_name, directory_path from dba_directories where directory_name = '__DP_DIR__';
SQL
rc=$?
df -h "__DP_PATH__"
[ $rc -eq 0 ] || { echo "ERRORE: il directory object __DP_DIR__ non e' stato creato (vedi l'errore ORA- sopra). In un PDB il nome DATA_PUMP_DIR non si puo' ridefinire: usa un altro nome, per esempio DP_DIR."; exit 1; }
