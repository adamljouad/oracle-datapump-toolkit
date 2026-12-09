package dpkit;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

/** Porting di unisci_valori.sh: unisce valori_src.env e valori_tgt.env in un config.env. */
public final class Merger {
    private Merger() {}

    public static final class Result {
        public String config;
        public final List<String> notes = new ArrayList<String>();
        // dal raccogli_valori.sh piu' recente: servizi attivi e porta, per proporre SRC_TNS/TGT_TNS
        public final List<String> srcServices = new ArrayList<String>(), tgtServices = new ArrayList<String>();
        public String srcBest = "", tgtBest = "", srcPort = "1521", tgtPort = "1521", srcHostName = "", tgtHostName = "";
    }

    private static List<String> services(String csv) {
        List<String> l = new ArrayList<String>();
        for (String s : csv.split(",")) if (!s.trim().isEmpty()) l.add(s.trim());
        return l;
    }

    /** Il servizio col nome del database (con o senza dominio); altrimenti il primo. */
    static String best(List<String> list, String unique) {
        for (String s : list)
            if (!unique.isEmpty() && (s.equalsIgnoreCase(unique) || s.toLowerCase().startsWith(unique.toLowerCase() + "."))) return s;
        return list.isEmpty() ? "" : list.get(0);
    }

    private static String q(String k, String v) { return k + "=\"" + v + "\"\n"; }

    /** Confronto per versioni come "sort -V" (sufficiente per 19.0.0.0.0 e simili). */
    static int versionCompare(String a, String b) {
        String[] x = a.split("[^0-9A-Za-z]+"), y = b.split("[^0-9A-Za-z]+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            String p = i < x.length ? x[i] : "0", r = i < y.length ? y[i] : "0";
            boolean np = p.matches("\\d+"), nr = r.matches("\\d+");
            int c;
            if (np && nr) c = new java.math.BigInteger(p).compareTo(new java.math.BigInteger(r));
            else c = p.compareTo(r);
            if (c != 0) return c;
        }
        return 0;
    }

