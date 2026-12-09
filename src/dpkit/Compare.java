package dpkit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Confronti di conteggi, struttura e hash: porting di 62_confronta.sh e 65_confronta_profondo.sh. */
public final class Compare {
    private Compare() {}

    public static final class Report {
        public boolean identical;
        public boolean missing;
        public String text;
    }

    private static Map<String, Integer> multiset(String text) {
        Map<String, Integer> m = new TreeMap<String, Integer>();
        for (String l : Env.lines(text)) {
            if (l.trim().isEmpty()) continue;
            Integer c = m.get(l);
            m.put(l, c == null ? 1 : c + 1);
        }
        return m;
    }

    private static int total(Map<String, Integer> m) {
        int t = 0;
        for (int v : m.values()) t += v;
        return t;
    }

    /** Righe solo nel primo insieme (con molteplicità). */
    private static List<String> minus(Map<String, Integer> a, Map<String, Integer> b) {
        List<String> r = new ArrayList<String>();
        for (Map.Entry<String, Integer> e : a.entrySet()) {
            int d = e.getValue() - (b.containsKey(e.getKey()) ? b.get(e.getKey()) : 0);
            for (int i = 0; i < d; i++) r.add(e.getKey());
        }
        return r;
    }

    /** Conteggi righe per tabella (conta_src.txt / conta_tgt.txt). */
    public static Report conta(String src, String tgt) {
        Map<String, Integer> a = multiset(src), b = multiset(tgt);
        List<String> onlyS = minus(a, b), onlyT = minus(b, a);
        Report r = new Report();
        StringBuilder sb = new StringBuilder();
        if (onlyS.isEmpty() && onlyT.isEmpty()) {
            r.identical = true;
            sb.append("Conteggi identici (").append(total(a)).append(" tabelle).\n");
        } else {
            sb.append("Ci sono differenze (< solo sorgente, > solo target):\n");
            for (String s : onlyS) sb.append("< ").append(s).append('\n');
            for (String s : onlyT) sb.append("> ").append(s).append('\n');
        }
        r.text = sb.toString();
        return r;
    }

    private static String category(String line) {
        int i = line.indexOf(';');
        return i < 0 ? line : line.substring(0, i);
    }

    /** Struttura o hash: stesso criterio di 65_confronta_profondo.sh. */
    public static Report profondo(String nome, String src, String tgt) {
        Map<String, Integer> a = multiset(src), b = multiset(tgt);
        List<String> onlyS = minus(a, b), onlyT = minus(b, a);
        Report r = new Report();
        StringBuilder sb = new StringBuilder();
        sb.append("=== ").append(nome).append(": ").append(total(a)).append(" righe sorgente, ").append(total(b)).append(" righe target\n");
        if (onlyS.isEmpty() && onlyT.isEmpty()) {
            r.identical = true;
            sb.append("IDENTICO\n");
        } else {
            sb.append("DIFFERENZE per categoria (< solo sorgente, > solo target):\n");
            Map<String, Integer> cat = new TreeMap<String, Integer>();
            for (String s : onlyS) inc(cat, "< " + category(s));
            for (String s : onlyT) inc(cat, "> " + category(s));
            for (Map.Entry<String, Integer> e : cat.entrySet())
                sb.append(String.format("%7d %s%n", e.getValue(), e.getKey()));
            sb.append("--- dettaglio (prime 40 righe):\n");
            int n = 0;
            for (String s : onlyS) { if (n++ >= 40) break; sb.append("< ").append(s).append('\n'); }
            for (String s : onlyT) { if (n++ >= 40) break; sb.append("> ").append(s).append('\n'); }
        }
        r.text = sb.toString();
        return r;
    }

    private static void inc(Map<String, Integer> m, String k) {
        Integer c = m.get(k);
        m.put(k, c == null ? 1 : c + 1);
    }

    /** Invalidi: interessano quelli invalidi sul target ma validi sul sorgente (nuovi problemi). identical = nessun nuovo invalido. */
    public static Report invalidi(String src, String tgt) {
        Map<String, Integer> a = multiset(src), b = multiset(tgt);
        List<String> nuovi = minus(b, a), solo = minus(a, b);
        int ambo = total(b) - nuovi.size();
        Report r = new Report();
        StringBuilder sb = new StringBuilder();
        sb.append("=== Oggetti invalidi: ").append(total(a)).append(" sul sorgente, ").append(total(b)).append(" sul target (dopo la ricompilazione)\n");
        if (nuovi.isEmpty()) {
            r.identical = true;
            sb.append(total(b) == 0 ? "Nessun invalido sul target.\n" : "Nessun invalido nuovo: i " + total(b) + " invalidi sul target lo sono anche sul sorgente (da sistemare a parte).\n");
        } else {
            sb.append("NUOVI sul target (validi sul sorgente): ").append(nuovi.size()).append(" - da controllare (grant mancanti, db link, dipendenze da altri schemi)\n");
            int n = 0;
            for (String s : nuovi) { if (n++ >= 60) { sb.append("  ... altri ").append(nuovi.size() - 60).append('\n'); break; } sb.append("> ").append(s).append('\n'); }
            if (ambo > 0) sb.append("Invalidi anche sul sorgente (attesi): ").append(ambo).append('\n');
        }
        if (!solo.isEmpty()) sb.append("Invalidi solo sul sorgente (sul target risultano validi): ").append(solo.size()).append('\n');
        r.text = sb.toString();
        return r;
    }
}
