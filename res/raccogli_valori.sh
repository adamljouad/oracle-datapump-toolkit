#!/bin/bash
# raccogli_valori.sh: raccoglie i valori per il brogliaccio Data Pump.
#
# Uso (come utente oracle, sul server del database):
#   export ORACLE_SID=testrac1            # SID dell'istanza su QUESTO server
#   export ORACLE_HOME=/u01/app/oracle/product/19.0.0/dbhome_1
#   ./raccogli_valori.sh src [SCHEMA1,SCHEMA2,...]   # sul sorgente (schemi: se omessi, tutti quelli applicativi)
#   ./raccogli_valori.sh tgt                         # sul target
#
# Produce nella cartella corrente:
#   valori_src.env / valori_tgt.env   (NOME=valore, da unire con unisci_valori.sh)
#   report_src.txt / report_tgt.txt   (informazioni da leggere: schemi, tablespace, spazio, rete)
# Usa "sqlplus / as sysdba": nessuna password, nessuna rete. Non modifica nulla nel database.

set -u

MODE="${1:-}"
case "$MODE" in
  src|tgt) ;;
  *) echo "Uso: $0 src|tgt [SCHEMA1,SCHEMA2,...]"; exit 1 ;;
esac
SCHEMI_ARG="${2:-}"

: "${ORACLE_SID:?imposta ORACLE_SID, es: export ORACLE_SID=testrac1}"
: "${ORACLE_HOME:?imposta ORACLE_HOME}"
export PATH="$ORACLE_HOME/bin:$PATH"
command -v sqlplus >/dev/null 2>&1 || { echo "sqlplus non trovato in $ORACLE_HOME/bin"; exit 1; }

OUT_ENV="valori_${MODE}.env"
OUT_REP="report_${MODE}.txt"
UP=$(echo "$MODE" | tr 'a-z' 'A-Z')      # SRC o TGT

# ---------------------------------------------------------------- dati di base
BASE=$(sqlplus -s / as sysdba <<'EOSQL'
set pagesize 0 feedback off heading off verify off trimspool on linesize 1000 echo off
select 'DB_SID='||instance_name from v$instance;
select 'DB_VER='||version from v$instance;
select 'DB_UNIQUE='||value from v$parameter where name='db_unique_name';
select 'DB_COMPAT='||value from v$parameter where name='compatible';
select 'DB_CPU='||value from v$parameter where name='cpu_count';
select 'DB_RAC='||value from v$parameter where name='cluster_database';
select 'DB_ROLE='||database_role from v$database;
select 'DB_SCN='||current_scn from v$database;
select 'DB_CHARSET='||value from nls_database_parameters where parameter='NLS_CHARACTERSET';
select 'DB_NCHARSET='||value from nls_database_parameters where parameter='NLS_NCHAR_CHARACTERSET';
select 'DB_DFSAMPLE='||name from (select name from v$datafile order by file#) where rownum=1;
select 'DB_CDB='||cdb from v$database;
select 'DB_CON='||sys_context('userenv','con_name') from dual;
select 'DB_OMF='||value from v$parameter where name='db_create_file_dest';
select 'DB_WALLET='||nvl(max(status),'NONE') from v$encryption_wallet;
select 'DB_DPDIR='||directory_name||'|'||directory_path
  from (select directory_name, directory_path from dba_directories
         where directory_name = 'DP_DIR'
         order by 1)
 where rownum=1;
exit
EOSQL
)

if echo "$BASE" | grep -qE 'ORA-|SP2-|ERROR'; then
  echo "Connessione non riuscita. Output di sqlplus:"; echo "$BASE"
  echo "Controlla ORACLE_SID ($ORACLE_SID), ORACLE_HOME e di essere l'utente oracle (gruppo dba)."
  exit 1
fi

val() { echo "$BASE" | grep "^$1=" | head -1 | cut -d= -f2-; }

DB_SID=$(val DB_SID);       DB_VER=$(val DB_VER);     DB_UNIQUE=$(val DB_UNIQUE)
DB_COMPAT=$(val DB_COMPAT); DB_CPU=$(val DB_CPU);     DB_RAC=$(val DB_RAC)
DB_ROLE=$(val DB_ROLE);     DB_SCN=$(val DB_SCN)
DB_CHARSET=$(val DB_CHARSET); DB_NCHARSET=$(val DB_NCHARSET)
DB_DFSAMPLE=$(val DB_DFSAMPLE)
DB_CDB=$(val DB_CDB);       DB_CON=$(val DB_CON);     DB_OMF=$(val DB_OMF)
DB_WALLET=$(val DB_WALLET)
DPDIR_RAW=$(val DB_DPDIR)

# ---------------------------------------------------------------- rilevamento ambiente
# dove stanno i datafile: ASM (nome che inizia con +) oppure filesystem
DB_STORAGE="FS"
case "$DB_DFSAMPLE" in +*) DB_STORAGE="ASM" ;; esac

