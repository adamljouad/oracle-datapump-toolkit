#!/bin/bash
# SORGENTE, come oracle. Copia i dump sul target e confronta md5. Serve ssh/scp verso __TGT_HOST__.
set -u
cd "__DP_PATH__" || exit 1
FILES=$(ls __DUMP___*.dmp extra___DUMP__.dmp__COPYFILES__ 2>/dev/null)
[ -n "$FILES" ] || { echo "Nessun dump trovato in __DP_PATH__"; exit 1; }
ssh __SSH_USER__@__TGT_HOST__ "mkdir -p '__TGT_DP_PATH__'" || { echo "ssh verso __TGT_HOST__ non riuscito"; exit 1; }
scp $FILES __SSH_USER__@__TGT_HOST__:__TGT_DP_PATH__/ || exit 1
md5sum $FILES > /tmp/md5_dump.txt
echo "Controllo md5 sul target:"
ssh __SSH_USER__@__TGT_HOST__ "cd '__TGT_DP_PATH__' && md5sum -c" < /tmp/md5_dump.txt
