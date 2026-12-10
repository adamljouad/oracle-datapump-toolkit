#!/bin/bash
# TARGET, come oracle. Crea la cartella e il directory object (per il dump o per il log dell'import).
# Prima: export ORACLE_SID=<sid del target>  e  ORACLE_HOME
set -u
if [ -d "__TGT_DP_PATH__" ]; then
  echo "La cartella __TGT_DP_PATH__ esiste gia': non l'ha creata il toolkit."
else
  mkdir -p "__TGT_DP_PATH__" || exit 1
  echo "creata dal toolkit il $(date '+%F %T') per __DUMP__" > "__TGT_DP_PATH__/.dpkit_creata"
fi
sqlplus -s / as sysdba <<'SQL'
whenever sqlerror exit failure
set feedback off linesize 200
col directory_path for a60
create or replace directory __TGT_DP_DIR__ as '__TGT_DP_PATH__';
grant read, write on directory __TGT_DP_DIR__ to __TGT_DB_USER__;
select directory_name, directory_path from dba_directories where directory_name = '__TGT_DP_DIR__';
SQL
rc=$?
df -h "__TGT_DP_PATH__"
[ $rc -eq 0 ] || { echo "ERRORE: il directory object __TGT_DP_DIR__ non e' stato creato (vedi l'errore ORA- sopra). In un PDB il nome DATA_PUMP_DIR non si puo' ridefinire: usa un altro nome, per esempio DP_DIR."; exit 1; }
