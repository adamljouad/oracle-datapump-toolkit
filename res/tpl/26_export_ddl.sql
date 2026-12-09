-- SORGENTE: sqlplus / as sysdba @26_export_ddl.sql
-- Scrive in __DP_PATH__ il DDL di profili, ruoli (assegnati agli utenti e ruoli dei ruoli; ROLES_SCOPE=oggetti o tutti ne aggiunge), utenti e grant dei ruoli (40_copia.sh lo porta sul target).
-- I file degli utenti contengono gli hash delle password: cancellarli a fine lavoro.
set long 1000000 longchunksize 1000000 pagesize 0 linesize 300 trimspool on feedback off heading off verify off echo off define off
exec dbms_metadata.set_transform_param(dbms_metadata.session_transform,'SQLTERMINATOR',true);
set termout off

spool __DP_PATH__/ddl___DUMP___01_profili.sql
select dbms_metadata.get_ddl('PROFILE', profile)
  from (select distinct profile from dba_users where username in (__SCHEMA_IN__) and profile <> 'DEFAULT');
spool off

spool __DP_PATH__/ddl___DUMP___02_ruoli.sql
select dbms_metadata.get_ddl('ROLE', role) from dba_roles where oracle_maintained = 'N' and __ROLEFILT__;
spool off

spool __DP_PATH__/ddl___DUMP___03_utenti.sql
select dbms_metadata.get_ddl('USER', username) from dba_users where username in (__SCHEMA_IN__);
select dbms_metadata.get_granted_ddl('ROLE_GRANT', username) from dba_users u
 where username in (__SCHEMA_IN__) and exists (select 1 from dba_role_privs where grantee = u.username);
select dbms_metadata.get_granted_ddl('SYSTEM_GRANT', username) from dba_users u
 where username in (__SCHEMA_IN__) and exists (select 1 from dba_sys_privs where grantee = u.username);
select dbms_metadata.get_granted_ddl('DEFAULT_ROLE', username) from dba_users u
 where username in (__SCHEMA_IN__) and exists (select 1 from dba_role_privs where grantee = u.username);
select dbms_metadata.get_granted_ddl('TABLESPACE_QUOTA', username) from dba_users u
 where username in (__SCHEMA_IN__) and exists (select 1 from dba_ts_quotas where username = u.username);
spool off

spool __DP_PATH__/ddl___DUMP___04_grant_ruoli.sql
select dbms_metadata.get_granted_ddl('SYSTEM_GRANT', role) from dba_roles r
 where oracle_maintained = 'N' and __ROLEFILT__ and exists (select 1 from dba_sys_privs where grantee = r.role);
select dbms_metadata.get_granted_ddl('ROLE_GRANT', role) from dba_roles r
 where oracle_maintained = 'N' and __ROLEFILT__ and exists (select 1 from dba_role_privs where grantee = r.role);
select dbms_metadata.get_granted_ddl('OBJECT_GRANT', role) from dba_roles r
 where oracle_maintained = 'N' and __ROLEFILT__ and exists (select 1 from dba_tab_privs where grantee = r.role);
select dbms_metadata.get_granted_ddl('OBJECT_GRANT', username) from dba_users u
 where username in (__SCHEMA_IN__) and exists (select 1 from dba_tab_privs where grantee = u.username and owner not in (__SCHEMA_IN__));
spool off

set termout on
prompt DDL scritto in __DP_PATH__: ddl___DUMP___01_profili.sql 02_ruoli 03_utenti 04_grant_ruoli
exit
