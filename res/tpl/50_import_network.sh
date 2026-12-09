#!/bin/bash
# TARGET, come oracle. Import via network_link (nessun file di dump). Chiede la password di __TGT_DB_USER__.
# Prima: 30_tgt_directory.sh, 25_tgt_dblink.sql, 35_tgt_tablespace.sql.
set -u
SCN=""
if [ -n "${ORACLE_SID:-}" ]; then
  SCN=$(sqlplus -s / as sysdba <<'SQL' | tr -d ' \r\n'
set pagesize 0 feedback off heading off
select current_scn from v$database@__DBLINK__;
SQL
)
fi
case "$SCN" in ''|*[!0-9]*) echo "SCN dal sorgente non disponibile (db link?)"; exit 1 ;; esac
echo "SCN usato: $SCN"
__PARLINE__
impdp __TGT_DB_USER__@__TGT_TNS__ \
  __IMPOPTS__
rc=$?
echo "impdp terminato con codice $rc"
echo "Errori nel log:"; grep -E "ORA-|IMP-" __TGT_DP_PATH__/imp___DUMP__.log | sort | uniq -c
exit $rc