    public static Result merge(List<String> src, List<String> tgt) {
        Result res = new Result();
        List<String> n = res.notes;

        String sCs = Env.get(src, "SRC_CHARSET"), tCs = Env.get(tgt, "TGT_CHARSET");
        String sCo = Env.get(src, "SRC_COMPAT"), tCo = Env.get(tgt, "TGT_COMPAT");
        String sCp = Env.get(src, "SRC_CPU"), tCp = Env.get(tgt, "TGT_CPU");
        String sVf = Env.get(src, "SRC_VERSION"), tVf = Env.get(tgt, "TGT_VERSION_FULL");

        String par = "";
        if (!sCp.isEmpty() && !tCp.isEmpty()) {
            int a = Env.toInt(sCp, 1), b = Env.toInt(tCp, 1);
            int p = Math.min(a, b);
            if (p < 1) p = 1;
            par = String.valueOf(p);
        }

        String tver = "";
        if (!sCo.isEmpty() && !tCo.isEmpty() && !sCo.equals(tCo)) {
            if (versionCompare(tCo, sCo) < 0) tver = tCo;
        }

        if (!sCs.equals(tCs))
            n.add("ATTENZIONE: charset diverso (sorgente " + sCs + ", target " + tCs + "). Non procedere senza una prova.");
        else
            n.add("OK: charset uguale (" + sCs + ").");
        if (!tver.isEmpty())
            n.add("ATTENZIONE: compatible del target (" + tCo + ") più basso del sorgente (" + sCo + "): serve version=" + tver + " nell'export (già inserito).");
        else
            n.add("OK: compatible sorgente " + sCo + ", target " + tCo + ": version= non serve.");

        String sCdb = Env.get(src, "SRC_CDB"), tCdb = Env.get(tgt, "TGT_CDB");
        String sSt = Env.get(src, "SRC_STORAGE"), tSt = Env.get(tgt, "TGT_STORAGE");
        String tOmf = Env.get(tgt, "TGT_OMF"), tDfd = Env.get(tgt, "TGT_DF_DIR");
        int sEnc = Env.toInt(Env.get(src, "SRC_ENC"), 0), sEncTs = Env.toInt(Env.get(src, "SRC_ENCTS"), 0);
        int sLong = Env.toInt(Env.get(src, "SRC_LONG"), 0);
        String tWal = Env.get(tgt, "TGT_WALLET");

        String encr = "";
        if (sEnc > 0 || sEncTs > 0) {
            encr = "yes";
            n.add("ATTENZIONE: dati cifrati (TDE) nel sorgente. ENCRYPTION=yes inserito: expdp/impdp chiederanno una password per il dump.");
            if (!tWal.startsWith("OPEN"))
                n.add("ATTENZIONE: wallet del target non aperto (stato: " + (tWal.isEmpty() ? "sconosciuto" : tWal) + "): l'import dei dati cifrati fallira'.");
        }
        if (sLong > 0)
            n.add("Nota: " + sLong + " colonne LONG/LONG RAW negli schemi: con METODO=network l'import di quelle tabelle fallisce (ORA-31679), usare METODO=dump.");

        if ("YES".equals(sCdb) || "YES".equals(tCdb))
            n.add("Nota: multitenant (sorgente CDB=" + sCdb + ", target CDB=" + tCdb + "). SRC_TNS/TGT_TNS devono puntare al service del PDB, non a quello del CDB.");

        String dfdirOut = tDfd;
        if ("ASM".equals(tSt) && tOmf.isEmpty()) {
            n.add("ATTENZIONE: target su ASM senza db_create_file_dest: imposta TGT_DF_DIR=\"+NOME_DISKGROUP\" in config.env.");
        } else if ("ASM".equals(tSt)) {
            n.add("OK: target su ASM con OMF (" + tOmf + "): i tablespace verranno creati senza percorso.");
            dfdirOut = "";
        } else if (tDfd.isEmpty() && tOmf.isEmpty()) {
            n.add("ATTENZIONE: nessun percorso datafile ne' OMF sul target: imposta TGT_DF_DIR in config.env.");
        }
        if ("ASM".equals(sSt) && "FS".equals(tSt))
            n.add("Nota: sorgente su ASM, target su filesystem: i tablespace vanno ricreati con percorsi del filesystem (TGT_DF_DIR=" + tDfd + ").");

        if (!sVf.equals(tVf))
            n.add("Nota: versioni diverse (sorgente " + sVf + ", target " + tVf + "): normale se è lo stesso major.");
        n.add("Parallelismo proposto: " + par + " (CPU sorgente " + sCp + ", target " + tCp + ").");
        n.add("Da completare a mano in config.env: SRC_TNS, TGT_TNS e TGT_HOST (IP raggiungibile dal sorgente, non l'IP NAT 10.0.2.15).");

        res.srcServices.addAll(services(Env.get(src, "SRC_SERVICES")));
        res.tgtServices.addAll(services(Env.get(tgt, "TGT_SERVICES")));
        res.srcBest = best(res.srcServices, Env.get(src, "SRC_UNIQUE"));
        res.tgtBest = best(res.tgtServices, Env.get(tgt, "TGT_UNIQUE"));
        if (!Env.get(src, "SRC_PORT").isEmpty()) res.srcPort = Env.get(src, "SRC_PORT");
        if (!Env.get(tgt, "TGT_PORT").isEmpty()) res.tgtPort = Env.get(tgt, "TGT_PORT");
        res.srcHostName = Env.get(src, "SRC_HOST");
        res.tgtHostName = Env.get(tgt, "TGT_HOST");
        if (!res.srcServices.isEmpty())
            n.add("Servizi attivi sul sorgente: " + String.join(", ", res.srcServices) + " (proposto: " + res.srcBest + ", porta " + res.srcPort + ").");
        if (!res.tgtServices.isEmpty())
            n.add("Servizi attivi sul target: " + String.join(", ", res.tgtServices) + " (proposto: " + res.tgtBest + ", porta " + res.tgtPort + ").");

        String apps = Generator.joinSchemas(Env.get(src, "APP_SCHEMA"));
        String tgtDp = Env.get(tgt, "TGT_DP_PATH");
        if (tgtDp.isEmpty()) tgtDp = Env.get(src, "DP_PATH");

        StringBuilder c = new StringBuilder();
        c.append("# config.env generato il ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date())).append(" da unisci_valori.sh\n");
        c.append("# Le righe senza # sono i valori; quelle con # sono opzioni facoltative (togliere il # per attivarle).\n\n");
        c.append("# ---------- connessioni\n");
        c.append(q("SRC_HOST", Env.get(src, "SRC_HOST")));
        c.append("# alias di tnsnames.ora per il sorgente (es. testrac)\n");
        c.append(q("SRC_TNS", ""));
        c.append("# ATTENZIONE: TGT_HOST deve essere l'IP raggiungibile dal sorgente (non 10.0.2.15 se la scheda e' NAT)\n");
        c.append(q("TGT_HOST", Env.get(tgt, "TGT_HOST")));
        c.append("# alias di tnsnames.ora per il target, raggiungibile dal sorgente (es. TESTFORM_TGT)\n");
        c.append(q("TGT_TNS", ""));
        c.append("\n# ---------- cosa migrare\n");
        c.append(q("APP_SCHEMA", apps));
        c.append(q("DUMP_FILE", Env.get(src, "DUMP_FILE")));
        c.append(q("DP_DIR", Env.get(src, "DP_DIR")));
        c.append(q("DP_PATH", Env.get(src, "DP_PATH")));
        c.append(q("TGT_DP_PATH", tgtDp));
        c.append(q("FILESIZE", Env.get(src, "FILESIZE")));
        c.append(q("PARALLEL", par));
        c.append(q("SCN", Env.get(src, "SCN")));
        c.append("\n# ---------- sorgente RAC? (TRUE aggiunge cluster=n all'export)\n");
        c.append(q("SRC_RAC", Env.get(src, "SRC_RAC")));
        c.append("\n# ---------- tablespace da creare sul target (NOME:MB, ricavati dal sorgente)\n");
        c.append(q("TS_LIST", Env.get(src, "TS_LIST")));
        c.append("# cartella dei datafile sul target; vuoto = si usa OMF (db_create_file_dest)\n");
        c.append(q("TGT_DF_DIR", dfdirOut));
        c.append("\n");
        if (!tver.isEmpty()) c.append(q("TGT_VERSION", tver)); else c.append("# TGT_VERSION=\"\"\n");
        if (!encr.isEmpty()) c.append(q("ENCRYPTION", encr));
        else c.append("# ENCRYPTION=\"yes\"      # yes = dump cifrato con password al prompt (obbligatorio se ci sono dati TDE)\n");
        c.append("\n");
        c.append(Env.resource("/opzioni.txt"));
        res.config = c.toString();
        return res;
    }
}
