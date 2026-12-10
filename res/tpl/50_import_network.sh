#!/bin/bash
# TARGET, come oracle. Import via network_link (nessun file di dump). Chiede la password di __TGT_DB_USER__.
# Prima: 30_tgt_directory.sh, 25_tgt_dblink.sql, 35_tgt_tablespace.sql.
# Lo SCN si legge dal sorgente attraverso il db link, collegandosi al target come __TGT_DB_USER__@__TGT_TNS__
# (lo stesso percorso che usa impdp: cosi' il db link e' quello del PDB giusto).
set -u
SCN=""
if [ "__USA_SCN__" = "1" ]; then
  PW="${DPKIT_PW:-}"
  if [ -z "$PW" ]; then read -r -s -p "Password di __TGT_DB_USER__ sul target (serve per leggere lo SCN): " PW; echo; fi
  OUT=$(sqlplus -s /nolog <<SQL 2>&1
whenever sqlerror exit failure
connect __TGT_DB_USER__/"$PW"@__TGT_TNS__
set pagesize 0 feedback off heading off
select 'SCN=' || current_scn from v\$database@__DBLINK__;
SQL
)
  SCN=$(printf '%s\n' "$OUT" | sed -n 's/^SCN=\([0-9][0-9]*\)$/\1/p' | head -1)
  if [ -z "$SCN" ]; then
    echo "SCN dal sorgente non disponibile. Risposta di sqlplus:"
    printf '%s\n' "$OUT" | sed 's#/[^@ ]*@#/***@#' | head -15
    echo "Controllare: passo 25_tgt_dblink.sql eseguito nel PDB giusto, db link __DBLINK__ pubblico, password, TNS __TGT_TNS__."
    exit 1
  fi
  echo "SCN usato: $SCN"
fi
__PARLINE__
impdp __TGT_DB_USER__@__TGT_TNS__ \
  __IMPOPTS__
rc=$?
echo "impdp terminato con codice $rc"
echo "Errori nel log:"; grep -E "ORA-|IMP-" __TGT_DP_PATH__/imp___DUMP__.log | sort | uniq -c
exit $rc
