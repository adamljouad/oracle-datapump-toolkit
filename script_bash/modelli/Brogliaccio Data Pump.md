# Brogliaccio migrazione con Data Pump

Uso: copia il file per ogni migrazione, compila il blocco `sed` della sezione 0 e lancialo: ottieni la copia di lavoro con i segnaposto `{{NOME}}` sostituiti.
Nessuna password nel file: `expdp`/`impdp` la chiedono al prompt.

---

## 0. Come si usa

**Metodo consigliato: gli script generano i comandi già pronti.**

| Passo | Dove | Comando |
| --- | --- | --- |
| 1 | sorgente, come `oracle` | `export ORACLE_SID=... ORACLE_HOME=...` poi `./raccogli_valori.sh src [SCHEMA1,SCHEMA2]` (senza schemi: tutti quelli applicativi) |
| 2 | target, come `oracle` | `export ORACLE_SID=... ORACLE_HOME=...` poi `./raccogli_valori.sh tgt` |
| 3 | dove vuoi | porta i due `valori_*.env` nella stessa cartella: `./unisci_valori.sh valori_src.env valori_tgt.env > config.env` |
| 4 | | apri `config.env`: completa `SRC_TNS`, `TGT_TNS`, `TGT_HOST` (IP raggiungibile dal sorgente); attiva le opzioni che ti servono (in fondo al file) |
| 5 | | `./genera_kit.sh config.env` crea la cartella `kit_<nome dump>/` con gli script numerati, `00_LEGGIMI.md` e `brogliaccio.md` (questo file con i valori già dentro) |
| 6 | sorgente e target | si eseguono gli script nell'ordine di `00_LEGGIMI.md` |

`SRC_TNS` e `TGT_TNS` possono essere alias di `tnsnames.ora` oppure la forma `ip:1521/servizio` (EZConnect), che non richiede di toccare nessun file.

**Opzioni di `config.env`** (default tra parentesi; si attivano togliendo il `#`):