# multitenant: da sysdba si entra nel CDB$ROOT, dove gli schemi applicativi non ci sono
if [ "$DB_CDB" = "YES" ] && [ "$DB_CON" = "CDB\$ROOT" ]; then
  echo "Questo e' un database multitenant (CDB) e sei nel CDB\$ROOT: gli schemi applicativi stanno in un PDB."
  echo "Entra nel PDB e rilancia:"
  echo "   export ORACLE_PDB_SID=<nome_pdb>     (elenco: sqlplus / as sysdba -> show pdbs)"
  echo "   ./raccogli_valori.sh $MODE ${SCHEMI_ARG}"
  echo "In SRC_TNS/TGT_TNS usa poi il service del PDB, non quello del CDB."
  exit 1
fi

# versione completa (colonna disponibile da 18c)
MAJOR=${DB_VER%%.*}
DB_VERFULL="$DB_VER"
if [ "${MAJOR:-0}" -ge 18 ] 2>/dev/null; then
  VF=$(sqlplus -s / as sysdba <<'EOSQL'
set pagesize 0 feedback off heading off verify off echo off
select version_full from v$instance;
exit
EOSQL
)
  VF=$(echo "$VF" | tr -d ' \r\n')
  [ -n "$VF" ] && ! echo "$VF" | grep -q 'ORA-' && DB_VERFULL="$VF"
fi

DP_DIR="DP_DIR"; DP_PATH=""
if [ -n "$DPDIR_RAW" ]; then DP_DIR="${DPDIR_RAW%%|*}"; DP_PATH="${DPDIR_RAW#*|}"; fi
# nessun directory object utilizzabile: si propone una cartella nella home dell'utente oracle (di sicuro scrivibile)
[ -z "$DP_PATH" ] && DP_PATH="${HOME:-/tmp}/dpkit_dump"

# servizi attivi e porta del listener: servono solo a proporre SRC_TNS/TGT_TNS (se la query fallisce restano vuoti)
SERVICES=$(sqlplus -s / as sysdba 2>/dev/null <<'EOSQL'
set pagesize 0 feedback off heading off verify off trimspool on linesize 4000 echo off
select listagg(name,',') within group (order by name) from v$active_services where name not like 'SYS$%' and name not like '%XDB';
exit
EOSQL
)
SERVICES=$(echo "$SERVICES" | tr -d ' \r\n')
echo "$SERVICES" | grep -qE 'ORA-|SP2-|ERROR' && SERVICES=""
LPORT=$(sqlplus -s / as sysdba 2>/dev/null <<'EOSQL'
set pagesize 0 feedback off heading off verify off trimspool on linesize 4000 echo off
select value from v$parameter where name='local_listener';
exit
EOSQL
)
LPORT=$(echo "$LPORT" | grep -oiE 'PORT *= *[0-9]+' | head -1 | grep -oE '[0-9]+')
LPORT=${LPORT:-1521}

HOSTN=$(hostname -f 2>/dev/null || hostname)

