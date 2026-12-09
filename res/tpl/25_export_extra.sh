#!/bin/bash
# SORGENTE, come oracle. Export di ruoli, profili e db link degli schemi migrati (non inclusi nell'export per schema).
set -u
# Filtri sui nomi in un parfile: esporta SOLO i profili, i ruoli e i db link collegati agli schemi migrati (non tutti quelli del database).
cat > extra___DUMP__.par <<'EOP'
__EXTPAR__
EOP
expdp __DB_USER__@__SRC_TNS__ \
  __EXTOPTS__
rc=$?
echo "expdp terminato con codice $rc (log: __DP_PATH__/exp_extra___DUMP__.log)"
exit $rc
