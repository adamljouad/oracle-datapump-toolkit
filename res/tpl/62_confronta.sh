#!/bin/bash
# Confronta i conteggi righe: portare conta_src.txt accanto a conta_tgt.txt e lanciare.
# Se hai usato REMAP_SCHEMA i nomi degli schemi differiscono: il confronto va fatto a mano.
[ -r conta_src.txt ] && [ -r conta_tgt.txt ] || { echo "Servono conta_src.txt e conta_tgt.txt"; exit 1; }
if diff <(sort conta_src.txt) <(sort conta_tgt.txt); then echo "Conteggi identici."; else echo "Ci sono differenze (righe < sorgente, > target)."; fi
