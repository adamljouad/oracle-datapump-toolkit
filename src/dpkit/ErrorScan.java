package dpkit;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Estrae da un output le righe che spiegano un errore (ORA-, UDE-, UDI-, SP2-, "errore", ...). */
final class ErrorScan {
    private static final Pattern ERR = Pattern.compile(
        "(?i)(\\b(ORA|UDE|UDI|SP2|LRM|TNS|DBV|PLS|IMP|EXP)-\\d{3,5}\\b|\\berror\\b|\\berrore\\b|\\bfailed\\b|rifiutat|non riuscito|permission denied|no such file|not found|cannot|impossibile)");

    private ErrorScan() { }

    /** Righe di errore uniche, nell'ordine in cui compaiono. */
    static List<String> errors(String out) {
        Set<String> s = new LinkedHashSet<String>();
        if (out != null) for (String l : out.split("\\r?\\n")) {
            String t = l.trim();
            if (!t.isEmpty() && ERR.matcher(t).find()) s.add(t);
        }
        return new ArrayList<String>(s);
    }

    private static final Pattern STRONG = Pattern.compile("(?i)(failed|rifiutat|non riuscito|permission denied|no such file|not found|cannot |verification failed|terminato con codice [1-9])");
    private static final Pattern CODE = Pattern.compile("\\b(ORA|UDE|UDI|SP2|LRM|TNS|PLS|DBV)-\\d{3,5}\\b");
    private static final Pattern STAMP = Pattern.compile("^(\\d+\\s+)?(\\d\\d-[A-Za-z]{3}-\\d\\d\\s+)?(\\d\\d:\\d\\d:\\d\\d(\\.\\d+)?:?\\s*)?");
    /** Errori attesi o ignorabili: l'oggetto c'e' gia', avvisi di compilazione. */
    static final Set<String> BENIGN = new java.util.HashSet<String>(java.util.Arrays.asList(
        "ORA-31684", "ORA-01920", "ORA-01921", "ORA-02379", "ORA-00955", "ORA-39151", "ORA-39111", "ORA-39082", "ORA-01430", "ORA-02260"));
    /** Errori a cascata: conseguenza di un altro oggetto non creato (la causa e' altrove). */
    static final Set<String> CASCADE = new java.util.HashSet<String>(java.util.Arrays.asList(
        "ORA-39112", "ORA-31625", "ORA-01917", "ORA-01918", "ORA-01435", "ORA-39083", "ORA-00942", "ORA-01919"));

    /** Riepilogo: errori da controllare (cause), a cascata e attesi, con quante volte compaiono. */
    static String classify(String out) {
        java.util.Map<String, Integer> real = new java.util.LinkedHashMap<String, Integer>(), casc = new java.util.LinkedHashMap<String, Integer>(), ben = new java.util.LinkedHashMap<String, Integer>();
        java.util.Map<String, String> sample = new java.util.HashMap<String, String>();
        Set<String> seen = new java.util.HashSet<String>();
        for (String line : errors(out)) {
            String n = STAMP.matcher(line).replaceFirst("").trim();
            if (!seen.add(n)) continue;                          // il log Data Pump ripete le righe in coda: si conta una volta
            java.util.regex.Matcher m = CODE.matcher(n);
            String code;
            if (m.find()) code = m.group();
            else if (STRONG.matcher(n).find()) code = "(senza codice)";
            else continue;                                       // riga di codice o testo che contiene solo la parola "error": non e' un errore
            java.util.Map<String, Integer> t = BENIGN.contains(code) ? ben : CASCADE.contains(code) ? casc : real;
            t.put(code, t.containsKey(code) ? t.get(code) + 1 : 1);
            if (!sample.containsKey(code)) sample.put(code, n.length() > 110 ? n.substring(0, 110) + "..." : n);
        }
        StringBuilder b = new StringBuilder();
        int r = 0, c = 0, e = 0;
        for (int v : real.values()) r += v; for (int v : casc.values()) c += v; for (int v : ben.values()) e += v;
        b.append("RIEPILOGO: ").append(r).append(" da controllare, ").append(c).append(" a cascata, ").append(e).append(" attesi/ignorabili\n");
        if (r > 0) { b.append("  DA CONTROLLARE (probabili cause):\n"); for (java.util.Map.Entry<String, Integer> x : real.entrySet()) b.append("    ").append(x.getValue()).append("x  ").append(sample.get(x.getKey())).append('\n'); }
        if (c > 0) { b.append("  A CASCATA (conseguenza di altro, di solito spariscono sistemando le cause):\n"); for (java.util.Map.Entry<String, Integer> x : casc.entrySet()) b.append("    ").append(x.getValue()).append("x  ").append(x.getKey()).append('\n'); }
        if (e > 0) { b.append("  ATTESI/IGNORABILI:\n"); for (java.util.Map.Entry<String, Integer> x : ben.entrySet()) b.append("    ").append(x.getValue()).append("x  ").append(x.getKey()).append('\n'); }
        return b.toString();
    }

    /** Ultime n righe non vuote dell'output. */
    static String tail(String out, int n) {
        if (out == null) return "";
        String[] a = out.split("\\r?\\n");
        List<String> l = new ArrayList<String>();
        for (int i = a.length - 1; i >= 0 && l.size() < n; i--) if (!a[i].trim().isEmpty()) l.add(0, a[i]);
        return String.join("\n", l);
    }
}
