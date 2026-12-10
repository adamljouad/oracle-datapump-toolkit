package dpkit;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Porting di genera_kit.sh: da un config.env produce gli script Data Pump pronti. */
public final class Generator {
    private Generator() {}

    /** Il kit generato: nome file -> contenuto, più i file da rendere eseguibili e gli avvisi. */
    public static final class Kit {
        public String dir;
        public final Map<String, String> files = new LinkedHashMap<String, String>();
        public final Set<String> executable = new LinkedHashSet<String>();
        public final List<String> warnings = new ArrayList<String>();
        public String method;
        public String dump;
        public boolean hasExtra;
        public boolean hasDdl;
        public boolean srcDir;
    }

    // ------------------------------------------------------------------ utilità

    static String joinSchemas(String s) {
        List<String> out = new ArrayList<String>();
        for (String p : s.toUpperCase().replace(" ", "").split(",")) if (!p.isEmpty()) out.add(p);
        return String.join(",", out);
    }

    static String normTns(String s) {
        if (s.isEmpty() || s.startsWith("//") || s.contains("(")) return s;
        if (s.contains("/")) return "//" + s;
        return s;
    }

    private static String stripTrailingNl(String t) {
        int e = t.length();
        while (e > 0 && t.charAt(e - 1) == '\n') e--;
        return t.substring(0, e);
    }

    /** Come bash: parole separate da virgola o spazi. */
    private static List<String> words(String s) {
        List<String> r = new ArrayList<String>();
        for (String p : s.replace(',', ' ').trim().split("\\s+")) if (!p.isEmpty()) r.add(p);
        return r;
    }