# ---------------------------------------------------------------- schemi (solo sorgente)
SCHEMI=""
if [ "$MODE" = "src" ]; then
  if [ -n "$SCHEMI_ARG" ]; then
    # maiuscolo, senza spazi, senza virgole doppie o finali
    SCHEMI=$(echo "$SCHEMI_ARG" | tr 'a-z' 'A-Z' | tr -d ' ' | tr ',' '\n' | sed '/^$/d' | paste -sd, -)
  else
    SCHEMI=$(sqlplus -s / as sysdba <<'EOSQL'
set pagesize 0 feedback off heading off verify off trimspool on linesize 4000 echo off
select listagg(owner,',') within group (order by owner)
  from (select distinct s.owner
          from dba_segments s join dba_users u on u.username = s.owner
         where u.oracle_maintained = 'N');
exit
EOSQL
)
    SCHEMI=$(echo "$SCHEMI" | tr -d ' \r\n')
  fi
fi

N_SCHEMI=0
[ -n "$SCHEMI" ] && N_SCHEMI=$(echo "$SCHEMI" | tr ',' '\n' | grep -c .)
if [ "$N_SCHEMI" -eq 1 ]; then
  DUMP=$(echo "$SCHEMI" | tr 'A-Z' 'a-z')_$(date +%Y%m%d)
else
  DUMP="schemi_$(date +%Y%m%d)"
fi

# ---------------------------------------------------------------- tablespace da ricreare (solo sorgente)
# elenco NOME:MB dei tablespace usati dagli schemi: segmenti, default, quote e TEMPORANEI (NOME:MB:T)
IN=""
TS_LIST=""
if [ "$MODE" = "src" ] && [ -n "$SCHEMI" ]; then
  IN="'$(echo "$SCHEMI" | sed "s/,/','/g")'"
  TS_LIST=$({ echo "define SCH=\"$IN\""; cat <<'EOSQL'
set pagesize 0 feedback off heading off verify off trimspool on linesize 4000 echo off
select listagg(tablespace_name||':'||mb||decode(t, 'Y', ':T', ''), ',') within group (order by tablespace_name)
  from (select tablespace_name, sum(mb) mb, max(t) t
          from (select tablespace_name, ceil(sum(bytes)/1048576) mb, 'N' t
                  from dba_segments where owner in (&SCH) group by tablespace_name
                union all
                select default_tablespace, 0, 'N' from dba_users where username in (&SCH)
                union all
                select temporary_tablespace, 0, 'Y' from dba_users where username in (&SCH) and temporary_tablespace is not null
                union all
                select tablespace_name, 0, 'N' from dba_ts_quotas where username in (&SCH))
         group by tablespace_name);
exit
EOSQL
  } | sqlplus -s / as sysdba | tr -d ' \r\n')
fi

# cose che complicano la migrazione (solo sorgente): colonne/tablespace cifrati, colonne LONG
N_ENC=0; N_ENCTS=0; N_LONG=0
if [ "$MODE" = "src" ] && [ -n "$SCHEMI" ]; then
  CHK=$({ echo "define SCH=\"$IN\""; cat <<'EOSQL'
set pagesize 0 feedback off heading off verify off trimspool on linesize 200 echo off
select 'N_ENC='||count(*) from dba_encrypted_columns where owner in (&SCH);
select 'N_ENCTS='||count(*) from dba_tablespaces where encrypted='YES';
select 'N_LONG='||count(*) from dba_tab_columns where owner in (&SCH) and data_type in ('LONG','LONG RAW');
exit
EOSQL
  } | sqlplus -s / as sysdba)
  N_ENC=$(echo "$CHK" | grep '^N_ENC=' | cut -d= -f2 | tr -d ' \r'); N_ENC=${N_ENC:-0}
  N_ENCTS=$(echo "$CHK" | grep '^N_ENCTS=' | cut -d= -f2 | tr -d ' \r'); N_ENCTS=${N_ENCTS:-0}
  N_LONG=$(echo "$CHK" | grep '^N_LONG=' | cut -d= -f2 | tr -d ' \r'); N_LONG=${N_LONG:-0}
fi

DF_DIR=""
if [ -n "$DB_DFSAMPLE" ] && [ "${DB_DFSAMPLE#+}" = "$DB_DFSAMPLE" ]; then DF_DIR=$(dirname "$DB_DFSAMPLE"); fi

