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
