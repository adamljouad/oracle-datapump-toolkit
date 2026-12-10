package dpkit;

import java.util.ArrayList;
import java.util.List;

/** L'elenco dei passi di un kit, nell'ordine consigliato da 00_LEGGIMI.md. */
public final class Steps {
    private Steps() {}

    public static final class Step {
        public final String file;     // nome dello script, oppure "@conta" / "@profondo" per i confronti
        public final String side;     // SRC, TGT oppure "" per i confronti
        public final String desc;
        public final boolean optional;
        public final boolean interactive;

        Step(String file, String side, String desc, boolean optional, boolean interactive) {
            this.file = file; this.side = side; this.desc = desc; this.optional = optional; this.interactive = interactive;
        }

        public boolean isCompare() { return file.startsWith("@"); }
    }

    public static List<Step> forKit(Generator.Kit k) {
        List<Step> s = new ArrayList<Step>();
        boolean dump = "dump".equals(k.method);
        if (k.srcDir) s.add(new Step("10_src_directory.sh", "SRC", dump ? "Crea cartella e directory object" : "Crea la cartella per i file DDL sul sorgente", false, false));
        if (dump) {
            s.add(new Step("20_export.sh", "SRC", "Export Data Pump (chiede la password)", false, true));
            if (k.hasExtra) s.add(new Step("25_export_extra.sh", "SRC", "Export di ruoli, profili, db link", false, true));
        }
        if (k.hasDdl) s.add(new Step("26_export_ddl.sql", "SRC", "DDL di profili, ruoli, utenti e grant dei ruoli", false, false));
        if (k.srcDir) s.add(new Step("40_copia.sh", "SRC", dump ? "Copia i dump sul target e controlla md5" : "Copia i file DDL sul target e controlla md5", false, true));
        s.add(new Step("30_tgt_directory.sh", "TGT", "Crea cartella e directory object", false, false));
        s.add(new Step("35_tgt_tablespace.sql", "TGT", "Crea i tablespace mancanti", false, false));
        s.add(new Step("38_tgt_pulizia.sql", "TGT", "Mostra gli utenti in conflitto (nessun drop)", false, false));
        if (!dump) s.add(new Step("25_tgt_dblink.sh", "TGT", "Crea il db link verso il sorgente (usa la password del sorgente)", false, true));
        if (k.hasDdl) s.add(new Step("36_tgt_ddl.sh", "TGT", "Crea profili, ruoli e utenti dal DDL (con conferma)", false, true));
        if (dump && k.hasExtra) s.add(new Step("55_import_extra.sh", "TGT", "Import di ruoli, profili, db link (con conferma)", false, true));
        s.add(new Step("50_import.sh", "TGT", "Import Data Pump (chiede la password)", false, true));
        if (k.hasDdl) s.add(new Step("56_tgt_grant_ruoli.sh", "TGT", "Grant dei ruoli custom e degli oggetti (con conferma)", false, true));
        s.add(new Step("70_post_import.sql", "TGT", "Ricompila, statistiche, invalidi rimasti", false, false));
        s.add(new Step("60_verifica_src.sql", "SRC", "Verifica sorgente: oggetti e righe per tabella", false, false));
        s.add(new Step("61_verifica_tgt.sql", "TGT", "Verifica target: oggetti e righe per tabella", false, false));
        s.add(new Step("@conta", "", "Confronta i conteggi sorgente/target", false, false));
        s.add(new Step("@invalidi", "", "Confronta gli oggetti invalidi sorgente/target (dopo la ricompilazione)", false, false));
        s.add(new Step("63_struttura_src.sql", "SRC", "Struttura sorgente (controllo profondo, non provato)", true, false));
        s.add(new Step("63_struttura_tgt.sql", "TGT", "Struttura target (controllo profondo, non provato)", true, false));
        s.add(new Step("64_hash_src.sql", "SRC", "Hash dei dati sorgente (lento, non provato)", true, false));
        s.add(new Step("64_hash_tgt.sql", "TGT", "Hash dei dati target (lento, non provato)", true, false));
        s.add(new Step("@profondo", "", "Confronta struttura e hash", true, false));
        if (k.srcDir) {
            s.add(new Step("90_pulizia_src.sh", "SRC", "Pulizia: cancella DDL (hash password) e, se vuoi, i dump (con conferma)", true, true));
            s.add(new Step("90_pulizia_tgt.sh", "TGT", "Pulizia: cancella DDL (hash password) e, se vuoi, i dump (con conferma)", true, true));
        }
        if (k.srcDir) s.add(new Step("95_rimuovi_src.sh", "SRC", "Pulizia finale: file del job, cartella dump e directory object (con conferma)", true, true));
        s.add(new Step("95_rimuovi_tgt.sh", "TGT", dump ? "Pulizia finale: file del job, cartella dump e directory object (con conferma)" : "Pulizia finale: log, cartella, directory object e db link (con conferma)", true, true));
        return s;
    }
}
