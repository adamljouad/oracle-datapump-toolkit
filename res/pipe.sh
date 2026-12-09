#!/bin/bash
# Generato da Oracle Data Pump Toolkit. Orchestratore: esegue una sequenza di passi sul SORGENTE e, via ssh, sul TARGET,
# staccato dal terminale (continua anche a programma chiuso). Gira sul server sorgente.
#   _pipe.sh start <TGT_HOST> <SSH_USER> <CONF s|n> <SRC:passo|TGT:passo>...   stdin: riga 1 password sorgente, riga 2 password target
#   _pipe.sh poll <offset>      stampa il log dal byte offset, lo stato dei passi (DPKIT_ST;passo;stato) e DPKIT_PIPE;run|codice|nessuna|interrotta;dimensione
#   _pipe.sh stop               ferma l'orchestratore (i job Data Pump gia' partiti sul server continuano)
# Le password restano solo nell'ambiente del processo (visibile solo a oracle e root): mai su disco, mai tra gli argomenti, mai nel log.
cd "$(dirname "$0")" || exit 1
KIT="$(basename "$PWD")"
LOG=log_pipe.txt; DONE=pipe.done; PIDF=pipe.pid; ST=stato_passi.txt

alive() { [ -f "$PIDF" ] && kill -0 "$(cat "$PIDF" 2>/dev/null)" 2>/dev/null; }

set_st() {
  local t; t="$(mktemp ./.st.XXXXXXXX)" || return
  { grep -v "^$1;" "$ST" 2>/dev/null; echo "$1;$2"; } > "$t"
  mv -f "$t" "$ST"
}

case "$1" in
  poll)
    off="${2:-0}"
    S=$(wc -c < "$LOG" 2>/dev/null || echo 0)
    [ "$S" -gt "$off" ] && head -c "$S" "$LOG" | tail -c +$((off + 1))
    echo
    [ -f "$ST" ] && sed 's/^/DPKIT_ST;/' "$ST"
    if [ -f "$DONE" ]; then echo "DPKIT_PIPE;$(cat "$DONE");$S"
    elif alive; then echo "DPKIT_PIPE;run;$S"
    elif [ -f "$PIDF" ]; then echo "DPKIT_PIPE;interrotta;$S"
    else echo "DPKIT_PIPE;nessuna;$S"; fi
    exit 0 ;;
  stop)
    if alive; then
      p="$(cat "$PIDF")"; pkill -TERM -P "$p" 2>/dev/null; kill -TERM "$p" 2>/dev/null
      echo "FERMATA"
    else echo "NON_IN_CORSO"; fi
    exit 0 ;;
  start)
    if alive; then echo "GIA_IN_CORSO $(cat "$PIDF")"; exit 3; fi
    shift
    IFS= read -r PIPE_PSRC; IFS= read -r PIPE_PTGT
    export PIPE_PSRC PIPE_PTGT
    rm -f "$DONE" "$PIDF"; : > "$LOG"
    SET=""; command -v setsid >/dev/null 2>&1 && SET=setsid
    $SET nohup bash -c 'echo $$ > "$1"; shift; exec bash ./_pipe.sh run "$@"' _ "$PIDF" "$@" < /dev/null > /dev/null 2>&1 &
    i=0; while [ ! -s "$PIDF" ] && [ "$i" -lt 50 ]; do sleep 0.1; i=$((i + 1)); done
    echo "AVVIATA pid $(cat "$PIDF" 2>/dev/null)"
    exit 0 ;;
  run) shift ;;
  *) echo "uso: _pipe.sh start|poll|stop"; exit 2 ;;
esac

# ---- esecuzione (processo staccato)
THOST="$1"; SSHU="$2"; CONF="$3"; shift 3
CUR=""
trap '[ -n "$CUR" ] && set_st "$CUR" "interrotto"; echo "[sequenza interrotta]" >> "$LOG"; echo 143 > "$DONE"; exit 143' TERM INT HUP
unset DPKIT_PW
echo "[sequenza avviata $(date '+%d/%m/%Y %H:%M:%S') - ${#} passi]" >> "$LOG"
for it in "$@"; do
  side="${it%%:*}"; step="${it#*:}"
  ans="s"
  case "$step" in
    36_tgt_ddl.sh|55_import_extra.sh|56_tgt_grant_ruoli.sh)
      if [ "$CONF" != "s" ]; then set_st "$step" "saltato (conferma negata in anticipo)"; echo "==== PASSO $step: saltato ====" >> "$LOG"; continue; fi ;;
  esac
  CUR="$step"; set_st "$step" "in corso..."
  echo "==== PASSO $step ($side) $(date '+%H:%M:%S') ====" >> "$LOG"
  OUT="$(mktemp ./.out.XXXXXXXX)"
  if [ "$side" = "SRC" ]; then
    printf '%s\n%s\n' "$PIPE_PSRC" "$ans" | bash ./_pw.sh _run_src.sh "$step" > "$OUT" 2>&1; rc=$?
  else
    printf '%s\n%s\n' "$PIPE_PTGT" "$ans" | ssh -o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=15 "$SSHU@$THOST" "bash '$KIT'/_pw.sh _run_tgt.sh '$step'" > "$OUT" 2>&1; rc=$?
  fi
  cat "$OUT" >> "$LOG"
  n="$(grep -o 'completed with [0-9]* error' "$OUT" | tail -1 | grep -o '[0-9]*')"
  rm -f "$OUT"
  if [ "$rc" -ne 0 ]; then
    set_st "$step" "ERRORE $rc"; echo "[il passo $step e' terminato con codice $rc: sequenza interrotta]" >> "$LOG"
    CUR=""; echo "$rc" > "$DONE"; exit "$rc"
  fi
  if [ -n "$n" ]; then set_st "$step" "CON $n errori"; else set_st "$step" "OK"; fi
  CUR=""
done
echo "[sequenza completata $(date '+%d/%m/%Y %H:%M:%S')]" >> "$LOG"
echo 0 > "$DONE"
