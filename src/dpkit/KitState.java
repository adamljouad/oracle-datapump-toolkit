package dpkit;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stato di un kit su disco: esito dei passi (stato_passi.txt) e passi in background (bg_state.txt). Permette di richiudere e riaprire il programma. */
final class KitState {
    final File dir;
    KitState(File dir) { this.dir = dir; }

    File statusFile() { return new File(dir, "stato_passi.txt"); }

    /** nome script -> ultimo stato noto. */
    Map<String, String> load() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        File f = statusFile();
        if (!f.isFile()) return m;
        try {
            for (String l : Env.lines(Env.readText(f.toPath()))) {
                int i = l.indexOf(';');
                if (i > 0) m.put(l.substring(0, i), l.substring(i + 1).trim());
            }
        } catch (IOException ignored) { /* stato non leggibile: si riparte vuoti */ }
        return m;
    }

    synchronized void put(String step, String status) {
        Map<String, String> m = load();
        if (status == null || status.isEmpty()) m.remove(step); else m.put(step, status);
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) b.append(e.getKey()).append(';').append(e.getValue().replace('\n', ' ')).append('\n');
        try { Env.writeText(statusFile().toPath(), b.toString()); } catch (IOException ignored) { /* non bloccante */ }
    }

    /** Riassunto per l'elenco dei lavori: "3 OK, 1 errore, in background". */
    String summary(int totalSteps) {
        int ok = 0, err = 0; boolean bg = false;
        for (String v : load().values()) {
            if (v.startsWith("ERRORE") || v.startsWith("DIFFERENZE")) err++;
            else if (v.startsWith("OK") || v.equals("IDENTICO")) ok++;
            else if (v.contains("background")) bg = true;
        }
        List<String> p = new ArrayList<String>();
        p.add(ok + (totalSteps > 0 ? "/" + totalSteps : "") + " passi OK");
        if (err > 0) p.add(err + " con errori");
        if (bg) p.add("IN BACKGROUND");
        return String.join(", ", p);
    }
}
