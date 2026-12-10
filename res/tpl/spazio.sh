#!/bin/bash
# Generato da Oracle Data Pump Toolkit. Controllo dello spazio per il controllo preliminare (nessuna modifica).
#   _run_src.sh bash ./_spazio.sh src                      -> stima dati/dump e spazio del dump sul sorgente
#   _run_tgt.sh bash ./_spazio.sh tgt <MB dati> <MB dump>  -> spazio del dump e dei tablespace sul target
# Stampa righe DPKIT_CHK;OK|KO|INFO;testo e DPKIT_SIZE;<MB dati>;<MB dump>;<metodo>.
MODE="${1:-src}"
ok() { echo "DPKIT_CHK;OK;$1"; }; ko() { echo "DPKIT_CHK;KO;$1"; }; inf() { echo "DPKIT_CHK;INFO;$1"; }
METODO="__METODO__"
# spazio libero in MB del filesystem che contiene $1 (risale alla prima cartella esistente)
free_mb() { local p="$1"; while [ -n "$p" ] && [ ! -d "$p" ]; do p="$(dirname "$p")"; done; df -Pm "$p" 2>/dev/null | awk 'NR==2{print $4}'; }
q() { sqlplus -s / as sysdba <<SQL | tr -d ' \r' | sed '/^$/d'
set heading off feedback off pagesize 0 verify off
$1
SQL
}

if [ "$MODE" = "src" ]; then
  MB="$(q "select nvl(round(sum(bytes)/1048576),0) from dba_segments where owner in (__SCHEMA_IN__);")"
  case "$MB" in ''|*[!0-9]*) ko "sorgente: non riesco a stimare la dimensione degli schemi (risposta di sqlplus: $(echo "$MB" | tr '\n' ' ' | head -c 200))"; exit 0 ;; esac
  DMB=$((MB * __DUMPPCT__ / 100)); [ "$DMB" -lt 50 ] && DMB=50
  echo "DPKIT_SIZE;$MB;$DMB;$METODO"
  inf "dati degli schemi: circa $MB MB; dump stimato: circa $DMB MB (__DUMPNOTE__)"
  if [ "$METODO" = "dump" ]; then
    F="$(free_mb "__DP_PATH__")"
    if [ -z "$F" ]; then ko "sorgente: non riesco a leggere lo spazio libero di __DP_PATH__"
    elif [ "$F" -lt $((DMB * 11 / 10)) ]; then ko "sorgente: spazio insufficiente per il dump in __DP_PATH__: liberi $F MB, servono circa $((DMB * 11 / 10)) MB"
    else ok "sorgente: spazio per il dump in __DP_PATH__: liberi $F MB, servono circa $DMB MB"; fi
  fi
else
  MB="${2:-0}"; DMB="${3:-0}"
  if [ "$METODO" = "dump" ] && [ "$DMB" -gt 0 ]; then
    F="$(free_mb "__TGT_DP_PATH__")"
    if [ -z "$F" ]; then ko "target: non riesco a leggere lo spazio libero di __TGT_DP_PATH__"
    elif [ "$F" -lt $((DMB * 11 / 10)) ]; then ko "target: spazio insufficiente per i dump in __TGT_DP_PATH__: liberi $F MB, servono circa $((DMB * 11 / 10)) MB"
    else ok "target: spazio per i dump in __TGT_DP_PATH__: liberi $F MB, servono circa $DMB MB"; fi
  fi
  # tablespace: quelli che esistono devono avere capacita residua, quelli mancanti vanno creati dove c'e' posto
  MISS=0; MISSL=""
  for it in __TSNEED__; do
    n="${it%%:*}"; rest="${it#*:}"; need="${rest%%:*}"; rest="${rest#*:}"; size="${rest%%:*}"; kind="${rest#*:}"
    [ "$need" -gt 0 ] 2>/dev/null || continue
    if [ "$kind" = "T" ]; then V="dba_temp_files"; else V="dba_data_files"; fi
    e="$(q "select count(*) from dba_tablespaces where tablespace_name='$n';")"
    if [ "$e" = "0" ]; then MISS=$((MISS + size)); MISSL="$MISSL $n"
    else
      cap="$(q "select round(nvl((select sum(greatest(bytes,maxbytes)) from $V where tablespace_name='$n'),0)/1048576 - nvl((select sum(bytes) from dba_segments where tablespace_name='$n'),0)/1048576) from dual;")"
      case "$cap" in ''|*[!0-9-]*) inf "target: tablespace $n: capacita residua non leggibile" ;;
        *) if [ "$cap" -lt "$need" ]; then ko "target: tablespace $n esiste ma ha spazio residuo (con autoextend) circa $cap MB, ne servono circa $need MB"
           else ok "target: tablespace $n: spazio residuo circa $cap MB, servono circa $need MB"; fi ;;
      esac
    fi
  done
  if [ "$MISS" -gt 0 ]; then
    DF="__DFDIR__"
    if [ -z "$DF" ]; then DF="$(q "select value from v\$parameter where name='db_create_file_dest';")"; fi
    case "$DF" in
      "") inf "target: tablespace da creare ($MISSL ): servono circa $MISS MB ma TGT_DF_DIR e db_create_file_dest sono vuoti, spazio non verificato" ;;
      +*) G="${DF#+}"; G="${G%%/*}"
          F="$(q "select nvl(max(free_mb),'') from v\$asm_diskgroup where name='$G';")"
          if [ -z "$F" ]; then inf "target: tablespace da creare ($MISSL ): servono circa $MISS MB, non leggo lo spazio del diskgroup $G"
          elif [ "$F" -lt "$MISS" ]; then ko "target: diskgroup $G: liberi $F MB, per creare i tablespace$MISSL servono circa $MISS MB"
          else ok "target: diskgroup $G: liberi $F MB, per creare i tablespace$MISSL servono circa $MISS MB"; fi ;;
      *)  F="$(free_mb "$DF")"
          if [ -z "$F" ]; then inf "target: tablespace da creare ($MISSL ): non leggo lo spazio di $DF"
          elif [ "$F" -lt "$MISS" ]; then ko "target: $DF: liberi $F MB, per creare i tablespace$MISSL servono circa $MISS MB"
          else ok "target: $DF: liberi $F MB, per creare i tablespace$MISSL servono circa $MISS MB"; fi ;;
    esac
  fi
fi
