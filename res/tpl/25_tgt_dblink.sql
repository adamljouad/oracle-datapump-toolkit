-- TARGET: sqlplus / as sysdba @25_tgt_dblink.sql   (nel PDB del target)
-- Crea il db link verso il sorgente (chiede la password, non resta nel file).
-- Il link e' PUBBLICO con utente fisso: impdp gira come __TGT_DB_USER__ e un link privato creato da SYS non lo vedrebbe.
-- L'utente del link sul sorgente deve avere il ruolo DATAPUMP_EXP_FULL_DATABASE (system ce l'ha). Si elimina con 95_rimuovi_tgt.sh.
set verify off
whenever sqlerror exit failure
select 'Si sta lavorando nel container: ' || sys_context('USERENV','CON_NAME') as container from dual;
accept pwd char prompt 'Password di __DB_USER__ sul sorgente: ' hide
begin execute immediate 'drop public database link __DBLINK__'; exception when others then null; end;
/
create public database link __DBLINK__ connect to __DB_USER__ identified by "&pwd" using '__SRC_TNS__';
select 'link ok, versione sorgente: ' || version from v$instance@__DBLINK__;
select count(*) as segmenti_degli_schemi_sul_sorgente from dba_segments@__DBLINK__ where owner in (__SCHEMA_IN__);
exit
