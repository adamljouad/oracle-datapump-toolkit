#!/bin/bash
# genera_kit.sh: da config.env genera gli script Data Pump già pronti, in ordine di esecuzione.
#
# Uso:  ./genera_kit.sh config.env [cartella_output]
#
# Non esegue nulla e non si collega a nessun database: scrive solo file di testo.
# Le password non sono mai nei file: expdp/impdp le chiedono al prompt.

set -u
shopt -u patsub_replacement 2>/dev/null

CFG="${1:-config.env}"
OUT="${2:-}"
[ -r "$CFG" ] || { echo "Uso: $0 config.env [cartella_output]"; exit 1; }
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# ---------------------------------------------------------------- lettura config (senza eseguirla)
declare -A C
while IFS= read -r line || [ -n "$line" ]; do
  line="${line%$'\r'}"
  case "$line" in ''|\#*) continue ;; esac
  k="${line%%=*}"; v="${line#*=}"
  [[ "$k" =~ ^[A-Z0-9_]+$ ]] || continue
  v="${v%\"}"; v="${v#\"}"
  C["$k"]="$v"
done < "$CFG"
g() { echo "${C[$1]:-${2:-}}"; }

METODO=$(g METODO dump)
DB_USER=$(g DB_USER system)
SSH_USER=$(g SSH_USER oracle)
SRC_TNS=$(g SRC_TNS); TGT_TNS=$(g TGT_TNS); TGT_HOST=$(g TGT_HOST)
DP_DIR=$(g DP_DIR DP_DIR); DP_PATH=$(g DP_PATH)
TGT_DP_DIR=$(g TGT_DP_DIR "$DP_DIR"); TGT_DP_PATH=$(g TGT_DP_PATH "$DP_PATH")
DUMP=$(g DUMP_FILE); PAR=$(g PARALLEL 2); FSIZE=$(g FILESIZE 5G); SCN=$(g SCN)
SRC_RAC=$(g SRC_RAC); DBLINK=$(g DBLINK)
FLASHBACK=$(g FLASHBACK scn); COMP=$(g COMPRESSION none); EXSTATS=$(g EXCLUDE_STATS yes)
CONTENT=$(g CONTENT all); INCEXTRA=$(g INCLUDE_EXTRA yes); TEA=$(g TABLE_EXISTS_ACTION skip)
DISARCH=$(g DISABLE_ARCHIVE_LOGGING no); TVER=$(g TGT_VERSION)
RSCH=$(g REMAP_SCHEMA); RTS=$(g REMAP_TABLESPACE)
EXTRA_EXP=$(g EXTRA_EXPDP); EXTRA_IMP=$(g EXTRA_IMPDP)
TS_LIST=$(g TS_LIST); DF_DIR=$(g TGT_DF_DIR); ENCR=$(g ENCRYPTION no)

# expdp/impdp vogliono la forma //host:porta/servizio: senza // la parte dopo la / viene persa (ORA-12504)
norm_tns() {
  case "$1" in
    //*|*"("*|"") echo "$1" ;;
    *:*/*|*/*)   echo "//$1" ;;
    *)           echo "$1" ;;
  esac
}
SRC_TNS=$(norm_tns "$SRC_TNS"); TGT_TNS=$(norm_tns "$TGT_TNS")

APP=$(g APP_SCHEMA | tr 'a-z' 'A-Z' | tr -d ' ' | tr ',' '\n' | sed '/^$/d' | paste -sd, -)

# ---------------------------------------------------------------- controlli
MISS=()
chk() { [ -n "$2" ] || MISS+=("$1"); }
chk APP_SCHEMA "$APP"; chk SRC_TNS "$SRC_TNS"; chk TGT_TNS "$TGT_TNS"; chk DUMP_FILE "$DUMP"; chk DP_PATH "$DP_PATH"
case "$METODO" in
  dump)    chk TGT_HOST "$TGT_HOST" ;;
  network) chk DBLINK "$DBLINK" ;;
  *) echo "METODO deve essere dump oppure network (trovato: $METODO)"; exit 1 ;;
