-- SORGENTE: sqlplus / as sysdba @60_verifica_src.sql   (scrive conta_src.txt nella cartella corrente)
set pagesize 200 linesize 200 feedback off verify off trimspool on serveroutput on size unlimited echo off
col owner for a22
col object_type for a22
col object_name for a40
prompt === OGGETTI PER SCHEMA E TIPO
select owner, object_type, count(*) n from dba_objects where owner in (__SCHEMA_IN__) group by owner, object_type order by 1,2;
prompt === OGGETTI INVALIDI
select owner, object_type, object_name from dba_objects where status='INVALID' and owner in (__SCHEMA_IN__) order by 1,2,3;
prompt === INVALIDI: scritti in invalidi_src.txt (OWNER;TIPO;NOME)
spool invalidi_src.txt
select owner||';'||object_type||';'||object_name from dba_objects where status='INVALID' and owner in (__SCHEMA_IN__) order by 1;
spool off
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
