#!/bin/bash
# Generato da Oracle Data Pump Toolkit. Orchestratore: esegue una sequenza di passi sul SORGENTE e, via ssh, sul TARGET,
# staccato dal terminale (continua anche a programma chiuso). Gira sul server sorgente.
#   _pipe.sh start <TGT_HOST> <SSH_USER> <CONF s|n> <ONERR continua|ferma> <SRC:passo|TGT:passo>...   stdin: riga 1 password sorgente, riga 2 password target
#   _pipe.sh poll <offset>      stampa il log dal byte offset, lo stato dei passi (DPKIT_ST;passo;stato) e DPKIT_PIPE;run|codice|nessuna|interrotta;dimensione
#   _pipe.sh check <TGT_HOST> <SSH_USER>   controllo preliminare (righe DPKIT_CHK;OK|KO;descrizione), nessuna modifica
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

# passi da cui un passo dipende: se uno e' fallito, il passo viene saltato
dep_of() {
  case "$1" in
    20_export.sh|25_export_extra.sh|26_export_ddl.sql) echo "10_src_directory.sh" ;;
    40_copia.sh) echo "10_src_directory.sh 20_export.sh" ;;
    35_tgt_tablespace.sql) echo "30_tgt_directory.sh" ;;
    36_tgt_ddl.sh) echo "26_export_ddl.sql 40_copia.sh 30_tgt_directory.sh 35_tgt_tablespace.sql" ;;
    50_import.sh) echo "20_export.sh 40_copia.sh 25_tgt_dblink.sh 30_tgt_directory.sh 35_tgt_tablespace.sql" ;;
    55_import_extra.sh) echo "25_export_extra.sh 40_copia.sh 30_tgt_directory.sh" ;;
    56_tgt_grant_ruoli.sh) echo "26_export_ddl.sql 40_copia.sh 30_tgt_directory.sh" ;;
    90_pulizia_src.sh) echo "40_copia.sh 20_export.sh" ;;
    90_pulizia_tgt.sh) echo "50_import.sh" ;;
    95_rimuovi_src.sh) echo "40_copia.sh 20_export.sh" ;;
    95_rimuovi_tgt.sh) echo "50_import.sh" ;;
  esac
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
  check)
    TH="$2"; SU="$3"; SSHO="-o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=10"
    ok() { echo "DPKIT_CHK;OK;$1"; }; ko() { echo "DPKIT_CHK;KO;$1"; }
    [ -f ./_run_src.sh ] && ok "sorgente: script di avvio presente" || ko "sorgente: manca _run_src.sh (kit non copiato?)"
    bash ./_run_src.sh bash -c 'test -x "$ORACLE_HOME/bin/expdp"' && ok "sorgente: expdp trovato in ORACLE_HOME" || ko "sorgente: expdp non trovato (ORACLE_HOME/ORACLE_SID giusti?)"
    if [ -n "$TH" ]; then
      if ssh $SSHO "$SU@$TH" true 2>/tmp/dpkit_chk.err; then
        ok "ssh $SU@$TH senza password: funziona"
        ssh $SSHO "$SU@$TH" "test -f '$KIT'/_pw.sh && test -f '$KIT'/_run_tgt.sh" && ok "target: kit presente in ~/$KIT" || ko "target: kit non trovato in ~/$KIT (copia del kit non riuscita?)"
        ssh $SSHO "$SU@$TH" "bash '$KIT'/_run_tgt.sh bash -c 'test -x \"\$ORACLE_HOME/bin/impdp\"'" && ok "target: impdp trovato in ORACLE_HOME" || ko "target: impdp non trovato (ORACLE_HOME/ORACLE_SID giusti?)"
      else
        ko "ssh $SU@$TH non riuscito: $(tr '\n' ' ' < /tmp/dpkit_chk.err | cut -c1-160). Prova: ssh -o BatchMode=yes $SU@$TH true  (chiave cambiata: ssh-keygen -R $TH; password richiesta: ssh-copy-id $SU@$TH)"
      fi
      rm -f /tmp/dpkit_chk.err
    fi
    # spazio (dump e tablespace) e stima banda: righe DPKIT_CHK;OK|KO|INFO
    if [ -f ./_spazio.sh ]; then
      SP="$(bash ./_run_src.sh bash ./_spazio.sh src 2>&1)"
      echo "$SP" | grep '^DPKIT_CHK;'
      SZ="$(echo "$SP" | sed -n 's/^DPKIT_SIZE;//p' | tail -1)"
      MB="$(echo "$SZ" | cut -d';' -f1)"; DMB="$(echo "$SZ" | cut -d';' -f2)"; METODO="$(echo "$SZ" | cut -d';' -f3)"
      if [ -n "$TH" ] && [ -n "$MB" ]; then
        ssh $SSHO "$SU@$TH" "test -f '$KIT'/_spazio.sh && bash '$KIT'/_run_tgt.sh bash ./_spazio.sh tgt $MB $DMB" 2>/dev/null | grep '^DPKIT_CHK;'
        # banda verso il target: 64 MB di zeri via ssh (nessun file scritto sul target)
        T1=$(date +%s%N); dd if=/dev/zero bs=1M count=64 2>/dev/null | ssh $SSHO "$SU@$TH" 'cat > /dev/null' 2>/dev/null; RC=$?; T2=$(date +%s%N)
        MS=$(( (T2 - T1) / 1000000 ))
        if [ "$RC" -eq 0 ] && [ "$MS" -gt 0 ]; then
          BW=$(( 64 * 1000 / MS )); [ "$BW" -lt 1 ] && BW=1
          echo "DPKIT_CHK;INFO;banda sorgente -> target (ssh): circa $BW MB/s"
          if [ "$METODO" = "dump" ]; then
            CM=$(( DMB / BW / 60 ))
            echo "DPKIT_CHK;INFO;con METODO=dump la copia dei dump (circa $DMB MB) richiede $([ "$CM" -lt 1 ] && echo "meno di 1 min" || echo "circa $CM min") oltre all'export e all'import"
            [ "$CM" -ge 30 ] && echo "DPKIT_CHK;INFO;consiglio: copia lunga; METODO=network evita dump e copia (mai provato su sistemi reali), valutalo se hai un db link"
          elif [ "$METODO" = "network" ]; then
            NM=$(( MB / BW / 60 ))
            echo "DPKIT_CHK;INFO;con METODO=network i dati (circa $MB MB) viaggiano via db link: almeno $([ "$NM" -lt 1 ] && echo "meno di 1 min" || echo "circa $NM min") di rete, sorgente e target legati per tutta la durata"
            [ "$NM" -lt 10 ] && echo "DPKIT_CHK;INFO;consiglio: poca roba e rete buona, network e' adatto; per grandi volumi o rete lenta preferisci dump"
          fi
        fi
      fi
    fi
    echo "DPKIT_CHK;FINE;"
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
THOST="$1"; SSHU="$2"; CONF="$3"; ONERR="$4"; shift 4
BAD=" "; NBAD=0
CUR=""
trap '[ -n "$CUR" ] && set_st "$CUR" "interrotto"; echo "[sequenza interrotta]" >> "$LOG"; echo 143 > "$DONE"; exit 143' TERM INT HUP
unset DPKIT_PW
echo "[sequenza avviata $(date '+%d/%m/%Y %H:%M:%S') - ${#} passi]" >> "$LOG"
for it in "$@"; do
  side="${it%%:*}"; step="${it#*:}"
  ans="s"
  case "$step" in
    36_tgt_ddl.sh|55_import_extra.sh|56_tgt_grant_ruoli.sh|90_pulizia_src.sh|90_pulizia_tgt.sh|95_rimuovi_src.sh|95_rimuovi_tgt.sh)
      if [ "$CONF" != "s" ]; then set_st "$step" "saltato (conferma negata in anticipo)"; echo "==== PASSO $step: saltato ====" >> "$LOG"; continue; fi ;;
  esac
  # dipendenze: se un passo da cui dipende e' fallito, questo non ha senso e viene saltato
  skip=""
  for d in $(dep_of "$step"); do case "$BAD" in *" $d "*) skip="$d"; break ;; esac; done
  if [ -n "$skip" ]; then
    set_st "$step" "saltato (dipende da $skip in errore)"; echo "==== PASSO $step: saltato, dipende da $skip in errore ====" >> "$LOG"
    BAD="$BAD$step "; NBAD=$((NBAD + 1)); continue
  fi
  CUR="$step"; set_st "$step" "in corso..."; T0=$SECONDS
  echo "==== PASSO $step ($side) $(date '+%H:%M:%S') ====" >> "$LOG"
  OUT="$(mktemp ./.out.XXXXXXXX)"
  if [ "$side" = "SRC" ]; then
    printf '%s\n%s\n' "$PIPE_PSRC" "$ans" | bash ./_pw.sh _run_src.sh "$step" > "$OUT" 2>&1; rc=$?
  else
    # il db link (25) usa la password del SORGENTE al posto della risposta s/n
    [ "$step" = "25_tgt_dblink.sh" ] && ans="$PIPE_PSRC"
    printf '%s\n%s\n' "$PIPE_PTGT" "$ans" | ssh -o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=15 "$SSHU@$THOST" "bash '$KIT'/_pw.sh _run_tgt.sh '$step'" > "$OUT" 2>&1; rc=$?
  fi
  cat "$OUT" >> "$LOG"
  DUR=$((SECONDS - T0))
  n="$(grep -o 'completed with [0-9]* error' "$OUT" | tail -1 | grep -o '[0-9]*')"
  rm -f "$OUT"
  if [ "$rc" -eq 5 ]; then rc=0; [ -n "$n" ] || n="alcuni"; fi        # Data Pump: terminato con errori non fatali
  if [ "$rc" -ne 0 ]; then
    set_st "$step" "ERRORE $rc"; echo "---- esito $step: ERRORE $rc in ${DUR}s ----" >> "$LOG"
    if [ "$ONERR" = "continua" ]; then
      echo "[il passo $step e' terminato con codice $rc: proseguo con i passi che non ne dipendono]" >> "$LOG"
      BAD="$BAD$step "; NBAD=$((NBAD + 1)); CUR=""; continue
    fi
    echo "[il passo $step e' terminato con codice $rc: sequenza interrotta]" >> "$LOG"
    CUR=""; echo "$rc" > "$DONE"; exit "$rc"
  fi
  if [ -n "$n" ]; then set_st "$step" "CON $n errori"; echo "---- esito $step: CON $n errori in ${DUR}s ----" >> "$LOG"
  else set_st "$step" "OK"; echo "---- esito $step: OK in ${DUR}s ----" >> "$LOG"; fi
  CUR=""
done
if [ "$NBAD" -gt 0 ]; then
  echo "[sequenza finita $(date '+%d/%m/%Y %H:%M:%S'): $NBAD passi in errore o saltati]" >> "$LOG"; echo 1 > "$DONE"
else
  echo "[sequenza completata $(date '+%d/%m/%Y %H:%M:%S')]" >> "$LOG"; echo 0 > "$DONE"
fi