# ---------------------------------------------------------------- file .env
{
  if [ "$MODE" = "src" ]; then
    echo "SRC_HOST=$HOSTN"
    echo "SRC_SERVICES=$SERVICES"
    echo "SRC_PORT=$LPORT"
    echo "SRC_SID=$DB_SID"
    echo "SRC_UNIQUE=$DB_UNIQUE"
    echo "SRC_VERSION=$DB_VERFULL"
    echo "SRC_COMPAT=$DB_COMPAT"
    echo "SRC_CHARSET=$DB_CHARSET"
    echo "SRC_CPU=$DB_CPU"
    echo "SRC_RAC=$DB_RAC"
    echo "SRC_CDB=$DB_CDB"
    echo "SRC_CON=$DB_CON"
    echo "SRC_STORAGE=$DB_STORAGE"
    echo "SRC_WALLET=$DB_WALLET"
    echo "SRC_ENC=$N_ENC"
    echo "SRC_ENCTS=$N_ENCTS"
    echo "SRC_LONG=$N_LONG"
    echo "SCN=$DB_SCN"
    echo "APP_SCHEMA=$SCHEMI"
    echo "NEW_SCHEMA=$SCHEMI"
    echo "DP_DIR=$DP_DIR"
    echo "DP_PATH=$DP_PATH"
    echo "DUMP_FILE=$DUMP"
    echo "FILESIZE=5G"
    echo "TS_LIST=$TS_LIST"
  else
    echo "TGT_DF_DIR=$DF_DIR"
    echo "TGT_CDB=$DB_CDB"
    echo "TGT_CON=$DB_CON"
    echo "TGT_STORAGE=$DB_STORAGE"
    echo "TGT_OMF=$DB_OMF"
    echo "TGT_WALLET=$DB_WALLET"
    echo "TGT_HOST=$HOSTN"
    echo "TGT_SERVICES=$SERVICES"
    echo "TGT_PORT=$LPORT"
    echo "TGT_SID=$DB_SID"
    echo "TGT_UNIQUE=$DB_UNIQUE"
    echo "TGT_VERSION_FULL=$DB_VERFULL"
    echo "TGT_COMPAT=$DB_COMPAT"
    echo "TGT_CHARSET=$DB_CHARSET"
    echo "TGT_CPU=$DB_CPU"
    echo "TGT_DP_PATH=$DP_PATH"
  fi
} > "$OUT_ENV"

# ---------------------------------------------------------------- report leggibile
{
  echo "=== REPORT $UP: $HOSTN / $DB_SID  ($(date '+%Y-%m-%d %H:%M'))"
  echo "versione $DB_VERFULL | compatible $DB_COMPAT | ruolo $DB_ROLE | RAC (cluster_database): $DB_RAC"
  echo "charset $DB_CHARSET / $DB_NCHARSET | CPU $DB_CPU | SCN $DB_SCN (da riprendere subito prima dell'export)"
  echo "directory: $DP_DIR -> ${DP_PATH:-<non esiste: va creata, vedi sezione 3 del brogliaccio>}"
  echo "servizi attivi: ${SERVICES:-<non letti>} | porta del listener: $LPORT"
  echo "multitenant (CDB): $DB_CDB, container: $DB_CON | datafile su: $DB_STORAGE | db_create_file_dest (OMF): ${DB_OMF:-<vuoto>} | wallet TDE: $DB_WALLET"
  if [ "$MODE" = "src" ]; then
    echo "colonne cifrate negli schemi: $N_ENC | tablespace cifrati nel database: $N_ENCTS | colonne LONG/LONG RAW: $N_LONG"
    [ "$N_LONG" -gt 0 ] && echo ">>> ci sono colonne LONG: con METODO=network l'import fallisce (ORA-31679) su quelle tabelle, usare METODO=dump"
    { [ "$N_ENC" -gt 0 ] || [ "$N_ENCTS" -gt 0 ]; } && echo ">>> dati cifrati (TDE): servono wallet aperto e ENCRYPTION=yes nel config"
  fi
  echo
  echo "=== INDIRIZZI IP (per TGT_HOST/SRC_HOST: serve quello raggiungibile dall'altro server)"
  ip -br a 2>/dev/null || hostname -I
  echo
  echo "=== ALIAS tnsnames.ora (per SRC_TNS/TGT_TNS)"
  TNS="${TNS_ADMIN:-$ORACLE_HOME/network/admin}/tnsnames.ora"
  if [ -r "$TNS" ]; then grep -E '^[A-Za-z0-9_.]+[[:space:]]*=' "$TNS"; else echo "(tnsnames.ora non trovato in $TNS)"; fi
  echo
  echo "=== SPAZIO SU DISCO"
  if [ -n "$DB_DFSAMPLE" ] && [ "${DB_DFSAMPLE#+}" = "$DB_DFSAMPLE" ]; then
    df -h "$(dirname "$DB_DFSAMPLE")"
  else
    echo "(datafile in ASM: spazio con asmcmd lsdg)"
  fi
  [ -n "$DP_PATH" ] && df -h "$DP_PATH"
  echo
} > "$OUT_REP"