esac
if [ ${#MISS[@]} -gt 0 ]; then
  echo "Mancano questi valori in $CFG: ${MISS[*]}"; exit 1
fi
case "$TGT_HOST" in 10.0.2.15) echo "ATTENZIONE: TGT_HOST=10.0.2.15 e' l'IP NAT di VirtualBox: dal sorgente non e' raggiungibile." ;; esac
[ "$COMP" = "all" ] && echo "ATTENZIONE: COMPRESSION=all richiede la licenza Advanced Compression."
[ "$DISARCH" = "yes" ] && echo "ATTENZIONE: DISABLE_ARCHIVE_LOGGING=yes: non usarlo se il target ha uno standby."

[ -n "$OUT" ] || OUT="kit_${DUMP}"
mkdir -p "$OUT" || exit 1

# ---------------------------------------------------------------- valori derivati
SCHEMA_IN="'$(echo "$APP" | sed "s/,/','/g")'"

declare -A RM RT
for p in ${RSCH//,/ }; do RM["${p%%:*}"]="${p##*:}"; done
for p in ${RTS//,/ }; do RT["${p%%:*}"]="${p##*:}"; done

TGT_SCHEMAS=""
for s in ${APP//,/ }; do TGT_SCHEMAS+="${RM[$s]:-$s},"; done
TGT_SCHEMAS="${TGT_SCHEMAS%,}"
TGT_IN="'$(echo "$TGT_SCHEMAS" | sed "s/,/','/g")'"

joinopts() { local f=1 o; for o in "$@"; do if [ $f = 1 ]; then printf '%s' "$o"; f=0; else printf ' \\\n  %s' "$o"; fi; done; }

# opzioni expdp
EXPO=("schemas=$APP" "directory=$DP_DIR" "dumpfile=${DUMP}_%U.dmp" "logfile=exp_${DUMP}.log" "parallel=$PAR" "filesize=$FSIZE")
[ "$SRC_RAC" = "TRUE" ] && EXPO+=("cluster=n")
case "$COMP" in metadata_only|all) EXPO+=("compression=$COMP") ;; esac
[ "$FLASHBACK" = "scn" ] && EXPO+=('flashback_scn=$SCN')
[ "$EXSTATS" = "yes" ] && EXPO+=("exclude=statistics")
[ "$CONTENT" != "all" ] && EXPO+=("content=$CONTENT")
[ -n "$TVER" ] && EXPO+=("version=$TVER")
[ "$ENCR" = "yes" ] && EXPO+=("encryption=all" "encryption_pwd_prompt=yes")
EXPO+=("logtime=all" "metrics=yes")
[ -n "$EXTRA_EXP" ] && EXPO+=("$EXTRA_EXP")

# opzioni expdp per ruoli/profili/db link
EXTO=("full=y" "content=metadata_only" "include=ROLE,PROFILE,DB_LINK" "directory=$DP_DIR" "dumpfile=extra_${DUMP}.dmp" "logfile=exp_extra_${DUMP}.log")
[ "$SRC_RAC" = "TRUE" ] && EXTO+=("cluster=n")
[ "$ENCR" = "yes" ] && EXTO+=("encryption=all" "encryption_pwd_prompt=yes")

# opzioni impdp
IMPO=("schemas=$APP")
if [ "$METODO" = "network" ]; then
  IMPO+=("network_link=$DBLINK" "directory=$TGT_DP_DIR" "logfile=imp_${DUMP}.log")
  [ "$FLASHBACK" = "scn" ] && IMPO+=('flashback_scn=$SCN')
else
  IMPO+=("directory=$TGT_DP_DIR" "dumpfile=${DUMP}_%U.dmp" "logfile=imp_${DUMP}.log")
fi
[ "$ENCR" = "yes" ] && [ "$METODO" = "dump" ] && IMPO+=("encryption_pwd_prompt=yes")
IMPO+=("parallel=$PAR")
for p in ${RSCH//,/ }; do IMPO+=("remap_schema=$p"); done
for p in ${RTS//,/ }; do IMPO+=("remap_tablespace=$p"); done
[ "$TEA" != "skip" ] && IMPO+=("table_exists_action=$TEA")
[ "$EXSTATS" = "yes" ] && IMPO+=("exclude=statistics")
[ "$DISARCH" = "yes" ] && IMPO+=("transform=disable_archive_logging:y")
[ "$CONTENT" != "all" ] && IMPO+=("content=$CONTENT")
IMPO+=("logtime=all" "metrics=yes")
[ -n "$EXTRA_IMP" ] && IMPO+=("$EXTRA_IMP")

# blocco SCN fresco per l'export
if [ "$FLASHBACK" = "scn" ]; then
  SCNBLOCK='if [ -n "${ORACLE_SID:-}" ]; then
  NEW=$(sqlplus -s / as sysdba <<'"'"'SQL'"'"' | tr -d '"'"' \r\n'"'"'
set pagesize 0 feedback off heading off
select current_scn from v$database;
SQL
)
  case "$NEW" in '"''"'|*[!0-9]*) ;; *) SCN="$NEW" ;; esac
fi
[ -n "$SCN" ] || { echo "SCN non disponibile: impostare ORACLE_SID e ORACLE_HOME e rilanciare"; exit 1; }
echo "SCN usato: $SCN"'
else
  SCNBLOCK='echo "Export senza flashback_scn (FLASHBACK=none): i dati possono essere incoerenti se l applicazione scrive."'
fi

# blocchi di creazione tablespace
TS_BLOCKS=""
for item in ${TS_LIST//,/ }; do
  name="${item%%:*}"; mb="${item##*:}"
  [[ "$mb" =~ ^[0-9]+$ ]] || mb=0
  tn="${RT[$name]:-$name}"
  need=$(( mb * 13 / 10 ))
  size=$need; [ "$size" -lt 100 ] && size=100
  max=$(( mb * 3 )); [ "$max" -lt 1024 ] && max=1024
  low=$(echo "$tn" | tr 'A-Z' 'a-z')
  if [ -n "$DF_DIR" ] && [ "${DF_DIR#+}" != "$DF_DIR" ]; then
    clause="datafile ''${DF_DIR}'' size ${size}M autoextend on next 50M maxsize ${max}M"
  elif [ -n "$DF_DIR" ]; then
    clause="datafile ''${DF_DIR}/${low}_01.dbf'' size ${size}M autoextend on next 50M maxsize ${max}M"
  else
    clause="datafile size ${size}M autoextend on next 50M maxsize ${max}M"
  fi
  TS_BLOCKS+="declare n number; cap number;
begin
  select count(*) into n from dba_tablespaces where tablespace_name = '${tn}';
  if n = 0 then
    execute immediate 'create tablespace ${tn} ${clause}';
    dbms_output.put_line('creato:      ${tn}');
  else
    select nvl(sum(greatest(bytes, maxbytes))/1048576, 0) into cap from dba_data_files where tablespace_name = '${tn}';
    dbms_output.put_line('esiste gia:  ${tn} (capacita max ' || round(cap) || ' MB, necessari circa ${need} MB)');
    if cap < ${need} then dbms_output.put_line('   >>> ATTENZIONE: spazio insufficiente in ${tn}'); end if;
  end if;
end;
/
"
done
[ -n "$TS_BLOCKS" ] || TS_BLOCKS="prompt TS_LIST vuoto nel config: nessun tablespace da creare"

DROPS=""
for s in ${TGT_SCHEMAS//,/ }; do DROPS+="-- drop user ${s} cascade;
"; done

# ---------------------------------------------------------------- sostituzione nei modelli
declare -A T=(
  [__DB_USER__]="$DB_USER" [__SSH_USER__]="$SSH_USER"
  [__SRC_TNS__]="$SRC_TNS" [__TGT_TNS__]="$TGT_TNS" [__TGT_HOST__]="$TGT_HOST"
  [__DP_DIR__]="$DP_DIR" [__DP_PATH__]="$DP_PATH" [__TGT_DP_DIR__]="$TGT_DP_DIR" [__TGT_DP_PATH__]="$TGT_DP_PATH"
  [__DUMP__]="$DUMP" [__SCN__]="$SCN" [__PAR__]="$PAR" [__DBLINK__]="$DBLINK"
  [__SCHEMA_IN__]="$SCHEMA_IN" [__TGT_IN__]="$TGT_IN"
  [__EXPOPTS__]="$(joinopts "${EXPO[@]}")" [__EXTOPTS__]="$(joinopts "${EXTO[@]}")" [__IMPOPTS__]="$(joinopts "${IMPO[@]}")"
  [__SCNBLOCK__]="$SCNBLOCK" [__TS_BLOCKS__]="$TS_BLOCKS" [__DROPS__]="$DROPS"
)

emit() {   # emit nome_file [x]   (modello su stdin)
  local f="$OUT/$1" t k
  t=$(cat)
  for k in "${!T[@]}"; do t="${t//$k/${T[$k]}}"; done
  printf '%s\n' "$t" > "$f"
  [ "${2:-}" = x ] && chmod +x "$f"
  return 0
}

# ================================================================= SORGENTE
emit 10_src_directory.sh x <<'EOF'
#!/bin/bash
# SORGENTE, come oracle. Crea la cartella del dump e il directory object.
# Prima: export ORACLE_SID=<sid dell'istanza di questo nodo>  e  ORACLE_HOME
set -u
mkdir -p "__DP_PATH__" || exit 1
sqlplus -s / as sysdba <<'SQL'
set feedback off linesize 200
col directory_path for a60
create or replace directory __DP_DIR__ as '__DP_PATH__';
grant read, write on directory __DP_DIR__ to __DB_USER__;
select directory_name, directory_path from dba_directories where directory_name = '__DP_DIR__';
SQL
df -h "__DP_PATH__"
EOF

if [ "$METODO" = "dump" ]; then

emit 20_export.sh x <<'EOF'
#!/bin/bash
# SORGENTE, come oracle. Export Data Pump. Chiede la password di __DB_USER__.
# Prima: ORACLE_SID e ORACLE_HOME impostati (serve per riprendere lo SCN al momento dell'export).
# Per un RAC: lanciarlo sul nodo dove sta la directory (cluster=n tiene tutto su quel nodo).
set -u
[ -d "__DP_PATH__" ] || { echo "Manca __DP_PATH__: lanciare prima 10_src_directory.sh"; exit 1; }
ls __DP_PATH__/__DUMP___*.dmp >/dev/null 2>&1 && { echo "Ci sono gia' dump con questo nome in __DP_PATH__: cambiare DUMP_FILE o spostarli"; exit 1; }
SCN="__SCN__"
__SCNBLOCK__
expdp __DB_USER__@__SRC_TNS__ \
  __EXPOPTS__
rc=$?
echo "expdp terminato con codice $rc"
echo "Controllare: tail -20 __DP_PATH__/exp___DUMP__.log   (deve finire con 'successfully completed')"
exit $rc
EOF

if [ "$INCEXTRA" = "yes" ]; then
emit 25_export_extra.sh x <<'EOF'
#!/bin/bash
# SORGENTE, come oracle. Export di ruoli, profili e db link (non inclusi nell'export per schema).
set -u
expdp __DB_USER__@__SRC_TNS__ \
  __EXTOPTS__
rc=$?
echo "expdp terminato con codice $rc (log: __DP_PATH__/exp_extra___DUMP__.log)"
exit $rc
EOF
fi

emit 40_copia.sh x <<'EOF'
#!/bin/bash
# SORGENTE, come oracle. Copia i dump sul target e confronta md5. Serve ssh/scp verso __TGT_HOST__.
set -u
cd "__DP_PATH__" || exit 1
FILES=$(ls __DUMP___*.dmp extra___DUMP__.dmp 2>/dev/null)
[ -n "$FILES" ] || { echo "Nessun dump trovato in __DP_PATH__"; exit 1; }
ssh __SSH_USER__@__TGT_HOST__ "mkdir -p '__TGT_DP_PATH__'" || { echo "ssh verso __TGT_HOST__ non riuscito"; exit 1; }
scp $FILES __SSH_USER__@__TGT_HOST__:__TGT_DP_PATH__/ || exit 1
md5sum $FILES > /tmp/md5_dump.txt
echo "Controllo md5 sul target:"
ssh __SSH_USER__@__TGT_HOST__ "cd '__TGT_DP_PATH__' && md5sum -c" < /tmp/md5_dump.txt
EOF

fi

emit 60_verifica_src.sql <<'EOF'
-- SORGENTE: sqlplus / as sysdba @60_verifica_src.sql   (scrive conta_src.txt nella cartella corrente)
set pagesize 200 linesize 200 feedback off verify off trimspool on serveroutput on size unlimited echo off
col owner for a22
col object_type for a22
col object_name for a40
prompt === OGGETTI PER SCHEMA E TIPO
select owner, object_type, count(*) n from dba_objects where owner in (__SCHEMA_IN__) group by owner, object_type order by 1,2;
prompt === OGGETTI INVALIDI
select owner, object_type, object_name from dba_objects where status='INVALID' and owner in (__SCHEMA_IN__) order by 1,2,3;
prompt === RIGHE PER TABELLA: scritte in conta_src.txt
spool conta_src.txt
declare c number;
begin
  for t in (select owner, table_name from dba_tables where owner in (__SCHEMA_IN__) and iot_name is null order by 1,2) loop
    begin
      execute immediate 'select count(*) from "'||t.owner||'"."'||t.table_name||'"' into c;
      dbms_output.put_line(t.owner||'.'||t.table_name||';'||c);
    exception when others then
      dbms_output.put_line(t.owner||'.'||t.table_name||';ERRORE '||sqlcode);
    end;
  end loop;
end;
/
spool off
exit
EOF

# ================================================================= TARGET
emit 30_tgt_directory.sh x <<'EOF'
#!/bin/bash
# TARGET, come oracle. Crea la cartella e il directory object (per il dump o per il log dell'import).
# Prima: export ORACLE_SID=<sid del target>  e  ORACLE_HOME
set -u
mkdir -p "__TGT_DP_PATH__" || exit 1
sqlplus -s / as sysdba <<'SQL'
set feedback off linesize 200
col directory_path for a60
create or replace directory __TGT_DP_DIR__ as '__TGT_DP_PATH__';
grant read, write on directory __TGT_DP_DIR__ to __DB_USER__;
select directory_name, directory_path from dba_directories where directory_name = '__TGT_DP_DIR__';
SQL
df -h "__TGT_DP_PATH__"
EOF

emit 35_tgt_tablespace.sql <<'EOF'
-- TARGET: sqlplus / as sysdba @35_tgt_tablespace.sql
-- Crea i tablespace mancanti (se esistono, controlla solo che abbiano spazio). Si puo' rilanciare.
set serveroutput on size unlimited feedback off
__TS_BLOCKS__
exit
EOF

emit 38_tgt_pulizia.sql <<'EOF'
-- TARGET: sqlplus / as sysdba @38_tgt_pulizia.sql
-- Mostra gli utenti che esistono gia' e andrebbero in conflitto con l'import.
-- I DROP sono commentati: toglierli solo se sei SICURO di essere sul target giusto (irreversibile).
set linesize 200 feedback off
col username for a25
select instance_name, host_name from v$instance;
select username, account_status, created from dba_users where username in (__TGT_IN__);
select owner, count(*) oggetti from dba_objects where owner in (__TGT_IN__) group by owner;
prompt Per eliminare gli utenti elencati sopra togliere il commento ai drop qui sotto e rilanciare:
__DROPS__
exit
EOF

if [ "$METODO" = "network" ]; then
emit 25_tgt_dblink.sql <<'EOF'
-- TARGET: sqlplus / as sysdba @25_tgt_dblink.sql
-- Crea il db link verso il sorgente (chiede la password, non resta nel file). Da eliminare a fine lavoro.
set verify off
accept pwd char prompt 'Password di __DB_USER__ sul sorgente: ' hide
create database link __DBLINK__ connect to __DB_USER__ identified by "&pwd" using '__SRC_TNS__';
select count(*) from dba_segments@__DBLINK__ where owner in (__SCHEMA_IN__);
exit
EOF
emit 50_import.sh x <<'EOF'
#!/bin/bash
# TARGET, come oracle. Import via network_link (nessun file di dump). Chiede la password di __DB_USER__.
# Prima: 30_tgt_directory.sh, 25_tgt_dblink.sql, 35_tgt_tablespace.sql.
set -u
SCN=""
if [ -n "${ORACLE_SID:-}" ]; then
  SCN=$(sqlplus -s / as sysdba <<'SQL' | tr -d ' \r\n'
set pagesize 0 feedback off heading off
select current_scn from v$database@__DBLINK__;
SQL
)
fi
case "$SCN" in ''|*[!0-9]*) echo "SCN dal sorgente non disponibile (db link?)"; exit 1 ;; esac
echo "SCN usato: $SCN"
impdp __DB_USER__@__TGT_TNS__ \
  __IMPOPTS__
rc=$?
echo "impdp terminato con codice $rc"
echo "Errori nel log:"; grep -E "ORA-|IMP-" __TGT_DP_PATH__/imp___DUMP__.log | sort | uniq -c
exit $rc
EOF
else
emit 50_import.sh x <<'EOF'
#!/bin/bash
# TARGET, come oracle. Import Data Pump. Chiede la password di __DB_USER__.
# Prima: 30_tgt_directory.sh, 35_tgt_tablespace.sql, 38_tgt_pulizia.sql e il dump copiato in __TGT_DP_PATH__.
# __TGT_TNS__ deve essere risolvibile anche su questo server (tnsnames.ora) oppure usare la forma ip:1521/servizio.
set -u
ls __TGT_DP_PATH__/__DUMP___*.dmp >/dev/null 2>&1 || { echo "Nessun dump in __TGT_DP_PATH__: copiarlo (40_copia.sh)"; exit 1; }
impdp __DB_USER__@__TGT_TNS__ \
  __IMPOPTS__
rc=$?
echo "impdp terminato con codice $rc"
echo "Errori nel log:"; grep -E "ORA-|IMP-" __TGT_DP_PATH__/imp___DUMP__.log | sort | uniq -c
exit $rc
EOF
if [ "$INCEXTRA" = "yes" ]; then
emit 55_import_extra.sh x <<'EOF'
#!/bin/bash
# TARGET, come oracle. Ruoli, profili e db link: prima si genera il DDL da rivedere, poi si importa se confermi.
# Da lanciare PRIMA di 50_import.sh (gli schemi possono dipendere dai ruoli).
set -u
impdp __DB_USER__@__TGT_TNS__ directory=__TGT_DP_DIR__ dumpfile=extra___DUMP__.dmp full=y \
  sqlfile=extra___DUMP__.sql logfile=imp_extra_sql___DUMP__.log || exit 1
echo "DDL generato: __TGT_DP_PATH__/extra___DUMP__.sql  (leggerlo: ruoli, profili, db link)"
read -r -p "Importare ruoli, profili e db link? [s/N] " r
[ "$r" = "s" ] || { echo "Saltato."; exit 0; }
impdp __DB_USER__@__TGT_TNS__ directory=__TGT_DP_DIR__ dumpfile=extra___DUMP__.dmp full=y \
  logfile=imp_extra___DUMP__.log
EOF
fi
fi

emit 61_verifica_tgt.sql <<'EOF'
-- TARGET: sqlplus / as sysdba @61_verifica_tgt.sql   (scrive conta_tgt.txt nella cartella corrente)
set pagesize 200 linesize 200 feedback off verify off trimspool on serveroutput on size unlimited echo off
col owner for a22
col object_type for a22
col object_name for a40
prompt === OGGETTI PER SCHEMA E TIPO
select owner, object_type, count(*) n from dba_objects where owner in (__TGT_IN__) group by owner, object_type order by 1,2;
prompt === OGGETTI INVALIDI
select owner, object_type, object_name from dba_objects where status='INVALID' and owner in (__TGT_IN__) order by 1,2,3;
prompt === RIGHE PER TABELLA: scritte in conta_tgt.txt
spool conta_tgt.txt
declare c number;
begin
  for t in (select owner, table_name from dba_tables where owner in (__TGT_IN__) and iot_name is null order by 1,2) loop
    begin
      execute immediate 'select count(*) from "'||t.owner||'"."'||t.table_name||'"' into c;
      dbms_output.put_line(t.owner||'.'||t.table_name||';'||c);
    exception when others then
      dbms_output.put_line(t.owner||'.'||t.table_name||';ERRORE '||sqlcode);
    end;
  end loop;
end;
/
spool off
exit
EOF

emit 62_confronta.sh x <<'EOF'
#!/bin/bash
# Confronta i conteggi righe: portare conta_src.txt accanto a conta_tgt.txt e lanciare.
# Se hai usato REMAP_SCHEMA i nomi degli schemi differiscono: il confronto va fatto a mano.
[ -r conta_src.txt ] && [ -r conta_tgt.txt ] || { echo "Servono conta_src.txt e conta_tgt.txt"; exit 1; }
if diff <(sort conta_src.txt) <(sort conta_tgt.txt); then echo "Conteggi identici."; else echo "Ci sono differenze (righe < sorgente, > target)."; fi
EOF

emit 70_post_import.sql <<'EOF'
-- TARGET: sqlplus / as sysdba @70_post_import.sql
set pagesize 200 linesize 200 feedback off verify off echo off
col username for a25
col default_tablespace for a22
col temporary_tablespace for a22
@?/rdbms/admin/utlrp.sql
set serveroutput on
begin
  for r in (select username from dba_users where username in (__TGT_IN__)) loop
    dbms_stats.gather_schema_stats(r.username, options => 'GATHER AUTO', degree => __PAR__);
    dbms_output.put_line('statistiche raccolte: ' || r.username);
  end loop;
end;
/
prompt === INVALIDI RIMASTI
select owner, count(*) invalidi from dba_objects where status='INVALID' and owner in (__TGT_IN__) group by owner;
prompt === UTENTI
select username, default_tablespace, temporary_tablespace, account_status from dba_users where username in (__TGT_IN__) order by 1;
exit
EOF

# ================================================================= CONTROLLI PROFONDI (struttura e dati)
read -r -d '' TPL63 <<'EOF'
-- __SFX__: sqlplus / as sysdba @63_struttura___SFX__.sql   (scrive struttura___SFX__.txt)
-- Estrae la struttura degli schemi in righe CATEGORIA;valori da confrontare con diff.
-- I nomi generati dal sistema (SYS_C..., SYS_LOB..., SYS_P...) cambiano da un database all'altro:
-- vengono esclusi e confrontati solo come conteggi.
set pagesize 0 linesize 4000 feedback off verify off trimspool on heading off echo off
spool struttura___SFX__.txt
select 'USR;'||username||';'||default_tablespace||';'||temporary_tablespace||';'||profile||';'||account_status
  from dba_users where username in (__LIST__);
select 'QUOTA;'||username||';'||tablespace_name||';'||max_bytes from dba_ts_quotas where username in (__LIST__);
select 'COL;'||owner||'.'||table_name||'.'||column_name||';'||data_type||';'||data_length||';'||nvl(to_char(data_precision),'-')||';'||nvl(to_char(data_scale),'-')||';'||nullable||';'||column_id
  from dba_tab_columns where owner in (__LIST__);
select 'TAB;'||owner||'.'||table_name||';'||partitioned||';'||temporary||';'||nvl(compression,'-')||';'||nvl(iot_type,'-')||';'||trim(nvl(degree,'-'))
  from dba_tables where owner in (__LIST__);
select 'CON;'||owner||'.'||table_name||'.'||constraint_name||';'||constraint_type||';'||status||';'||validated||';'||to_char(search_condition_vc)||';'||r_owner||'.'||r_constraint_name
  from dba_constraints where owner in (__LIST__) and generated = 'USER NAME';
select 'CONGEN;'||owner||'.'||table_name||';'||constraint_type||';'||count(*)
  from dba_constraints where owner in (__LIST__) and generated = 'GENERATED NAME' group by owner, table_name, constraint_type;
select 'IDX;'||i.owner||'.'||i.index_name||';'||i.table_name||';'||i.index_type||';'||i.uniqueness||';'||i.status||';'||i.partitioned||';'||
       (select listagg(c.column_name,',') within group (order by c.column_position)
          from dba_ind_columns c where c.index_owner = i.owner and c.index_name = i.index_name)
  from dba_indexes i where i.owner in (__LIST__) and i.generated = 'N';
select 'IDXGEN;'||owner||'.'||table_name||';'||count(*)
  from dba_indexes where owner in (__LIST__) and generated = 'Y' group by owner, table_name;
select 'SEQ;'||sequence_owner||'.'||sequence_name||';'||min_value||';'||max_value||';'||increment_by||';'||cycle_flag||';'||order_flag||';'||cache_size||';'||last_number
  from dba_sequences where sequence_owner in (__LIST__) and sequence_name not like 'ISEQ$$%';
select 'OBJ;'||owner||'.'||object_type||'.'||object_name||';'||status
  from dba_objects
 where owner in (__LIST__)
   and object_type not in ('LOB','LOB PARTITION','INDEX PARTITION','TABLE PARTITION','INDEX SUBPARTITION','TABLE SUBPARTITION','LOB SUBPARTITION')
   and object_name not like 'SYS\_%' escape '\' and object_name not like 'ISEQ$$%' and object_name not like 'BIN$%';
select 'PART;'||table_owner||'.'||table_name||';'||count(*)
  from dba_tab_partitions where table_owner in (__LIST__) group by table_owner, table_name;
select 'IPART;'||index_owner||'.'||index_name||';'||count(*)
  from dba_ind_partitions where index_owner in (__LIST__) and index_name not like 'SYS\_%' escape '\' group by index_owner, index_name;
select distinct 'SEG;'||owner||'.'||segment_name||';'||segment_type||';'||tablespace_name
  from dba_segments where owner in (__LIST__) and segment_type in ('TABLE','TABLE PARTITION','INDEX','INDEX PARTITION')
   and segment_name not like 'SYS\_%' escape '\';
select 'SRC;'||owner||'.'||type||'.'||name||';'||count(*)||';'||sum(ora_hash(line||'~'||text))
  from dba_source where owner in (__LIST__) group by owner, type, name;
select 'VW;'||owner||'.'||view_name||';'||length(text_vc)||';'||ora_hash(text_vc)
  from dba_views where owner in (__LIST__);
select 'MV;'||owner||'.'||mview_name||';'||refresh_mode||';'||refresh_method||';'||compile_state
  from dba_mviews where owner in (__LIST__);
select 'JOBS;'||owner||'.'||job_name||';'||enabled||';'||job_type||';'||nvl(repeat_interval,'-')
  from dba_scheduler_jobs where owner in (__LIST__);
select 'DBL;'||owner||'.'||db_link||';'||username||';'||host from dba_db_links where owner in (__LIST__);
select 'GRT;'||grantee||';'||owner||'.'||table_name||';'||privilege||';'||grantable
  from dba_tab_privs where owner in (__LIST__) or grantee in (__LIST__);
select 'SYSPRIV;'||grantee||';'||privilege||';'||admin_option from dba_sys_privs where grantee in (__LIST__);
select 'ROLE;'||grantee||';'||granted_role||';'||admin_option from dba_role_privs where grantee in (__LIST__);
spool off
exit
EOF

read -r -d '' TPL64 <<'EOF'
-- __SFX__: sqlplus / as sysdba @64_hash___SFX__.sql   (scrive hash___SFX__.txt)
-- Per ogni tabella: righe e somma degli hash di tutte le colonne (ora_hash, un seme diverso per colonna).
-- Se anche un solo valore cambia, la somma cambia. Legge tutte le tabelle: con dati grandi richiede alcuni minuti.
-- LOB: confrontati lunghezza e primi byte. Tipi non gestiti (XMLTYPE, oggetti...) sono elencati come "saltate".
set pagesize 0 linesize 4000 feedback off verify off trimspool on heading off echo off serveroutput on size unlimited
spool hash___SFX__.txt
declare
  v_sum  varchar2(32000);
  v_skip varchar2(4000);
  i      pls_integer;
  v_cnt  number;
  v_hash number;
  procedure add_expr(p_e varchar2) is
  begin
    i := i + 1;
    v_sum := v_sum || case when i > 1 then ' + ' end || 'ora_hash(' || p_e || ',4294967295,' || i || ')';
  end;
begin
  for t in (select owner, table_name from dba_tables
             where owner in (__LIST__) and iot_name is null and temporary = 'N' and nested = 'NO' and secondary = 'N'
             order by 1, 2) loop
    v_sum := null; v_skip := null; i := 0;
    for c in (select column_name, data_type from dba_tab_cols
               where owner = t.owner and table_name = t.table_name and hidden_column = 'NO' and virtual_column = 'NO'
               order by column_id) loop
      if c.data_type in ('NUMBER','FLOAT','BINARY_FLOAT','BINARY_DOUBLE') then
        add_expr('nvl(to_char("'||c.column_name||'"),''~'')');
      elsif c.data_type in ('VARCHAR2','CHAR','NVARCHAR2','NCHAR') then
        add_expr('nvl("'||c.column_name||'",''~'')');
      elsif c.data_type = 'DATE' then
        add_expr('nvl(to_char("'||c.column_name||'",''YYYYMMDDHH24MISS''),''~'')');
      elsif c.data_type like 'TIMESTAMP%WITH TIME ZONE' then
        add_expr('nvl(to_char("'||c.column_name||'",''YYYYMMDDHH24MISSFF9TZR''),''~'')');
      elsif c.data_type like 'TIMESTAMP%' then
        add_expr('nvl(to_char("'||c.column_name||'",''YYYYMMDDHH24MISSFF9''),''~'')');
      elsif c.data_type = 'RAW' then
        add_expr('nvl(rawtohex("'||c.column_name||'"),''~'')');
      elsif c.data_type in ('CLOB','NCLOB') then
        add_expr('nvl(to_char(dbms_lob.getlength("'||c.column_name||'")),''~'')');
        add_expr('nvl(dbms_lob.substr("'||c.column_name||'",2000,1),''~'')');
      elsif c.data_type = 'BLOB' then
        add_expr('nvl(to_char(dbms_lob.getlength("'||c.column_name||'")),''~'')');
        add_expr('nvl(rawtohex(dbms_lob.substr("'||c.column_name||'",1000,1)),''~'')');
      else
        v_skip := v_skip || c.column_name || '(' || c.data_type || ') ';
      end if;
    end loop;
    if i = 0 then v_sum := '0'; end if;
    begin
      execute immediate 'select count(*), nvl(sum(' || v_sum || '),0) from "' || t.owner || '"."' || t.table_name || '"'
        into v_cnt, v_hash;
      dbms_output.put_line(t.owner||'.'||t.table_name||';'||v_cnt||';'||v_hash||';saltate: '||nvl(v_skip,'-'));
    exception when others then
      dbms_output.put_line(t.owner||'.'||t.table_name||';ERRORE '||sqlcode);
    end;
  end loop;
end;
/
spool off
exit
EOF

for v in src tgt; do
  if [ "$v" = "src" ]; then T[__LIST__]="$SCHEMA_IN"; else T[__LIST__]="$TGT_IN"; fi
  T[__SFX__]="$v"
  printf '%s\n' "$TPL63" | emit "63_struttura_$v.sql"
  printf '%s\n' "$TPL64" | emit "64_hash_$v.sql"
done

emit 65_confronta_profondo.sh x <<'EOF'
#!/bin/bash
# Confronta struttura e hash dei dati. Servono nella stessa cartella:
#   struttura_src.txt struttura_tgt.txt hash_src.txt hash_tgt.txt
# Con REMAP_SCHEMA i nomi degli schemi differiscono e il confronto va letto a mano.
export LC_ALL=C
TMP=$(mktemp -d)
tot=0
for t in struttura hash; do
  if [ ! -r "${t}_src.txt" ] || [ ! -r "${t}_tgt.txt" ]; then echo "Mancano ${t}_src.txt / ${t}_tgt.txt"; tot=1; continue; fi
  grep -v '^[[:space:]]*$' "${t}_src.txt" | sort > "$TMP/${t}_s"
  grep -v '^[[:space:]]*$' "${t}_tgt.txt" | sort > "$TMP/${t}_t"
  echo "=== $t: $(wc -l < "$TMP/${t}_s") righe sorgente, $(wc -l < "$TMP/${t}_t") righe target"
  if diff "$TMP/${t}_s" "$TMP/${t}_t" > "$TMP/${t}_d"; then
    echo "IDENTICO"
  else
    tot=1
    echo "DIFFERENZE per categoria (< solo sorgente, > solo target):"
    grep -E '^[<>]' "$TMP/${t}_d" | sed 's/^\(.\) /\1 /' | awk -F';' '{print substr($1,1,1) " " substr($1,3)}' | sort | uniq -c
    echo "--- dettaglio (prime 40 righe):"
    grep -E '^[<>]' "$TMP/${t}_d" | head -40
  fi
done
rm -rf "$TMP"
exit $tot
EOF

# ================================================================= LEGGIMI
{
echo "# Kit Data Pump: $DUMP"
echo
echo "Generato il $(date '+%Y-%m-%d %H:%M') da $CFG. Metodo: **$METODO**. Schemi: $APP."
[ -n "$RSCH" ] && echo "Remap schema: $RSCH. Schemi sul target: $TGT_SCHEMAS."
[ -n "$RTS" ] && echo "Remap tablespace: $RTS."
echo
echo "Prima di ogni script impostare ORACLE_SID e ORACLE_HOME del server su cui si lancia (come utente oracle)."
echo "Le password non sono nei file: expdp/impdp le chiedono."
echo
echo "| # | Dove | Script | Cosa fa |"
echo "| --- | --- | --- | --- |"
echo "| 1 | SORGENTE | 10_src_directory.sh | crea cartella e directory object |"
if [ "$METODO" = "dump" ]; then
echo "| 2 | SORGENTE | 20_export.sh | export Data Pump (SCN fresco, RAC gestito) |"
[ "$INCEXTRA" = "yes" ] && echo "| 3 | SORGENTE | 25_export_extra.sh | ruoli, profili, db link |"
echo "| 4 | SORGENTE | 40_copia.sh | copia sul target e controllo md5 |"
fi
echo "| 5 | TARGET | 30_tgt_directory.sh | crea cartella e directory object |"
echo "| 6 | TARGET | 35_tgt_tablespace.sql | crea i tablespace mancanti, controlla lo spazio |"
echo "| 7 | TARGET | 38_tgt_pulizia.sql | elenca gli utenti in conflitto (drop commentati) |"
[ "$METODO" = "network" ] && echo "| 8 | TARGET | 25_tgt_dblink.sql | db link verso il sorgente |"
[ "$METODO" = "dump" ] && [ "$INCEXTRA" = "yes" ] && echo "| 8 | TARGET | 55_import_extra.sh | ruoli, profili, db link (con conferma) |"
echo "| 9 | TARGET | 50_import.sh | import Data Pump |"
echo "| 10 | TARGET | 70_post_import.sql | ricompila gli oggetti, raccoglie le statistiche, elenca gli invalidi rimasti |"
echo "| 11 | SORGENTE | 60_verifica_src.sql | oggetti, invalidi, righe per tabella |"
echo "| 12 | TARGET | 61_verifica_tgt.sql | stessi controlli sul target |"
echo "| 13 | ovunque | 62_confronta.sh | confronto dei conteggi (portare i due conta_*.txt nella stessa cartella) |"
echo "| 14 | SORGENTE e TARGET | 63_struttura_src.sql / 63_struttura_tgt.sql | struttura: colonne, vincoli, indici, sequenze, grant, codice, job... |"
echo "| 15 | SORGENTE e TARGET | 64_hash_src.sql / 64_hash_tgt.sql | hash dei dati di ogni tabella (piu' lento) |"
echo "| 16 | ovunque | 65_confronta_profondo.sh | confronto di struttura e hash (servono i 4 file .txt prodotti sopra) |"
echo
echo "L'ordine della tabella e' quello consigliato: i numeri nei nomi dei file servono solo a riconoscerli. Il post-import (70) va fatto PRIMA delle verifiche, cosi' gli invalidi sono quelli veri."
echo "Dopo l'import: test funzionale col referente, poi backup RMAN del target. Il rollback e' nel brogliaccio (sezione 7)."
} > "$OUT/00_LEGGIMI.md"

cp "$CFG" "$OUT/config.usato.env"

# ================================================================= brogliaccio con i valori
TPL="$HERE/modelli/Brogliaccio Data Pump.md"; [ -r "$TPL" ] || TPL="$HERE/Brogliaccio Data Pump.md"
if [ -r "$TPL" ]; then
  t=$(cat "$TPL")
  declare -A P=(
    [SRC_HOST]="$(g SRC_HOST)" [TGT_HOST]="$TGT_HOST" [SRC_TNS]="$SRC_TNS" [TGT_TNS]="$TGT_TNS"
    [APP_SCHEMA]="$APP" [NEW_SCHEMA]="$TGT_SCHEMAS" [SCHEMA_IN]="$SCHEMA_IN"
    [SRC_TS]="" [TGT_TS]="" [DP_DIR]="$DP_DIR" [DP_PATH]="$DP_PATH" [DUMP_FILE]="$DUMP"
    [PARALLEL]="$PAR" [FILESIZE]="$FSIZE" [SCN]="$SCN" [TGT_VERSION]="$TVER" [DBLINK]="$DBLINK"
  )
  for k in "${!P[@]}"; do [ -n "${P[$k]}" ] && t="${t//\{\{$k\}\}/${P[$k]}}"; done
  printf '%s\n' "$t" > "$OUT/brogliaccio.md"
fi

echo "Kit generato in: $OUT/"
ls -1 "$OUT"
echo
echo "Parti da $OUT/00_LEGGIMI.md"
