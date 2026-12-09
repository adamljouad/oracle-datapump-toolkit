#!/bin/bash
# Generato da Oracle Data Pump Toolkit. Uso: _bg.sh <wrapper> <passo>   (la password arriva dallo stdin, una riga)
# Lancia il passo staccato dal terminale (sopravvive alla chiusura della finestra e alla caduta della connessione).
# Il passo gira tramite _pw.sh, quindi senza prompt della password; log in log_bg_<passo>.txt, codice di uscita in bg_<passo>.done.
cd "$(dirname "$0")" || exit 1
W="$1"; S="$2"; B="${S%.*}"
LOG="log_bg_$B.txt"; DONE="bg_$B.done"; PIDF="bg_$B.pid"
if [ -f "$PIDF" ] && [ ! -f "$DONE" ] && kill -0 "$(cat "$PIDF")" 2>/dev/null; then echo "GIA_IN_CORSO $(cat "$PIDF")"; exit 3; fi
IFS= read -r PW
rm -f "$DONE" "$PIDF"; : > "$LOG"
export DPKIT_PW="$PW"
SET=""; command -v setsid >/dev/null 2>&1 && SET=setsid
$SET nohup bash -c 'echo $$ > "$4"; bash ./_pw.sh "$1" "$2" > "$3" 2>&1; echo $? > "$5"' _ "$W" "$S" "$LOG" "$PIDF" "$DONE" < /dev/null > /dev/null 2>&1 &
i=0; while [ ! -s "$PIDF" ] && [ "$i" -lt 50 ]; do sleep 0.1; i=$((i+1)); done
echo "AVVIATO $B pid $(cat "$PIDF" 2>/dev/null)"
