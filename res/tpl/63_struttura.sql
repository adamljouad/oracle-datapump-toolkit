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
__ROLESECT__spool off
exit
