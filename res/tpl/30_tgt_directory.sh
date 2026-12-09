#!/bin/bash
# TARGET, come oracle. Crea la cartella e il directory object (per il dump o per il log dell'import).
# Prima: export ORACLE_SID=<sid del target>  e  ORACLE_HOME
set -u
mkdir -p "__TGT_DP_PATH__" || exit 1
sqlplus -s / as sysdba <<'SQL'
set feedback off linesize 200
col directory_path for a60
create or replace directory __TGT_DP_DIR__ as '__TGT_DP_PATH__';
grant read, write on directory __TGT_DP_DIR__ to __TGT_DB_USER__;
select directory_name, directory_path from dba_directories where directory_name = '__TGT_DP_DIR__';
SQL
df -h "__TGT_DP_PATH__"
