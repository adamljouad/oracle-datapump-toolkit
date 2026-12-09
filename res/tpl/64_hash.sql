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