if [ "$MODE" = "src" ]; then
  IN="'$(echo "$SCHEMI" | sed "s/,/','/g")'"
  { echo "define SCH=\"$IN\""
    cat <<'EOSQL'
set pagesize 200 linesize 200 feedback off verify off trimspool on echo off
col owner for a22
col tablespace_name for a22
col default_tablespace for a22
col temporary_tablespace for a22
col parameter for a28
col value for a40
prompt === SCHEMI SELEZIONATI: dimensione e tablespace
select s.owner, s.tablespace_name, round(sum(s.bytes)/1024/1024) mb
  from dba_segments s where s.owner in (&SCH)
 group by s.owner, s.tablespace_name order by 1,2;
prompt
prompt === TOTALE (GB)
select round(sum(bytes)/1024/1024/1024,2) gb from dba_segments where owner in (&SCH);
prompt
prompt === UTENTI: default e temp tablespace
select username, default_tablespace, temporary_tablespace, profile, account_status
  from dba_users where username in (&SCH) order by 1;
prompt
prompt === TABLESPACE USATI (da creare sul target)
select distinct tablespace_name from dba_segments where owner in (&SCH) order by 1;
prompt
prompt === DB LINK DEGLI SCHEMI E PUBLIC
select owner, db_link, host from dba_db_links where owner in (&SCH) or owner = 'PUBLIC' order by 1,2;
prompt
prompt === OGGETTI INVALIDI
select owner, count(*) invalidi from dba_objects where status='INVALID' and owner in (&SCH) group by owner order by 1;
prompt
prompt === NLS DEL DATABASE
select parameter, value from nls_database_parameters
 where parameter in ('NLS_LANGUAGE','NLS_TERRITORY','NLS_DATE_LANGUAGE','NLS_DATE_FORMAT');
exit
EOSQL
  } | sqlplus -s / as sysdba >> "$OUT_REP"
else
  sqlplus -s / as sysdba >> "$OUT_REP" <<'EOSQL'
set pagesize 200 linesize 200 feedback off verify off trimspool on echo off
col tablespace_name for a22
col username for a25
col default_tablespace for a22
col parameter for a28
col value for a40
prompt === TABLESPACE PRESENTI SUL TARGET: dimensione, massimo (autoextend) e libero
select d.tablespace_name, round(sum(d.bytes)/1024/1024) mb_attuali,
       round(sum(greatest(d.bytes, d.maxbytes))/1024/1024) mb_max, max(d.autoextensible) auto
  from dba_data_files d group by d.tablespace_name order by 1;
prompt
prompt === UTENTI APPLICATIVI GIA' PRESENTI SUL TARGET (conflitti con l'import)
select username, created, default_tablespace from dba_users where oracle_maintained='N' order by created;
prompt
prompt === NLS DEL DATABASE
select parameter, value from nls_database_parameters
 where parameter in ('NLS_LANGUAGE','NLS_TERRITORY','NLS_DATE_LANGUAGE','NLS_DATE_FORMAT');
exit
EOSQL
fi

echo "Fatto."
echo "  valori:  $OUT_ENV"
echo "  report:  $OUT_REP   (leggilo: contiene schemi, tablespace, spazio, IP)"
[ "$MODE" = "src" ] && echo "  Attenzione: lo SCN cambia: rilancia 'select current_scn from v\$database;' subito prima dell'export."
exit 0
