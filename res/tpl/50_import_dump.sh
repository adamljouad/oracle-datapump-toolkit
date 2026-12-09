#!/bin/bash
# TARGET, come oracle. Import Data Pump. Chiede la password di __TGT_DB_USER__.
# Prima: 30_tgt_directory.sh, 35_tgt_tablespace.sql, 38_tgt_pulizia.sql e il dump copiato in __TGT_DP_PATH__.
# __TGT_TNS__ deve essere risolvibile anche su questo server (tnsnames.ora) oppure usare la forma ip:1521/servizio.
set -u
ls __TGT_DP_PATH__/__DUMP___*.dmp >/dev/null 2>&1 || { echo "Nessun dump in __TGT_DP_PATH__: copiarlo (40_copia.sh)"; exit 1; }
__PARLINE__
impdp __TGT_DB_USER__@__TGT_TNS__ \
  __IMPOPTS__
rc=$?
echo "impdp terminato con codice $rc"
echo "Errori nel log:"; grep -E "ORA-|IMP-" __TGT_DP_PATH__/imp___DUMP__.log | sort | uniq -c
exit $rc
