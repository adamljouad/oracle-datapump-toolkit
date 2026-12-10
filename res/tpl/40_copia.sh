#!/bin/bash
# SORGENTE, come oracle. Copia i dump (con network solo i DDL) sul target e confronta md5. Serve ssh/scp verso __TGT_HOST__.
set -u
SSHO="-o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=10"
fail_ssh() { echo "ssh verso __TGT_HOST__ non riuscito. Prova come oracle: ssh -o BatchMode=yes __SSH_USER__@__TGT_HOST__ true"; echo "Se dice Host key verification failed: ssh-keygen -R __TGT_HOST__ e riaccetta la chiave; se chiede la password: ssh-copy-id __SSH_USER__@__TGT_HOST__"; exit 1; }
cd "__DP_PATH__" || exit 1
FILES=$(ls __COPYDUMPS__ __COPYFILES__ 2>/dev/null)
[ -n "$FILES" ] || { echo "Niente da copiare in __DP_PATH__ (dump o DDL)"; exit 1; }
ssh $SSHO __SSH_USER__@__TGT_HOST__ "mkdir -p '__TGT_DP_PATH__'" || fail_ssh
scp $SSHO $FILES __SSH_USER__@__TGT_HOST__:__TGT_DP_PATH__/ || exit 1
md5sum $FILES > /tmp/md5_dump.txt
echo "Controllo md5 sul target:"
ssh $SSHO __SSH_USER__@__TGT_HOST__ "cd '__TGT_DP_PATH__' && md5sum -c" < /tmp/md5_dump.txt
