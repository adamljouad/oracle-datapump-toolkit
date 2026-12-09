#!/bin/bash
# SORGENTE, come oracle. Export di ruoli, profili e db link (non inclusi nell'export per schema).
set -u
expdp __DB_USER__@__SRC_TNS__ \
  __EXTOPTS__
rc=$?
echo "expdp terminato con codice $rc (log: __DP_PATH__/exp_extra___DUMP__.log)"
exit $rc
