#!/bin/bash
# SORGENTE, come oracle. Export Data Pump. Chiede la password di __DB_USER__.
# Prima: ORACLE_SID e ORACLE_HOME impostati (serve per riprendere lo SCN al momento dell'export).
# Per un RAC: lanciarlo sul nodo dove sta la directory (cluster=n tiene tutto su quel nodo).
set -u
[ -d "__DP_PATH__" ] || { echo "Manca __DP_PATH__: lanciare prima 10_src_directory.sh"; exit 1; }
ls __DP_PATH__/__DUMP___*.dmp >/dev/null 2>&1 && { echo "Ci sono gia' dump con questo nome in __DP_PATH__: cambiare DUMP_FILE o spostarli"; exit 1; }
SCN="__SCN__"
__SCNBLOCK__
__PARLINE__
expdp __DB_USER__@__SRC_TNS__ \
  __EXPOPTS__
rc=$?
echo "expdp terminato con codice $rc"
echo "Controllare: tail -20 __DP_PATH__/exp___DUMP__.log   (deve finire con 'successfully completed')"
exit $rc
