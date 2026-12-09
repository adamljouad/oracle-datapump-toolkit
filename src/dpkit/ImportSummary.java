package dpkit;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Legge l'output di expdp/impdp e lo riassume: esito del job, errori contati per codice, suggerimenti. */
public final class ImportSummary {

    public boolean jobFound;
    public boolean success;       // "successfully completed"
    public boolean fatal;         // "stopped due to fatal error"
    public int declaredErrors;    // "completed with N error(s)"
    public final Map<String, Integer> codes = new TreeMap<String, Integer>();
    public final Map<String, String> firstLine = new LinkedHashMap<String, String>();

    private static final Pattern JOB = Pattern.compile("Job \"[^\"]+\"\\.\"[^\"]+\" (successfully completed|completed with (\\d+) error\\(s\\)|stopped due to fatal error|stopped)");
    private static final Pattern CODE = Pattern.compile("\\b(ORA|IMP|EXP|UDI|LRM)-(\\d{3,5})\\b");

    private static final Map<String, String> HINTS = new LinkedHashMap<String, String>();
    static {
        HINTS.put("ORA-00959", "tablespace mancante sul target (anche TEMPORARY): crealo e rilancia l'import. Causa principale: gli altri errori a cascata (utenti, tabelle, grant) ne derivano");
        HINTS.put("ORA-31625", "lo schema non esiste sul target perche' la sua creazione e' fallita: guarda il primo errore ORA-39083 sull'utente");
        HINTS.put("ORA-01920", "utente già presente: normale se rilanci il DDL");
        HINTS.put("ORA-01921", "ruolo già presente: normale se rilanci il DDL");
        HINTS.put("ORA-02379", "profilo già presente: normale se rilanci il DDL");
        HINTS.put("ORA-01919", "il ruolo non esiste: manca il passo con i ruoli, oppure è stato droppato");
        HINTS.put("ORA-01435", "l'utente non esiste: l'import non l'ha creato, o le grant sono state lanciate prima");
        HINTS.put("ORA-00942", "tabella o vista non esistente: se sono grant, lanciale dopo l'import degli schemi");
        HINTS.put("ORA-31684", "oggetto già presente sul target: normale se rilanci l'import");
        HINTS.put("ORA-39151", "tabella già presente, saltata (TABLE_EXISTS_ACTION=skip)");
        HINTS.put("ORA-39083", "un oggetto non è stato creato: guarda l'errore che lo accompagna");
        HINTS.put("ORA-01843", "mese non valido: confronta NLS_LANGUAGE, NLS_TERRITORY e NLS_DATE_FORMAT sui due database");
        HINTS.put("ORA-00959", "tablespace mancante sul target: 35_tgt_tablespace.sql oppure REMAP_TABLESPACE");
        HINTS.put("ORA-01917", "utente o ruolo inesistente sul target: importa prima ruoli e profili (55_import_extra.sh)");
        HINTS.put("ORA-01918", "utente inesistente sul target: importa prima ruoli e profili (55_import_extra.sh)");
        HINTS.put("ORA-39112", "tipo di oggetto dipendente saltato");
        HINTS.put("ORA-39002", "operazione non valida: controlla directory object e permessi sulla cartella");
        HINTS.put("ORA-39070", "non si apre il file di log: controlla directory object e permessi");
        HINTS.put("ORA-39087", "directory object inesistente: lancia 10_src_directory.sh / 30_tgt_directory.sh");
        HINTS.put("ORA-12504", "con Easy Connect serve //host:porta/servizio");
        HINTS.put("ORA-12154", "alias non risolto: controlla tnsnames.ora o usa host:porta/servizio");
        HINTS.put("ORA-12541", "nessun listener su quell'host/porta");
        HINTS.put("ORA-12514", "il listener non conosce quel servizio: controlla il nome del servizio");
        HINTS.put("ORA-01017", "utente o password errati");
        HINTS.put("ORA-31679", "colonne LONG: il metodo network non le gestisce, usa METODO=dump");
    }

    public static ImportSummary parse(String out) {
        ImportSummary s = new ImportSummary();
        if (out == null) return s;
        // 50_import.sh e 55_import_extra.sh ristampano gli errori del log con "uniq -c": contarli due volte falserebbe i numeri
        int cut = out.indexOf("Errori nel log:");
        if (cut >= 0) out = out.substring(0, cut);
        for (String line : out.split("\n")) {
            Matcher j = JOB.matcher(line);
            if (j.find()) {
                s.jobFound = true;
                String r = j.group(1);
                if (r.startsWith("successfully")) s.success = true;
                else if (r.startsWith("completed with")) { s.success = true; s.declaredErrors += Integer.parseInt(j.group(2)); }
                else if (r.startsWith("stopped due to fatal")) s.fatal = true;
            }
            Matcher c = CODE.matcher(line);
            java.util.Set<String> seen = new java.util.HashSet<String>();
            while (c.find()) {
                String code = c.group(1) + "-" + c.group(2);
                if (!seen.add(code)) continue;
                Integer n = s.codes.get(code);
                s.codes.put(code, n == null ? 1 : n + 1);
                if (!s.firstLine.containsKey(code)) s.firstLine.put(code, line.trim().length() > 140 ? line.trim().substring(0, 140) + "..." : line.trim());
            }
        }
        return s;
    }

    public boolean hasCodes() { return !codes.isEmpty(); }

    public int totalCodes() { int t = 0; for (int v : codes.values()) t += v; return t; }

    /** Testo breve per la colonna Stato; vuoto se dall'output non si capisce. */
    public String status() {
        if (fatal) return "ERRORE FATALE";
        if (!jobFound) return hasCodes() ? "ERRORI " + totalCodes() : "";
        if (declaredErrors > 0) return "CON " + declaredErrors + (declaredErrors == 1 ? " ERRORE" : " ERRORI");
        return hasCodes() ? "OK, " + totalCodes() + " avvisi" : "OK";
    }

    public String report() {
        StringBuilder b = new StringBuilder("\n=== Riepilogo Data Pump\n");
        if (fatal) b.append("Esito: il job si è fermato per un errore fatale.\n");
        else if (!jobFound) b.append("Esito: non trovo la riga finale del job (interrotto? output tagliato?).\n");
        else if (declaredErrors > 0) b.append("Esito: completato con ").append(declaredErrors).append(declaredErrors == 1 ? " errore.\n" : " errori.\n");
        else b.append("Esito: completato senza errori dichiarati.\n");
        if (codes.isEmpty()) {
            b.append("Nessun codice ORA-/IMP-/EXP- nell'output.\n");
        } else {
            for (Map.Entry<String, Integer> e : codes.entrySet()) {
                String h = HINTS.get(e.getKey());
                b.append(String.format("  %3d x %s  %s%n", e.getValue(), e.getKey(), h != null ? h : firstLine.get(e.getKey())));
            }
        }
        return b.toString();
    }
}
