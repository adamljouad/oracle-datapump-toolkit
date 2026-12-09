-- TARGET: sqlplus / as sysdba @25_tgt_dblink.sql
-- Crea il db link verso il sorgente (chiede la password, non resta nel file). Da eliminare a fine lavoro.
set verify off
accept pwd char prompt 'Password di __DB_USER__ sul sorgente: ' hide
create database link __DBLINK__ connect to __DB_USER__ identified by "&pwd" using '__SRC_TNS__';
select count(*) from dba_segments@__DBLINK__ where owner in (__SCHEMA_IN__);
exit
