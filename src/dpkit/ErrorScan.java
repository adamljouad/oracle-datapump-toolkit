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

    /** Ultime n righe non vuote dell'output. */
    static String tail(String out, int n) {
        if (out == null) return "";
        String[] a = out.split("\\r?\\n");
        List<String> l = new ArrayList<String>();
        for (int i = a.length - 1; i >= 0 && l.size() < n; i--) if (!a[i].trim().isEmpty()) l.add(0, a[i]);
        return String.join("\n", l);
    }
}
