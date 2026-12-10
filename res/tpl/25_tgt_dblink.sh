#!/bin/bash
# TARGET, come oracle (nel PDB del target). Crea il db link verso il sorgente.
# Chiede la password di __DB_USER__ sul sorgente (nella sequenza autonoma arriva da sola); non resta scritta in nessun file.
# Il link e' PUBBLICO con utente fisso: impdp gira come __TGT_DB_USER__ e un link privato creato da SYS non lo vedrebbe.
# L'utente del link sul sorgente deve avere il ruolo DATAPUMP_EXP_FULL_DATABASE (system ce l'ha). Si elimina con 95_rimuovi_tgt.sh.
set -u
IFS= read -r -s -p "Password di __DB_USER__ sul sorgente: " PW; echo
case "$PW" in
  '') echo "Password vuota"; exit 1 ;;
  *\"*) echo "La password contiene le virgolette: non supportata da questo passo (creare il link a mano)"; exit 1 ;;
esac
sqlplus -s / as sysdba <<SQL
whenever sqlerror exit failure
set define off verify off feedback off linesize 200
select 'Si sta lavorando nel container: ' || sys_context('USERENV','CON_NAME') from dual;
begin execute immediate 'drop public database link __DBLINK__'; exception when others then null; end;
/
create public database link __DBLINK__ connect to __DB_USER__ identified by "$PW" using '__SRC_TNS__';
select 'link ok, versione sorgente: ' || version from v\$instance@__DBLINK__;
select 'segmenti degli schemi sul sorgente: ' || count(*) from dba_segments@__DBLINK__ where owner in (__SCHEMA_IN__);
SQL
rc=$?
if [ $rc -ne 0 ]; then
  echo "ERRORE: db link non creato o non funzionante (vedi ORA- sopra)."
  echo "ORA-01017 = la password di __DB_USER__ sul SORGENTE non e' corretta (quella del sorgente, non del target)."
  echo "ORA-12514/12541 = il servizio o l'host __SRC_TNS__ non e' raggiungibile da questo server. Prova: sqlplus __DB_USER__@__SRC_TNS__"
fi
exit $rc
