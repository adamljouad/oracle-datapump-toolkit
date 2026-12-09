#!/bin/bash
# TARGET, come oracle. Pulizia a fine lavoro: i file DDL contengono gli hash delle password, i dump contengono i dati.
# Chiede conferma per i DDL e, a parte, per i dump (in autonomia sul server i dump non si cancellano mai).
# Lanciarlo solo dopo aver controllato che l'import sia andato bene.
set -u
cd "__TGT_DP_PATH__" || exit 1
DDL=$(ls ddl___DUMP___*.sql 2>/dev/null)
DMP=$(ls __DUMP___*.dmp extra___DUMP__.dmp 2>/dev/null)
[ -n "$DDL$DMP" ] || { echo "Niente da pulire in __TGT_DP_PATH__"; exit 0; }
[ -n "$DDL" ] && { echo "DDL con hash delle password:"; ls -l $DDL; }
[ -n "$DMP" ] && { echo "Dump:"; ls -l $DMP; du -ch $DMP | tail -1; }
r=""; r2=""
if [ -n "$DDL" ]; then read -r -p "Cancello i file DDL? [s/N] " r; fi
if [ "$r" = "s" ]; then rm -f $DDL && echo "DDL cancellati."; else echo "DDL lasciati."; fi
if [ -n "$DMP" ]; then read -r -p "Cancello anche i DUMP (irreversibile)? [s/N] " r2; fi
if [ "$r2" = "s" ]; then rm -f $DMP && echo "Dump cancellati."; elif [ -n "$DMP" ]; then echo "Dump lasciati."; fi
exit 0
