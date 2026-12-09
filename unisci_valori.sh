#!/bin/bash
# unisci_valori.sh: unisce valori_src.env e valori_tgt.env in un config.env completo,
# e avvisa se sorgente e target non sono compatibili.
#
# Uso:  ./unisci_valori.sh valori_src.env valori_tgt.env > config.env
#       (gli avvisi vanno a schermo, il file contiene solo la configurazione)
# Poi: controllare SRC_TNS / TGT_TNS / TGT_HOST e lanciare ./genera_kit.sh config.env

set -u
SRC="${1:-valori_src.env}"
TGT="${2:-valori_tgt.env}"
[ -r "$SRC" ] && [ -r "$TGT" ] || { echo "Uso: $0 valori_src.env valori_tgt.env > config.env" >&2; exit 1; }

get() { grep "^$2=" "$1" | head -1 | cut -d= -f2-; }
q()   { printf '%s="%s"\n' "$1" "$2"; }

S_CS=$(get "$SRC" SRC_CHARSET);   T_CS=$(get "$TGT" TGT_CHARSET)
S_CO=$(get "$SRC" SRC_COMPAT);    T_CO=$(get "$TGT" TGT_COMPAT)
S_CP=$(get "$SRC" SRC_CPU);       T_CP=$(get "$TGT" TGT_CPU)
S_VF=$(get "$SRC" SRC_VERSION);   T_VF=$(get "$TGT" TGT_VERSION_FULL)

# parallelismo: non oltre le CPU del server più piccolo
PAR=""
if [ -n "$S_CP" ] && [ -n "$T_CP" ]; then
  PAR=$(( S_CP < T_CP ? S_CP : T_CP ))
  [ "$PAR" -lt 1 ] && PAR=1
fi

# version= necessario solo se il target ha compatible più basso del sorgente
TVER=""
if [ -n "$S_CO" ] && [ -n "$T_CO" ] && [ "$S_CO" != "$T_CO" ]; then
  LOW=$(printf '%s\n%s\n' "$S_CO" "$T_CO" | sort -V | head -1)
  [ "$LOW" = "$T_CO" ] && TVER="$T_CO"
fi

# ---- avvisi (solo a schermo)
if [ "$S_CS" != "$T_CS" ]; then
  echo "ATTENZIONE: charset diverso (sorgente $S_CS, target $T_CS). Non procedere senza una prova." >&2
else
  echo "OK: charset uguale ($S_CS)." >&2
fi
if [ -n "$TVER" ]; then
  echo "ATTENZIONE: compatible del target ($T_CO) più basso del sorgente ($S_CO): serve version=$TVER nell'export (già inserito)." >&2
else
  echo "OK: compatible sorgente $S_CO, target $T_CO: version= non serve." >&2
fi
S_CDB=$(get "$SRC" SRC_CDB);      T_CDB=$(get "$TGT" TGT_CDB)
S_ST=$(get "$SRC" SRC_STORAGE);   T_ST=$(get "$TGT" TGT_STORAGE)
T_OMF=$(get "$TGT" TGT_OMF);      T_DFD=$(get "$TGT" TGT_DF_DIR)
S_ENC=$(get "$SRC" SRC_ENC);      S_ENCTS=$(get "$SRC" SRC_ENCTS)
S_LONG=$(get "$SRC" SRC_LONG);    T_WAL=$(get "$TGT" TGT_WALLET)
S_ENC=${S_ENC:-0}; S_ENCTS=${S_ENCTS:-0}; S_LONG=${S_LONG:-0}

# cifratura: se ci sono dati cifrati si attiva ENCRYPTION=yes (password chiesta al prompt)
ENCR=""
if [ "$S_ENC" -gt 0 ] || [ "$S_ENCTS" -gt 0 ]; then
  ENCR="yes"
  echo "ATTENZIONE: dati cifrati (TDE) nel sorgente. ENCRYPTION=yes inserito: expdp/impdp chiederanno una password per il dump." >&2
  case "$T_WAL" in OPEN*) ;; *) echo "ATTENZIONE: wallet del target non aperto (stato: ${T_WAL:-sconosciuto}): l'import dei dati cifrati fallira'." >&2 ;; esac
fi
[ "$S_LONG" -gt 0 ] && echo "Nota: $S_LONG colonne LONG/LONG RAW negli schemi: con METODO=network l'import di quelle tabelle fallisce (ORA-31679), usare METODO=dump." >&2

# multitenant
if [ "$S_CDB" = "YES" ] || [ "$T_CDB" = "YES" ]; then
  echo "Nota: multitenant (sorgente CDB=$S_CDB, target CDB=$T_CDB). SRC_TNS/TGT_TNS devono puntare al service del PDB, non a quello del CDB." >&2
fi

# dove creare i datafile sul target
DFDIR_OUT="$T_DFD"
if [ "$T_ST" = "ASM" ] && [ -z "$T_OMF" ]; then
  echo "ATTENZIONE: target su ASM senza db_create_file_dest: imposta TGT_DF_DIR=\"+NOME_DISKGROUP\" in config.env." >&2