    private static String joinOpts(List<String> o) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < o.size(); i++) {
            if (i > 0) b.append(" \\\n  ");
            b.append(o.get(i));
        }
        return b.toString();
    }

    /** Sostituzione dei segnaposto __X__ in un solo passaggio, chiavi più lunghe prima. */
    static String apply(String tpl, Map<String, String> vals) {
        List<String> keys = new ArrayList<String>(vals.keySet());
        Collections.sort(keys, new Comparator<String>() {
            public int compare(String a, String b) { return b.length() - a.length(); }
        });
        StringBuilder out = new StringBuilder();
        int i = 0, n = tpl.length();
        outer:
        while (i < n) {
            if (tpl.charAt(i) == '_') {
                for (String k : keys) {
                    if (tpl.startsWith(k, i)) { out.append(vals.get(k)); i += k.length(); continue outer; }
                }
            }
            out.append(tpl.charAt(i++));
        }
        return out.toString();
    }

    private static String g(Map<String, String> c, String k, String d) {
        String v = c.get(k);
        return (v == null || v.isEmpty()) ? d : v;
    }

    private static final String SCN_BLOCK_FRESH =
        "if [ -n \"${ORACLE_SID:-}\" ]; then\n"
      + "  NEW=$(sqlplus -s / as sysdba <<'SQL' | tr -d ' \\r\\n'\n"
      + "set pagesize 0 feedback off heading off\n"
      + "select current_scn from v$database;\n"
      + "SQL\n"
      + ")\n"
      + "  case \"$NEW\" in ''|*[!0-9]*) ;; *) SCN=\"$NEW\" ;; esac\n"
      + "fi\n"
      + "[ -n \"$SCN\" ] || { echo \"SCN non disponibile: impostare ORACLE_SID e ORACLE_HOME e rilanciare\"; exit 1; }\n"
      + "echo \"SCN usato: $SCN\"";
    private static final String SCN_BLOCK_NONE =
        "echo \"Export senza flashback_scn (FLASHBACK=none): i dati possono essere incoerenti se l applicazione scrive.\"";

    // ------------------------------------------------------------------ generazione

    /**
     * @param cfgName nome del config come scritto in 00_LEGGIMI.md (es. "config.env")
     * @param cfgText testo del config.env
     * @param outDir  nome della cartella del kit; vuoto = "kit_" + DUMP_FILE
     */
    /** Valori obbligatori mancanti: la finestra apre la sezione giusta e seleziona il primo campo. */
    public static final class MissingException extends IllegalArgumentException {
        public final List<String> keys;
        MissingException(List<String> keys, String msg) { super(msg); this.keys = keys; }
    }

    public static Kit generate(String cfgName, String cfgText, String outDir) {
        Map<String, String> C = Env.parseConfig(cfgText);
        Kit kit = new Kit();

        String metodo = g(C, "METODO", "dump");
        String dbUser = g(C, "DB_USER", "system");
        String sshUser = g(C, "SSH_USER", "oracle");
        String srcTns = normTns(g(C, "SRC_TNS", ""));
        String tgtTns = normTns(g(C, "TGT_TNS", ""));
        String tgtHost = g(C, "TGT_HOST", "");
        String dpDir = g(C, "DP_DIR", "DP_DIR");
        String dpPath = g(C, "DP_PATH", "");
        String tgtDpDir = g(C, "TGT_DP_DIR", dpDir);
        String tgtDpPath = g(C, "TGT_DP_PATH", dpPath);
        String dump = g(C, "DUMP_FILE", "");
        boolean tgtPathGiven = !g(C, "TGT_DP_PATH", "").isEmpty();
        String par = g(C, "PARALLEL", "2");
        boolean parAuto = par.equalsIgnoreCase("auto");
        String fsize = g(C, "FILESIZE", "5G");
        String scn = g(C, "SCN", "");
        String srcRac = g(C, "SRC_RAC", "");
        String dblink = g(C, "DBLINK", "DBLINK_DP");
        String flashback = g(C, "FLASHBACK", "scn");
        String comp = g(C, "COMPRESSION", "none");
        String exstats = g(C, "EXCLUDE_STATS", "yes");
        String content = g(C, "CONTENT", "all");
        String incExtra = g(C, "INCLUDE_EXTRA", "yes");
        String incDdl = g(C, "INCLUDE_DDL", "yes");
        String rolesScope = g(C, "ROLES_SCOPE", "utenti");
        String tea = g(C, "TABLE_EXISTS_ACTION", "skip");
        String disarch = g(C, "DISABLE_ARCHIVE_LOGGING", "no");
        String tver = g(C, "TGT_VERSION", "");
        String rsch = g(C, "REMAP_SCHEMA", "");
        String rts = g(C, "REMAP_TABLESPACE", "");
        String extraExp = g(C, "EXTRA_EXPDP", "");
        String extraImp = g(C, "EXTRA_IMPDP", "");
        String tsList = g(C, "TS_LIST", "");
        String dfDir = g(C, "TGT_DF_DIR", "");
        String encr = g(C, "ENCRYPTION", "no");
        String app = joinSchemas(g(C, "APP_SCHEMA", ""));

        // ---- valori che si propongono da soli quando mancano
        if (dump.isEmpty() && !app.isEmpty()) {
            String first = app.split(",")[0].replace("'", "").trim().toLowerCase();
            dump = first + "_" + new java.text.SimpleDateFormat("yyyyMMdd").format(new java.util.Date());
        }
        boolean pathAuto = dpPath.isEmpty();
        if (dpPath.isEmpty()) dpPath = "/tmp/dpkit_" + dump;
        if (!tgtPathGiven) tgtDpPath = dpPath;
        if (pathAuto) kit.warnings.add("Nota: nessuna cartella indicata, uso " + dpPath + " (sia sul sorgente sia sul target). Va bene per prove e DB piccoli; per grandi volumi indica una cartella su un disco capiente.");

        // ---- controlli
        List<String> miss = new ArrayList<String>();
        if (app.isEmpty()) miss.add("APP_SCHEMA");
        if (srcTns.isEmpty()) miss.add("SRC_TNS");
        if (tgtTns.isEmpty()) miss.add("TGT_TNS");
        if (!metodo.equals("dump") && !metodo.equals("network"))
            throw new IllegalArgumentException("METODO deve essere dump oppure network (trovato: " + metodo + ")");
        // network: nessun dump. La cartella sul sorgente serve solo per i piccoli file DDL (ruoli, profili, utenti, grant), se indicata
        boolean ddlOn = incDdl.equals("yes");
        boolean srcDir = metodo.equals("dump") || ddlOn;
        if (tgtHost.isEmpty() && (metodo.equals("dump") || ddlOn)) miss.add("TGT_HOST");
        if (!miss.isEmpty())
            throw new MissingException(miss, "Mancano questi valori in " + cfgName + ": " + String.join(" ", miss));
        if (tgtHost.equals("10.0.2.15"))
            kit.warnings.add("ATTENZIONE: TGT_HOST=10.0.2.15 e' l'IP NAT di VirtualBox: dal sorgente non e' raggiungibile.");
        if (comp.equals("all")) kit.warnings.add("ATTENZIONE: COMPRESSION=all richiede la licenza Advanced Compression.");
        if (dpDir.equalsIgnoreCase("DATA_PUMP_DIR") || tgtDpDir.equalsIgnoreCase("DATA_PUMP_DIR"))
            kit.warnings.add("ATTENZIONE: DATA_PUMP_DIR e' un directory object di Oracle: in un PDB non si puo' ridefinire (ORA-65040) e il toolkit non puo' puntarlo alla tua cartella. Usa un altro nome, per esempio DP_DIR.");
        if (metodo.equals("network")) {
            kit.warnings.add("Nota (METODO=network): non ci sono dump. Il db link deve usare un utente con DATAPUMP_EXP_FULL_DATABASE sul sorgente e il passo 25_tgt_dblink.sh lo crea PUBBLICO. Il parallelismo vale solo per i dati, non per i metadati.");
            if (!ddlOn) kit.warnings.add("ATTENZIONE: ruoli custom, profili e grant ricevuti da altri schemi NON vengono portati (l'import li lascia fuori e le viste che dipendono dai grant risultano invalide). Per portarli imposta INCLUDE_DDL=yes (i piccoli file DDL passano da una cartella sul sorgente).");
            if (!flashback.equals("scn")) kit.warnings.add("ATTENZIONE: con METODO=network e FLASHBACK=none i dati letti attraverso il link possono essere incoerenti se il sorgente e' in uso.");
        }
        if (disarch.equals("yes")) kit.warnings.add("ATTENZIONE: DISABLE_ARCHIVE_LOGGING=yes: non usarlo se il target ha uno standby.");

        kit.dir = (outDir == null || outDir.isEmpty()) ? "kit_" + dump : outDir;
        kit.method = metodo;
        kit.dump = dump;
        kit.hasExtra = incExtra.equals("yes");
        kit.srcDir = srcDir;
        if (ddlOn && (!rsch.isEmpty() || !rts.isEmpty()))
            kit.warnings.add("Nota: con i remap il DDL di utenti e grant viene riscritto sul target (nomi tra apici sostituiti con sed) prima di applicarlo.");
        kit.hasDdl = ddlOn;

        // ---- valori derivati
        String schemaIn = "'" + app.replace(",", "','") + "'";
        Map<String, String> RM = new HashMap<String, String>(), RT = new HashMap<String, String>();
        for (String p : words(rsch)) RM.put(p.substring(0, p.contains(":") ? p.indexOf(':') : p.length()), p.substring(p.lastIndexOf(':') + 1));
        for (String p : words(rts)) RT.put(p.substring(0, p.contains(":") ? p.indexOf(':') : p.length()), p.substring(p.lastIndexOf(':') + 1));

        StringBuilder tg = new StringBuilder();
        for (String s : words(app)) tg.append(RM.containsKey(s) ? RM.get(s) : s).append(',');
        String tgtSchemas = tg.length() > 0 ? tg.substring(0, tg.length() - 1) : "";
        String tgtIn = "'" + tgtSchemas.replace(",", "','") + "'";

        // ---- opzioni expdp
        List<String> expo = new ArrayList<String>(Arrays.asList("schemas=" + app, "directory=" + dpDir,
            "dumpfile=" + dump + "_%U.dmp", "logfile=exp_" + dump + ".log", "parallel=" + (parAuto ? "$PAR" : par), "filesize=" + fsize));
        if (srcRac.equals("TRUE")) expo.add("cluster=n");
        if (comp.equals("metadata_only") || comp.equals("all")) expo.add("compression=" + comp);
        if (flashback.equals("scn")) expo.add("flashback_scn=$SCN");
        if (exstats.equals("yes")) expo.add("exclude=statistics");
        if (!content.equals("all")) expo.add("content=" + content);
        if (!tver.isEmpty()) expo.add("version=" + tver);
        if (encr.equals("yes")) { expo.add("encryption=all"); expo.add("encryption_pwd_prompt=yes"); }
        expo.add("logtime=all"); expo.add("metrics=yes");
        if (!extraExp.isEmpty()) expo.add(extraExp);

        List<String> exto = new ArrayList<String>(Arrays.asList("full=y", "content=metadata_only", "parfile=extra_" + dump + ".par",
            "directory=" + dpDir, "dumpfile=extra_" + dump + ".dmp", "logfile=exp_extra_" + dump + ".log"));
        // filtri sui nomi (in un parfile per non avere problemi di apici): solo profili/ruoli/db link collegati agli schemi migrati
        StringBuilder xp = new StringBuilder();
        xp.append("include=PROFILE:\"IN (select profile from dba_users where username in (" + schemaIn + ") and profile <> 'DEFAULT')\"\n");
        if (!ddlOn) xp.append("include=ROLE:\"IN (select role from dba_roles where oracle_maintained = 'N' and " + roleFilter(schemaIn, rolesScope) + ")\"\n");
        xp.append("include=DB_LINK:\"IN (select db_link from dba_db_links where owner in (" + schemaIn + ",'PUBLIC'))\"\n");
        if (srcRac.equals("TRUE")) exto.add("cluster=n");
        if (encr.equals("yes")) { exto.add("encryption=all"); exto.add("encryption_pwd_prompt=yes"); }

        // ---- opzioni impdp
        List<String> impo = new ArrayList<String>();
        impo.add("schemas=" + app);
        if (metodo.equals("network")) {
            impo.add("network_link=" + dblink); impo.add("directory=" + tgtDpDir); impo.add("logfile=imp_" + dump + ".log");
            if (flashback.equals("scn")) impo.add("flashback_scn=$SCN");
        } else {
            impo.add("directory=" + tgtDpDir); impo.add("dumpfile=" + dump + "_%U.dmp"); impo.add("logfile=imp_" + dump + ".log");
        }
        if (encr.equals("yes") && metodo.equals("dump")) impo.add("encryption_pwd_prompt=yes");
        impo.add("parallel=" + (parAuto ? "$PAR" : par));
        for (String p : words(rsch)) impo.add("remap_schema=" + p);
        for (String p : words(rts)) impo.add("remap_tablespace=" + p);
        if (!tea.equals("skip")) impo.add("table_exists_action=" + tea);
        if (exstats.equals("yes")) impo.add("exclude=statistics");
        if (disarch.equals("yes")) impo.add("transform=disable_archive_logging:y");
        if (!content.equals("all")) impo.add("content=" + content);
        impo.add("logtime=all"); impo.add("metrics=yes");
        if (!extraImp.isEmpty()) impo.add(extraImp);

        String scnBlock = flashback.equals("scn") ? SCN_BLOCK_FRESH : SCN_BLOCK_NONE;

        // ---- tablespace
        StringBuilder ts = new StringBuilder(), tsNeed = new StringBuilder();
        for (String item : words(tsList)) {
            String name = item.contains(":") ? item.substring(0, item.indexOf(':')) : item;
            String[] parts = item.split(":");
            boolean temp = parts.length > 2 && parts[2].equalsIgnoreCase("T");
            String mbS = parts.length > 1 ? parts[1] : "";
            long mb = mbS.matches("[0-9]+") ? Long.parseLong(mbS) : 0;
            String tn = RT.containsKey(name) ? RT.get(name) : name;
            long need = mb * 13 / 10;
            long size = need < 100 ? 100 : need;
            tsNeed.append(tn).append(':').append(need).append(':').append(size).append(':').append(temp ? "T" : "D").append(' ');
            long max = mb * 3; if (max < 1024) max = 1024;
            String low = tn.toLowerCase();
            String clause;
            String fileKw = temp ? "tempfile" : "datafile";
            if (!dfDir.isEmpty() && dfDir.startsWith("+"))
                clause = fileKw + " ''" + dfDir + "'' size " + size + "M autoextend on next 50M maxsize " + max + "M";
            else if (!dfDir.isEmpty())
                clause = fileKw + " ''" + dfDir + "/" + low + "_01.dbf'' size " + size + "M autoextend on next 50M maxsize " + max + "M";
            else
                clause = fileKw + " size " + size + "M autoextend on next 50M maxsize " + max + "M";
            ts.append("declare n number; cap number;\nbegin\n")
              .append("  select count(*) into n from dba_tablespaces where tablespace_name = '").append(tn).append("';\n")
              .append("  if n = 0 then\n")
              .append("    execute immediate 'create ").append(temp ? "temporary " : "").append("tablespace ").append(tn).append(' ').append(clause).append("';\n")
              .append("    dbms_output.put_line('creato:      ").append(tn).append("');\n")
              .append("  else\n")
              .append("    select nvl(sum(greatest(bytes, maxbytes))/1048576, 0) into cap from ").append(temp ? "dba_temp_files" : "dba_data_files").append(" where tablespace_name = '").append(tn).append("';\n")
              .append("    dbms_output.put_line('esiste gia:  ").append(tn).append(" (capacita max ' || round(cap) || ' MB, necessari circa ").append(need).append(" MB)');\n")
              .append("    if cap < ").append(need).append(" then dbms_output.put_line('   >>> ATTENZIONE: spazio insufficiente in ").append(tn).append("'); end if;\n")
              .append("  end if;\nend;\n/\n");
        }
        String tsBlocks = ts.length() > 0 ? ts.toString() : "prompt TS_LIST vuoto nel config: nessun tablespace da creare";

        StringBuilder dr = new StringBuilder();
        for (String s : words(tgtSchemas)) dr.append("-- drop user ").append(s).append(" cascade;\n");

        // ---- valori per i modelli
        Map<String, String> T = new LinkedHashMap<String, String>();
        T.put("__DB_USER__", dbUser); T.put("__TGT_DB_USER__", g(C, "TGT_DB_USER", dbUser)); T.put("__SSH_USER__", sshUser);
        T.put("__SRC_TNS__", srcTns); T.put("__TGT_TNS__", tgtTns); T.put("__TGT_HOST__", tgtHost);
        T.put("__DP_DIR__", dpDir); T.put("__DP_PATH__", dpPath); T.put("__TGT_DP_DIR__", tgtDpDir); T.put("__TGT_DP_PATH__", tgtDpPath);
        T.put("__DUMP__", dump); T.put("__SCN__", scn); T.put("__PAR__", parAuto ? "dbms_stats.auto_degree" : par);
        T.put("__PARLINE__", parAuto ? "PAR=$(nproc 2>/dev/null || echo 2); [ \"$PAR\" -gt 8 ] && PAR=8; echo \"parallelismo automatico: $PAR (CPU di questo server, massimo 8)\"" : "");
        StringBuilder sedx = new StringBuilder();
        for (String pr : words(rsch + " " + rts)) {
            int ci = pr.indexOf(':');
            if (ci > 0 && ci < pr.length() - 1) sedx.append("s/\"").append(pr.substring(0, ci)).append("\"/\"").append(pr.substring(ci + 1)).append("\"/g;");
        }
        T.put("__SEDREMAP__", sedx.toString());
        T.put("__METODO__", metodo); T.put("__DFDIR__", dfDir);
        T.put("__DUMPPCT__", content.equals("metadata_only") ? "2" : comp.equals("all") ? "35" : "100");
        T.put("__DUMPNOTE__", content.equals("metadata_only") ? "solo metadati" : comp.equals("all") ? "con compressione, stima prudente" : "senza compressione");
        T.put("__TSNEED__", tsNeed.length() > 0 ? tsNeed.toString().trim() : ""); T.put("__DBLINK__", dblink);
        T.put("__SCHEMA_IN__", schemaIn); T.put("__TGT_IN__", tgtIn);
        T.put("__EXPOPTS__", joinOpts(expo)); T.put("__EXTOPTS__", joinOpts(exto)); T.put("__EXTPAR__", xp.toString().trim()); T.put("__IMPOPTS__", joinOpts(impo));
        T.put("__COPYDUMPS__", metodo.equals("dump") ? "__DUMP___*.dmp extra___DUMP__.dmp".replace("__DUMP__", dump) : "");
        T.put("__COPYFILES__", ddlOn ? " ddl___DUMP___*.sql".replace("___DUMP___", "_" + dump + "_") : "");
        T.put("__ROLESECT__", ddlOn ? ROLESECT : "");
        T.put("__ROLEFILT__", roleFilter(schemaIn, rolesScope));
        T.put("__SCNBLOCK__", scnBlock); T.put("__TS_BLOCKS__", tsBlocks); T.put("__DROPS__", dr.toString());

        // ================================================================ SORGENTE
        if (srcDir) emit(kit, T, "10_src_directory.sh", true, "10_src_directory.sh");
        emit(kit, T, "_spazio.sh", true, "spazio.sh");
        if (srcDir) { emit(kit, T, "90_pulizia_src.sh", true, "90_pulizia_src.sh"); emit(kit, T, "90_pulizia_tgt.sh", true, "90_pulizia_tgt.sh"); }
        {   // pulizia finale: file del job, cartella (se creata dal toolkit) e directory object
            Map<String, String> vs = new java.util.HashMap<String, String>(T), vt = new java.util.HashMap<String, String>(T);
            vs.put("__RM_LABEL__", "SORGENTE"); vs.put("__RM_PATH__", T.get("__DP_PATH__")); vs.put("__RM_DIR__", T.get("__DP_DIR__"));
            vt.put("__RM_LABEL__", "TARGET"); vt.put("__RM_PATH__", T.get("__TGT_DP_PATH__")); vt.put("__RM_DIR__", T.get("__TGT_DP_DIR__"));
            vs.put("__RM_EXTRA__", "");
            vt.put("__RM_EXTRA__", metodo.equals("network")
                ? "echo\nread -r -p \"Elimino il db link pubblico " + dblink + " (contiene la password dell'utente sul sorgente)? [s/N] \" r\nif [ \"$r\" = \"s\" ]; then\nsqlplus -s / as sysdba <<SQL\nset feedback on\ndrop public database link " + dblink + ";\nSQL\nelse\n  echo \"Db link lasciato.\"\nfi"
                : "");
            if (srcDir) emit(kit, vs, "95_rimuovi_src.sh", true, "95_rimuovi.sh");
            emit(kit, vt, "95_rimuovi_tgt.sh", true, "95_rimuovi.sh");
        }
        if (metodo.equals("dump")) {
            emit(kit, T, "20_export.sh", true, "20_export.sh");
            if (incExtra.equals("yes")) emit(kit, T, "25_export_extra.sh", true, "25_export_extra.sh");
        }
        if (ddlOn) emit(kit, T, "26_export_ddl.sql", false, "26_export_ddl.sql");
        if (srcDir) emit(kit, T, "40_copia.sh", true, "40_copia.sh");
        emit(kit, T, "60_verifica_src.sql", false, "60_verifica_src.sql");

        // ================================================================ TARGET
        emit(kit, T, "30_tgt_directory.sh", true, "30_tgt_directory.sh");
        emit(kit, T, "35_tgt_tablespace.sql", false, "35_tgt_tablespace.sql");
        emit(kit, T, "38_tgt_pulizia.sql", false, "38_tgt_pulizia.sql");
        if (ddlOn) { emit(kit, T, "36_tgt_ddl.sh", true, "36_tgt_ddl.sh"); emit(kit, T, "56_tgt_grant_ruoli.sh", true, "56_tgt_grant_ruoli.sh"); }
        if (metodo.equals("network")) {
            emit(kit, T, "25_tgt_dblink.sh", true, "25_tgt_dblink.sh");
            T.put("__USA_SCN__", flashback.equals("scn") ? "1" : "0");
            emit(kit, T, "50_import.sh", true, "50_import_network.sh");
        } else {
            emit(kit, T, "50_import.sh", true, "50_import_dump.sh");
            if (incExtra.equals("yes")) emit(kit, T, "55_import_extra.sh", true, "55_import_extra.sh");
        }
        emit(kit, T, "61_verifica_tgt.sql", false, "61_verifica_tgt.sql");
        emit(kit, T, "62_confronta.sh", true, "62_confronta.sh");
        emit(kit, T, "70_post_import.sql", false, "70_post_import.sql");

        // ================================================================ controlli profondi
        for (String v : new String[] {"src", "tgt"}) {
            Map<String, String> T2 = new LinkedHashMap<String, String>(T);
            T2.put("__LIST__", v.equals("src") ? schemaIn : tgtIn);
            T2.put("__ROLESECT__", ddlOn ? ROLESECT.replace("__RF__", roleFilter(v.equals("src") ? schemaIn : tgtIn, rolesScope)).replace("__LIST__", v.equals("src") ? schemaIn : tgtIn) : "");
            T2.put("__SFX__", v);
            emit(kit, T2, "63_struttura_" + v + ".sql", false, "63_struttura.sql");
            emit(kit, T2, "64_hash_" + v + ".sql", false, "64_hash.sql");
        }
        emit(kit, T, "65_confronta_profondo.sh", true, "65_confronta_profondo.sh");

        // ================================================================ LEGGIMI
        StringBuilder l = new StringBuilder();
        l.append("# Kit Data Pump: ").append(dump).append("\n\n");
        l.append("Generato il ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date())).append(" da ").append(cfgName)
         .append(". Metodo: **").append(metodo).append("**. Schemi: ").append(app).append(".\n");
        if (!rsch.isEmpty()) l.append("Remap schema: ").append(rsch).append(". Schemi sul target: ").append(tgtSchemas).append(".\n");
        if (!rts.isEmpty()) l.append("Remap tablespace: ").append(rts).append(".\n");
        l.append("\nPrima di ogni script impostare ORACLE_SID e ORACLE_HOME del server su cui si lancia (come utente oracle).\n");
        l.append("Le password non sono nei file: expdp/impdp le chiedono.\n\n");
        l.append("| # | Dove | Script | Cosa fa |\n| --- | --- | --- | --- |\n");
        if (srcDir) l.append("| 1 | SORGENTE | 10_src_directory.sh | crea cartella e directory object (e lascia un segno .dpkit_creata se l'ha creata lui) |\n");
        if (metodo.equals("dump")) {
            l.append("| 2 | SORGENTE | 20_export.sh | export Data Pump (SCN fresco, RAC gestito) |\n");
            if (incExtra.equals("yes")) l.append("| 3 | SORGENTE | 25_export_extra.sh | ruoli, profili, db link |\n");
        }
        if (srcDir) l.append("| 4 | SORGENTE | 40_copia.sh | copia sul target (dump e DDL; con network solo i DDL) e controllo md5 |\n");
        if (ddlOn) l.append("| 3b | SORGENTE | 26_export_ddl.sql | DDL di profili, ruoli, utenti e grant dei ruoli (40_copia lo porta sul target) |\n");
        l.append("| 5 | TARGET | 30_tgt_directory.sh | crea cartella e directory object |\n");
        l.append("| 6 | TARGET | 35_tgt_tablespace.sql | crea i tablespace mancanti, controlla lo spazio |\n");
        l.append("| 7 | TARGET | 38_tgt_pulizia.sql | elenca gli utenti in conflitto (drop commentati) |\n");
        if (metodo.equals("network")) l.append("| 8 | TARGET | 25_tgt_dblink.sh | db link verso il sorgente |\n");
        if (metodo.equals("dump") && incExtra.equals("yes")) l.append("| 8 | TARGET | 55_import_extra.sh | ruoli, profili, db link (con conferma) |\n");
        if (ddlOn) l.append("| 8b | TARGET | 36_tgt_ddl.sh | profili, ruoli, utenti con password e quote (con conferma) |\n");
        l.append("| 9 | TARGET | 50_import.sh | import Data Pump |\n");
        if (ddlOn) l.append("| 9b | TARGET | 56_tgt_grant_ruoli.sh | grant dei ruoli custom e grant sugli oggetti (dopo l'import) |\n");
        l.append("| 10 | TARGET | 70_post_import.sql | ricompila gli oggetti, raccoglie le statistiche, elenca gli invalidi rimasti |\n");
        l.append("| 11 | SORGENTE | 60_verifica_src.sql | oggetti, invalidi, righe per tabella |\n");
        l.append("| 12 | TARGET | 61_verifica_tgt.sql | stessi controlli sul target |\n");
        l.append("| 13 | ovunque | 62_confronta.sh | confronto dei conteggi (portare i due conta_*.txt nella stessa cartella) |\n");
        l.append("| 14 | SORGENTE e TARGET | 63_struttura_src.sql / 63_struttura_tgt.sql | struttura: colonne, vincoli, indici, sequenze, grant, codice, job... |\n");
        l.append("| 15 | SORGENTE e TARGET | 64_hash_src.sql / 64_hash_tgt.sql | hash dei dati di ogni tabella (piu' lento) |\n");
        l.append("| 16 | ovunque | 65_confronta_profondo.sh | confronto di struttura e hash (servono i 4 file .txt prodotti sopra) |\n");
        if (srcDir) l.append("| 17 | SORGENTE e TARGET | 90_pulizia_src.sh / 90_pulizia_tgt.sh | a fine lavoro: cancella i DDL con gli hash delle password e, se vuoi, i dump (con conferma) |\n");
        if (srcDir) l.append("| 18 | SORGENTE e TARGET | 95_rimuovi_src.sh / 95_rimuovi_tgt.sh | pulizia finale: file del job, cartella del dump (solo se creata dal toolkit e vuota) e directory object, tutto con conferma |\n");
        else l.append("| 18 | TARGET | 95_rimuovi_tgt.sh | pulizia finale: log dell'import, cartella (solo se creata dal toolkit e vuota), directory object e db link pubblico, tutto con conferma |\n");
        l.append("\nIl programma confronta anche gli oggetti invalidi (invalidi_src.txt / invalidi_tgt.txt, scritti da 60 e 61): solo quelli invalidi sul target e validi sul sorgente sono da controllare.\n\n");
        l.append("L'ordine della tabella e' quello consigliato: i numeri nei nomi dei file servono solo a riconoscerli. Il post-import (70) va fatto PRIMA delle verifiche, cosi' gli invalidi sono quelli veri.\n");
        l.append("Dopo l'import: test funzionale col referente, poi backup RMAN del target. Il rollback e' nel brogliaccio (sezione 7).\n");
        put(kit, "00_LEGGIMI.md", l.toString(), false);

        put(kit, "config.usato.env", cfgText, false, true);

        // ================================================================ brogliaccio
        String bt = stripTrailingNl(Env.resource("/modelli/brogliaccio.md"));
        Map<String, String> P = new LinkedHashMap<String, String>();
        P.put("SRC_HOST", g(C, "SRC_HOST", "")); P.put("TGT_HOST", tgtHost); P.put("SRC_TNS", srcTns); P.put("TGT_TNS", tgtTns);
        P.put("APP_SCHEMA", app); P.put("NEW_SCHEMA", tgtSchemas); P.put("SCHEMA_IN", schemaIn);
        P.put("SRC_TS", ""); P.put("TGT_TS", ""); P.put("DP_DIR", dpDir); P.put("DP_PATH", dpPath); P.put("DUMP_FILE", dump);
        P.put("PARALLEL", par); P.put("FILESIZE", fsize); P.put("SCN", scn); P.put("TGT_VERSION", tver); P.put("DBLINK", dblink);
        for (Map.Entry<String, String> e : P.entrySet())
            if (!e.getValue().isEmpty()) bt = bt.replace("{{" + e.getKey() + "}}", e.getValue());
        put(kit, "brogliaccio.md", bt + "\n", false, true);

        return kit;
    }

    /** Sezioni in piu' di 63_struttura: ruoli custom, loro grant e limiti dei profili. */
    /** Condizione SQL sui ruoli custom: "utenti" = solo quelli usati dagli schemi (assegnati, anche a catena tra ruoli, o con grant su oggetti degli schemi); "tutti" = tutti i custom. */
    static String roleFilter(String list, String scope) {
        if ("tutti".equals(scope)) return "1=1";
        String f = "role in (select granted_role from dba_role_privs start with grantee in (" + list + ") connect by nocycle prior granted_role = grantee";
        if ("oggetti".equals(scope)) f += " union select grantee from dba_tab_privs where owner in (" + list + ")";
        return f + ")";
    }

    private static final String ROLESECT =
        "select 'ROLEDEF;'||role||';'||password_required from dba_roles where oracle_maintained = 'N' and __RF__;\n"
      + "select 'RSYS;'||grantee||';'||privilege||';'||admin_option from dba_sys_privs where grantee in (select role from dba_roles where oracle_maintained = 'N' and __RF__);\n"
      + "select 'RROLE;'||grantee||';'||granted_role||';'||admin_option from dba_role_privs where grantee in (select role from dba_roles where oracle_maintained = 'N' and __RF__);\n"
      + "select 'ROBJ;'||grantee||';'||owner||'.'||table_name||';'||privilege||';'||grantable from dba_tab_privs where grantee in (select role from dba_roles where oracle_maintained = 'N' and __RF__);\n"
      + "select 'PROF;'||profile||';'||resource_name||';'||limit from dba_profiles where profile in (select profile from dba_users where username in (__LIST__));\n";

    private static void emit(Kit kit, Map<String, String> vals, String outName, boolean exec, String tplName) {
        String t = stripTrailingNl(apply(Env.resource("/tpl/" + tplName), vals));
        put(kit, outName, t + "\n", exec);
    }

    private static void put(Kit kit, String name, String content, boolean exec) { put(kit, name, content, exec, false); }

    private static void put(Kit kit, String name, String content, boolean exec, boolean raw) {
        kit.files.put(name, content);
        if (exec) kit.executable.add(name);
    }

    /** Scrive il kit in una cartella; imposta il bit di esecuzione dove serve (su Windows non ha effetto). */
    public static java.nio.file.Path write(Kit kit, java.nio.file.Path parent) throws java.io.IOException {
        java.nio.file.Path dir = parent.resolve(kit.dir);
        for (Map.Entry<String, String> e : kit.files.entrySet()) {
            java.nio.file.Path f = dir.resolve(e.getKey());
            Env.writeText(f, e.getValue());
            if (kit.executable.contains(e.getKey())) f.toFile().setExecutable(true, false);
        }
        return dir;
    }
}