| Opzione | Cosa cambia |
| --- | --- |
| `METODO` (`dump`) | `dump` = export su file, copia, import. `network` = import diretto via db link, senza file (serve `DBLINK`) |
| `DB_USER` (`system`), `SSH_USER` (`oracle`) | utente Data Pump e utente per la copia con `scp` |
| `FLASHBACK` (`scn`) | `scn` = export consistente, con SCN ripreso al momento giusto dallo script; `none` = senza |
| `COMPRESSION` (`none`) | `none`, `metadata_only` o `all` (quest'ultima richiede Advanced Compression) |
| `EXCLUDE_STATS` (`yes`) | non porta le statistiche: si raccolgono dopo con `70_post_import.sql` |
| `CONTENT` (`all`) | `all`, `metadata_only`, `data_only` |
| `INCLUDE_EXTRA` (`yes`) | esporta e importa anche ruoli, profili e db link |
| `TABLE_EXISTS_ACTION` (`skip`) | `skip`, `append`, `truncate`, `replace` |
| `DISABLE_ARCHIVE_LOGGING` (`no`) | `yes` riduce il redo, ma non va usato se il target ha uno standby |
| `REMAP_SCHEMA`, `REMAP_TABLESPACE` | coppie `VECCHIO:NUOVO` separate da virgola |
| `SRC_RAC` (`TRUE` se RAC) | aggiunge `cluster=n` all'export |
| `EXTRA_EXPDP`, `EXTRA_IMPDP` | parametri a piacere (es. `exclude=table:"IN ('LOG')"`) |

Cosa fanno gli script generati, in breve: creano la directory, esportano con SCN fresco, copiano e verificano l'md5, creano i tablespace mancanti (e controllano lo spazio di quelli già presenti), elencano gli utenti in conflitto con i `drop` commentati, importano, confrontano i conteggi riga per riga e ricompilano.

Il resto di questo documento resta il riferimento: spiega cosa fa ogni comando e come comportarsi quando qualcosa va storto.

### Alternativa manuale (senza script)


```bash
sed \
 -e 's|{{SRC_HOST}}||g'    -e 's|{{TGT_HOST}}||g' \
 -e 's|{{SRC_TNS}}||g'     -e 's|{{TGT_TNS}}||g' \
 -e 's|{{APP_SCHEMA}}||g'  -e 's|{{NEW_SCHEMA}}||g'  -e 's|{{SCHEMA_IN}}||g' \
 -e 's|{{SRC_TS}}||g'      -e 's|{{TGT_TS}}||g' \
 -e 's|{{DP_DIR}}||g'      -e 's|{{DP_PATH}}||g'     -e 's|{{DUMP_FILE}}||g' \
 -e 's|{{PARALLEL}}||g'    -e 's|{{FILESIZE}}||g'    -e 's|{{SCN}}||g' \
 -e 's|{{TGT_VERSION}}||g' -e 's|{{DBLINK}}||g' \
 "Brogliaccio Data Pump.md" > datapump_CLIENTE.md
```

Alternativa: compili un file `valori.env` (una riga `NOME=valore` per segnaposto) e la sostituzione la fa un ciclo, senza toccare il blocco sopra:

```bash
cat > valori.env <<'EOF'
SRC_HOST=
TGT_HOST=
SRC_TNS=
TGT_TNS=
APP_SCHEMA=
NEW_SCHEMA=
SCHEMA_IN=
SRC_TS=
TGT_TS=
DP_DIR=DP_DIR
DP_PATH=
DUMP_FILE=
PARALLEL=4
FILESIZE=10G
SCN=
TGT_VERSION=
DBLINK=
EOF

# dopo averlo compilato:
args=(); while IFS='=' read -r k v; do [ -n "$k" ] && [ -n "$v" ] && args+=(-e "s|{{$k}}|$v|g"); done < valori.env
sed "${args[@]}" "Brogliaccio Data Pump.md" > datapump_CLIENTE.md
grep -o '{{[A-Z_]*}}' datapump_CLIENTE.md | sort -u     # segnaposto rimasti vuoti
```

## 1. Variabili

| Segnaposto | Cosa è | Esempio |
| --- | --- | --- |
| `{{SRC_HOST}}` / `{{TGT_HOST}}` | server sorgente / target | srv-old01 / srv-new01 |
| `{{SRC_TNS}}` / `{{TGT_TNS}}` | alias in `tnsnames.ora` | ORCL_SRC / ORCL_TGT |
| `{{APP_SCHEMA}}` | schemi da migrare, separati da virgola (per `expdp`/`impdp`) | APP1,APP2 |
| `{{SCHEMA_IN}}` | gli stessi schemi tra apici, per le query SQL (`in (...)`) | 'APP1','APP2' |
| `{{NEW_SCHEMA}}` | nome degli schemi sul target (uguale se non cambia) | APP1,APP2 |
| `{{SRC_TS}}` / `{{TGT_TS}}` | tablespace origine / destinazione (remap) | USERS / DATA01 |
| `{{DP_DIR}}` / `{{DP_PATH}}` | directory object / suo percorso | DP_DIR / /u01/dump |
| `{{DUMP_FILE}}` | prefisso del dump | app |
| `{{PARALLEL}}` | grado di parallelismo | 4 |
| `{{FILESIZE}}` | dimensione massima di ogni file di dump | 10G |
| `{{SCN}}` | SCN di riferimento per l'export consistente | 12345678 |
| `{{TGT_VERSION}}` | versione del target, se più vecchia del sorgente | 12.2 |
| `{{DBLINK}}` | nome del db link (solo metodo network_link) | LNK_SRC |

---

## 1bis. Come ricavare i valori

**Colpo d'occhio sul sorgente** (da `sqlplus / as sysdba`, poi la stessa query sul target):

```sql
set lines 200 pages 100 feed off
col k for a14
col v for a80
select 'HOST' k, host_name v from v$instance
union all select 'SID', instance_name from v$instance
union all select 'DB_UNIQUE_NAME', value from v$parameter where name='db_unique_name'
union all select 'VERSIONE', version_full from v$instance          -- da 18c; prima: version
union all select 'CHARSET', value from nls_database_parameters where parameter='NLS_CHARACTERSET'
union all select 'NCHARSET', value from nls_database_parameters where parameter='NLS_NCHAR_CHARACTERSET'
union all select 'SCN', to_char(current_scn) from v$database
union all select 'CPU_COUNT', value from v$parameter where name='cpu_count';
```

**Valore per valore**

| Segnaposto | Come lo ricavi |
| --- | --- |
| `{{SRC_HOST}}` / `{{TGT_HOST}}` | `hostname -f` sul server, oppure la query sopra (`HOST`) |
| `{{SRC_TNS}}` / `{{TGT_TNS}}` | alias presenti: `grep -E '^[A-Za-z0-9_.]+ *=' $ORACLE_HOME/network/admin/tnsnames.ora` (o in `$TNS_ADMIN`); prova con `tnsping <alias>`; servizi esposti dal listener: `lsnrctl services` |
| `{{APP_SCHEMA}}` / `{{SCHEMA_IN}}` | elenco schemi applicativi con dimensione (query A); `raccogli_valori.sh` li ricava da solo |
| `{{NEW_SCHEMA}}` | lo decidi tu; controlla che sul target non esista (query B) |
| `{{SRC_TS}}` | tablespace usati dallo schema (query C) |
| `{{TGT_TS}}` | tablespace del target con spazio libero (query D) |
| `{{DP_DIR}}` / `{{DP_PATH}}` | directory già presenti (query E); `DATA_PUMP_DIR` esiste sempre, oppure ne crei una; spazio con `df -h <percorso>` |
| `{{DUMP_FILE}}` | lo scegli tu: nome schema in minuscolo più data, es. `app_20261207` |
| `{{PARALLEL}}` | non oltre i core: `nproc` e `CPU_COUNT` dalla query sopra; partire da 4. Servono almeno tanti file di dump (`%U`) quanto il parallelismo |
| `{{FILESIZE}}` | lo scegli tu: la dimensione stimata dell'export divisa per `PARALLEL` (query F per la stima), arrotondata, es. 10G |
| `{{SCN}}` | `select current_scn from v$database;` poco prima dell'export, con l'applicazione ferma |
| `{{TGT_VERSION}}` | `VERSIONE` del target nella query sopra; serve solo se è più vecchia del sorgente |
| `{{DBLINK}}` | lo scegli tu; vedi quelli esistenti nella query G |

```sql
-- A. schemi applicativi con dimensione e data di creazione (sorgente)
select s.owner, u.created, u.default_tablespace, round(sum(s.bytes)/1024/1024/1024,2) gb
  from dba_segments s join dba_users u on u.username = s.owner
 where u.oracle_maintained = 'N'
 group by s.owner, u.created, u.default_tablespace order by gb desc;

-- B. lo schema esiste già sul target?
select username, account_status, created from dba_users where username in ({{SCHEMA_IN}});

-- C. tablespace usati dallo schema (sorgente)
select tablespace_name, segment_type, round(sum(bytes)/1024/1024,0) mb
  from dba_segments where owner in ({{SCHEMA_IN}})
 group by tablespace_name, segment_type order by mb desc;

-- D. tablespace del target con spazio libero
select t.tablespace_name, round(sum(f.bytes)/1024/1024/1024,1) gb_liberi
  from dba_tablespaces t left join dba_free_space f on f.tablespace_name = t.tablespace_name
 where t.contents = 'PERMANENT' group by t.tablespace_name order by 2 desc;

-- E. directory object esistenti
select directory_name, directory_path from dba_directories order by 1;

-- F. stima dimensione dei dati dello schema (sorgente)
select round(sum(bytes)/1024/1024/1024,2) gb from dba_segments where owner in ({{SCHEMA_IN}});

-- G. db link esistenti
select owner, db_link, host from dba_db_links order by 1,2;
```

Nota: le query A-G le lanci prima di avere i valori, quindi dove vedi un segnaposto nella query metti a mano il nome dello schema (es. `APP`).

---

## 2. Pre-check

Sul sorgente:

```sql
select banner_full from v$version;
select parameter, value from nls_database_parameters where parameter in ('NLS_CHARACTERSET','NLS_NCHAR_CHARACTERSET');
select round(sum(bytes)/1024/1024/1024,1) gb from dba_segments where owner in ({{SCHEMA_IN}});
select owner, tablespace_name, count(*) from dba_segments where owner in ({{SCHEMA_IN}}) group by owner, tablespace_name order by 1,2;
select owner, object_type, count(*) from dba_objects where owner in ({{SCHEMA_IN}}) group by owner, object_type order by 1,2;
select owner, count(*) invalidi from dba_objects where owner in ({{SCHEMA_IN}}) and status='INVALID' group by owner;
select current_scn from v$database;
select owner, db_link from dba_db_links where owner in ({{SCHEMA_IN}},'PUBLIC');
```

Sul target: stesso charset (o compatibile), spazio, tablespace creati.

```sql
select parameter, value from nls_database_parameters where parameter in ('NLS_CHARACTERSET','NLS_NCHAR_CHARACTERSET');
select tablespace_name, round(sum(bytes)/1024/1024/1024,1) gb_liberi from dba_free_space group by tablespace_name;
select username from dba_users where username in ({{SCHEMA_IN}});
```

- [ ] Versione target >= versione sorgente, altrimenti usare `version={{TGT_VERSION}}` nell'export
- [ ] Charset uguale (se diverso: valutare conversione, fare un test prima)
- [ ] Spazio su `{{DP_PATH}}` (sorgente e target): dump compresso circa 20-40% dei dati, da verificare
- [ ] Tablespace di destinazione creati sul target (`{{TGT_TS}}`) e con spazio
- [ ] Ruoli, profili, db link e grant che l'applicazione usa: da portare a parte (sezione 3)
- [ ] Backup del sorgente prima di iniziare
- [ ] Applicazione ferma o concordata la finestra: l'export deve partire da uno stato noto

---

## 3. Directory object e oggetti fuori dallo schema

Su entrambi i server:

```sql
create or replace directory {{DP_DIR}} as '{{DP_PATH}}';
grant read, write on directory {{DP_DIR}} to system;
```

L'export per schema porta l'utente, i grant sui suoi oggetti e le sue quote, ma non porta i ruoli, i profili, i db link pubblici e i grant fatti da altri. Si esportano a parte dal sorgente:

```bash
expdp system@{{SRC_TNS}} full=y content=metadata_only include=ROLE,PROFILE,DB_LINK \
  directory={{DP_DIR}} dumpfile=extra_{{DUMP_FILE}}.dmp logfile=exp_extra_{{DUMP_FILE}}.log
```

Sul target si guarda prima il contenuto con `sqlfile`, senza importare:

```bash
impdp system@{{TGT_TNS}} directory={{DP_DIR}} dumpfile=extra_{{DUMP_FILE}}.dmp \
  sqlfile=extra_{{DUMP_FILE}}.sql full=y
```

Revisionare `extra_{{DUMP_FILE}}.sql` (ruoli, profili e db link con password), poi importare con lo stesso comando senza `sqlfile`.

---

## 3bis. Tablespace sul target

I tablespace usati dagli schemi devono esistere sul target prima dell'import, con gli stessi nomi (altrimenti ORA-00959). Se il sorgente è su ASM e il target su filesystem, i datafile si creano a mano con il percorso del target.

Elenco dei tablespace usati (sorgente) e di quelli già presenti (target):

```sql
-- sorgente
select distinct tablespace_name from dba_segments where owner in ({{SCHEMA_IN}}) order by 1;
-- target
select tablespace_name from dba_tablespaces order by 1;
```

I mancanti si creano sul target (percorso dei datafile con `select name from v$datafile where rownum<=3;`, spazio con `df -h`):

```sql
create tablespace NOME datafile '/percorso/oradata/<DB>/nome01.dbf'
  size 100M autoextend on next 50M maxsize 4G;
```

Dimensioni: usare i MB per tablespace del report (`report_src.txt`) come minimo e `maxsize` abbondante. Controllare anche i tablespace già presenti (`mb_max` nel report del target) e il tablespace TEMP degli utenti.

Se sul target ci sono già utenti con gli stessi nomi (rimasugli di prove), vanno eliminati prima, altrimenti l'import salta le tabelle esistenti:

```sql
select username from dba_users where username in ({{SCHEMA_IN}});
drop user <NOME> cascade;     -- irreversibile: controllare di essere sul target giusto
```

---

## 4. Export

Stima dello spazio (non scrive il dump):

```bash
expdp system@{{SRC_TNS}} schemas={{APP_SCHEMA}} estimate_only=y estimate=blocks cluster=n \
  directory={{DP_DIR}} logfile=est_{{DUMP_FILE}}.log
```

Export consistente:

```bash
expdp system@{{SRC_TNS}} schemas={{APP_SCHEMA}} directory={{DP_DIR}} \
  dumpfile={{DUMP_FILE}}_%U.dmp logfile=exp_{{DUMP_FILE}}.log \
  parallel={{PARALLEL}} filesize={{FILESIZE}} cluster=n \
  flashback_scn={{SCN}} exclude=statistics logtime=all metrics=yes
```

Se il target è una versione più vecchia: aggiungere `version={{TGT_VERSION}}`.

- `cluster=n` serve quando il sorgente è un RAC: tutti i worker restano sull'istanza a cui sei collegato, e la directory del dump deve esistere solo su quel nodo. Collegarsi a un'istanza precisa (alias con il nodo, non lo SCAN) oppure lanciare `expdp` sul nodo stesso con `ORACLE_SID`.
- `compression=all` non c'è di proposito: richiede la licenza Advanced Compression. Se il cliente ce l'ha, si può aggiungere; senza, si comprime il dump a parte (`gzip`) prima di copiarlo.

Solo struttura (per provare l'import prima del dump vero):

```bash
expdp system@{{SRC_TNS}} schemas={{APP_SCHEMA}} content=metadata_only cluster=n directory={{DP_DIR}} \
  dumpfile=meta_{{DUMP_FILE}}.dmp logfile=exp_meta_{{DUMP_FILE}}.log
```

Controllo del dump:

```bash
ls -l {{DP_PATH}}/{{DUMP_FILE}}_*.dmp
tail -20 {{DP_PATH}}/exp_{{DUMP_FILE}}.log     # deve finire con "successfully completed"
```

Copia sul target (se server diversi):

```bash
scp {{DP_PATH}}/{{DUMP_FILE}}_*.dmp oracle@{{TGT_HOST}}:{{DP_PATH}}/
md5sum {{DP_PATH}}/{{DUMP_FILE}}_*.dmp          # sorgente
md5sum {{DP_PATH}}/{{DUMP_FILE}}_*.dmp          # target: deve coincidere
```

---

## 5. Import

Prima prova con solo struttura sul target (opzionale ma consigliata):

```bash
impdp system@{{TGT_TNS}} directory={{DP_DIR}} dumpfile=meta_{{DUMP_FILE}}.dmp \
  schemas={{APP_SCHEMA}} logfile=imp_meta_{{DUMP_FILE}}.log
```

Import vero (schemi e tablespace con gli stessi nomi del sorgente, i tablespace già creati sul target: sezione 3bis):

```bash
impdp system@{{TGT_TNS}} schemas={{APP_SCHEMA}} directory={{DP_DIR}} \
  dumpfile={{DUMP_FILE}}_%U.dmp logfile=imp_{{DUMP_FILE}}.log \
  parallel={{PARALLEL}} exclude=statistics transform=disable_archive_logging:y logtime=all metrics=yes
```

Se serve rinominare, si aggiungono (uno per ciascuno schema o tablespace): `remap_schema=VECCHIO:NUOVO` e `remap_tablespace=VECCHIO:NUOVO`.

Note:
- `transform=disable_archive_logging:y` riduce il redo, ma poi il target va coperto da un backup: se il DB ha uno standby non è sicuro usarlo (lo standby non riceverebbe i dati).
- `table_exists_action=replace` (o `truncate`) solo se le tabelle sono già sul target.
- Più schemi: `schemas=A,B` con un `remap_schema` per ciascuno.
- Se il tablespace sul target ha un altro nome e non si fa remap: `transform=segment_attributes:n` usa il default dell'utente.

Alternativa senza file di dump (il target legge direttamente dal sorgente via db link):

```sql
-- sul target
create database link {{DBLINK}} connect to system identified by "<password>" using '{{SRC_TNS}}';
```
```bash
impdp system@{{TGT_TNS}} network_link={{DBLINK}} schemas={{APP_SCHEMA}} \
  parallel={{PARALLEL}} flashback_scn={{SCN}} exclude=statistics \
  directory={{DP_DIR}} logfile=imp_net_{{DUMP_FILE}}.log
```

(Con `network_link` la directory serve solo per il log. La rete tra i due server è il collo di bottiglia. Eliminare il db link a fine lavoro.)

Controllo e ripresa di un job:

```bash
expdp system@{{SRC_TNS}} attach=<NOME_JOB>      # poi: status | stop_job | start_job | kill_job
```
```sql
select owner_name, job_name, operation, state from dba_datapump_jobs;
```

Job interrotti in `NOT RUNNING` e senza possibilità di ripresa: `drop table system.<NOME_JOB> purge;`

---

## 6. Dopo l'import

```sql
-- ricompilare e confrontare
@?/rdbms/admin/utlrp.sql
select owner, object_type, count(*) from dba_objects where owner in ({{SCHEMA_IN}}) group by owner, object_type order by 1,2;
select owner, object_type, object_name from dba_objects where owner in ({{SCHEMA_IN}}) and status='INVALID';

-- statistiche (abbiamo escluso quelle del dump)
begin
  for r in (select username from dba_users where username in ({{SCHEMA_IN}})) loop
    dbms_stats.gather_schema_stats(r.username, options=>'GATHER AUTO', degree=>{{PARALLEL}});
  end loop;
end;
/

-- quote e profilo dell'utente
select username, default_tablespace, temporary_tablespace, profile, account_status from dba_users where username in ({{SCHEMA_IN}}) order by 1;
select username, tablespace_name, bytes, max_bytes from dba_ts_quotas where username in ({{SCHEMA_IN}}) order by 1,2;
```

Conteggio righe da confrontare tra sorgente e target. Si genera lo script, lo si lancia su entrambi i lati e si confrontano i file:

```sql
set pages 0 lines 200 feed off head off
spool conta_schemi.sql
select 'select ''' || owner || '.' || table_name || ''' t, count(*) c from ' || owner || '."' || table_name || '";'
  from dba_tables where owner in ({{SCHEMA_IN}}) order by owner, table_name;
spool off
```

Lanciare `conta_schemi.sql` su sorgente e target (con `spool` su due file diversi) e confrontarli con `diff`. Se gli schemi sono stati rinominati, il confronto va fatto a mano.

- [ ] Log di import: elencare gli errori con `grep -E "ORA-|IMP-" imp_{{DUMP_FILE}}.log | sort | uniq -c`
- [ ] Ogni errore ORA- è noto e accettato, oppure risolto e ripetuto per quell'oggetto
- [ ] Oggetti invalidi uguali o meno rispetto al sorgente
- [ ] Sequence con il valore giusto (`select sequence_name, last_number from dba_sequences where sequence_owner in ({{SCHEMA_IN}})`)
- [ ] Job e scheduler dello schema (`dba_scheduler_jobs`, `dba_jobs`) attivi dove devono esserlo
- [ ] Grant e sinonimi pubblici usati dall'applicazione
- [ ] Directory object usati dall'applicazione (le directory non seguono lo schema)
- [ ] Test funzionale col referente
- [ ] Password dell'utente: controllare che l'applicazione si colleghi (`alter user <schema> identified by ...` se serve)

---

## 7. Rollback

Il sorgente non viene toccato da Data Pump: finché non si spegne o non si scrive solo sul target, il rollback è riportare l'applicazione sul vecchio server.

- Punto di non ritorno da scrivere nel piano: quando l'applicazione inizia a scrivere sul target.
- Dopo il periodo di osservazione: eliminare dump e db link, spegnere lo schema sul sorgente (`alter user <schema> account lock;` per ciascuno) prima di cancellare qualcosa.

---

## 8. Errori frequenti

| Errore | Causa tipica | Cosa fare |
| --- | --- | --- |
| ORA-39002 / ORA-39070 | directory object inesistente o senza permessi | controllare path, grant su `{{DP_DIR}}`, permessi di `oracle` sul filesystem |
| ORA-39087 | directory object con nome errato | nome in maiuscolo come in `dba_directories` |
| ORA-39001 | parametro non valido | rileggere il comando, spesso `version=` o `parallel=` |
| ORA-39083 + ORA-01918 | utente non esiste sul target | importare `extra_{{DUMP_FILE}}.dmp` (sez. 3) o creare l'utente |
| ORA-39083 + ORA-00959 | tablespace non esiste | creare il tablespace o `remap_tablespace` |
| ORA-39083 + ORA-01950 | nessuna quota sul tablespace | `alter user <schema> quota unlimited on <tablespace>;` |
| ORA-31684 | oggetto già esistente | `table_exists_action=` oppure pulire il target |
| ORA-31693 + ORA-02354 | errore su una tabella (spesso LOB/dati) | leggere l'errore sotto, rilanciare solo quella tabella con `tables=` |
| ORA-39126 | errore interno in un worker | di solito patch o bug: controllare la nota MOS col testo esatto |
| ORA-27038 | file di dump già esistente | cambiare nome o aggiungere `reuse_dumpfiles=y` |
| ORA-01555 | undo insufficiente con `flashback_scn` | aumentare `undo_retention` o ridurre la durata dell'export |
| ORA-12154 / ORA-12514 | alias o servizio sbagliato | `tnsping {{SRC_TNS}}`, `lsnrctl services` |
| UDE-00018 | client Data Pump incompatibile con la versione del DB | usare `expdp` dell'Oracle Home giusto |

Log e processi: leggere sempre il log (`{{DP_PATH}}/exp_{{DUMP_FILE}}.log`, `imp_{{DUMP_FILE}}.log`) e, per il job in corso, `v$session_longops` filtrando su `opname` del job. L'errore vero è quasi sempre una riga sopra quella mostrata a video.