elif [ "$T_ST" = "ASM" ]; then
  echo "OK: target su ASM con OMF ($T_OMF): i tablespace verranno creati senza percorso." >&2
  DFDIR_OUT=""
elif [ -z "$T_DFD" ] && [ -z "$T_OMF" ]; then
  echo "ATTENZIONE: nessun percorso datafile ne' OMF sul target: imposta TGT_DF_DIR in config.env." >&2
fi
if [ "$S_ST" = "ASM" ] && [ "$T_ST" = "FS" ]; then
  echo "Nota: sorgente su ASM, target su filesystem: i tablespace vanno ricreati con percorsi del filesystem (TGT_DF_DIR=$T_DFD)." >&2
fi

[ "$S_VF" != "$T_VF" ] && echo "Nota: versioni diverse (sorgente $S_VF, target $T_VF): normale se è lo stesso major." >&2
echo "Parallelismo proposto: $PAR (CPU sorgente $S_CP, target $T_CP)." >&2
echo "Da completare a mano in config.env: SRC_TNS, TGT_TNS e TGT_HOST (IP raggiungibile dal sorgente, non l'IP NAT 10.0.2.15)." >&2

APPS=$(get "$SRC" APP_SCHEMA | tr ',' '\n' | sed '/^$/d' | paste -sd, -)
TGT_DP=$(get "$TGT" TGT_DP_PATH); [ -z "$TGT_DP" ] && TGT_DP=$(get "$SRC" DP_PATH)

# ---- config.env
echo "# config.env generato il $(date '+%Y-%m-%d %H:%M') da unisci_valori.sh"
echo "# Le righe senza # sono i valori; quelle con # sono opzioni facoltative (togliere il # per attivarle)."
echo
echo "# ---------- connessioni"
q SRC_HOST "$(get "$SRC" SRC_HOST)"
echo "# alias di tnsnames.ora per il sorgente (es. testrac)"
q SRC_TNS  ""
echo "# ATTENZIONE: TGT_HOST deve essere l'IP raggiungibile dal sorgente (non 10.0.2.15 se la scheda e' NAT)"
q TGT_HOST "$(get "$TGT" TGT_HOST)"
echo "# alias di tnsnames.ora per il target, raggiungibile dal sorgente (es. TESTFORM_TGT)"
q TGT_TNS  ""
echo
echo "# ---------- cosa migrare"
q APP_SCHEMA "$APPS"
q DUMP_FILE  "$(get "$SRC" DUMP_FILE)"
q DP_DIR     "$(get "$SRC" DP_DIR)"
q DP_PATH    "$(get "$SRC" DP_PATH)"
q TGT_DP_PATH "$TGT_DP"
q FILESIZE   "$(get "$SRC" FILESIZE)"
q PARALLEL   "$PAR"
q SCN        "$(get "$SRC" SCN)"
echo
echo "# ---------- sorgente RAC? (TRUE aggiunge cluster=n all'export)"
q SRC_RAC "$(get "$SRC" SRC_RAC)"
echo
echo "# ---------- tablespace da creare sul target (NOME:MB, ricavati dal sorgente)"
q TS_LIST "$(get "$SRC" TS_LIST)"
echo "# cartella dei datafile sul target; vuoto = si usa OMF (db_create_file_dest)"
q TGT_DF_DIR "$DFDIR_OUT"
echo
if [ -n "$TVER" ]; then q TGT_VERSION "$TVER"; else echo '# TGT_VERSION=""'; fi
if [ -n "$ENCR" ]; then q ENCRYPTION "$ENCR"; else echo '# ENCRYPTION="yes"      # yes = dump cifrato con password al prompt (obbligatorio se ci sono dati TDE)'; fi
echo
cat <<'OPZ'
# ============================================================ OPZIONI (default tra virgolette)
# Metodo: dump = export su file + copia + import;  network = import diretto via db link (serve DBLINK)
# METODO="dump"
# DBLINK="LNK_SRC"
#
# Utente Data Pump e utente SSH per la copia
# DB_USER="system"
# SSH_USER="oracle"
#
# Nome del directory object sul target (default: lo stesso del sorgente)
# TGT_DP_DIR=""
#
# Export
# FLASHBACK="scn"              # scn = consistente a un SCN ripreso al momento dell'export; none = nessuno
# COMPRESSION="none"           # none | metadata_only | all  (all richiede la licenza Advanced Compression)
# EXCLUDE_STATS="yes"          # yes = non porta le statistiche (si raccolgono dopo)
# CONTENT="all"                # all | metadata_only | data_only
# INCLUDE_EXTRA="yes"          # yes = esporta anche ruoli, profili e db link (full=y include=ROLE,PROFILE,DB_LINK)
# EXTRA_EXPDP=""               # parametri extra, es: exclude=table:"IN ('LOG_TMP')"
#
# Import
# TABLE_EXISTS_ACTION="skip"   # skip | append | truncate | replace
# DISABLE_ARCHIVE_LOGGING="no" # yes = meno redo, ma NON usarlo se il target ha uno standby
# REMAP_SCHEMA=""              # es: APP:APP_NEW,HR:HR_NEW
# REMAP_TABLESPACE=""          # es: USERS:DATA01
# EXTRA_IMPDP=""               # parametri extra
OPZ
