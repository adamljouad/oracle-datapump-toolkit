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
