package dpkit;

import java.io.File;
import java.io.IOException;

/** Output di ogni passo salvato nel kit (esiti/<passo>.log), con una riga di intestazione: esito, durata, quando. Resta leggibile dopo aver chiuso il programma. */
final class StepLog {
    private StepLog() { }

    static File file(File kitDir, String step) { return new File(new File(kitDir, "esiti"), step + ".log"); }

    static void save(File kitDir, String step, String status, long secs, String out) {
        try {
            File f = file(kitDir, step);
            f.getParentFile().mkdirs();
            String o = out == null ? "" : out;
            if (o.length() > 2000000) o = o.substring(o.length() - 2000000);   // tetto: si tiene la parte finale
            Env.writeText(f.toPath(), "#META;" + System.currentTimeMillis() + ";" + secs + ";" + (status == null ? "" : status.replace(';', ',')) + "\n" + o);
        } catch (IOException ignored) { /* non bloccante */ }
    }

    /** {epochMillis, secs, status, output} oppure null. */
    static String[] load(File kitDir, String step) {
        File f = file(kitDir, step);
        if (!f.isFile()) return null;
        try {
            String t = Env.readText(f.toPath());
            if (!t.startsWith("#META;")) return new String[] {String.valueOf(f.lastModified()), "-1", "", t};
            int nl = t.indexOf('\n');
            String[] m = t.substring(0, nl < 0 ? t.length() : nl).split(";", 4);
            return new String[] {m[1], m[2], m.length > 3 ? m[3] : "", nl < 0 ? "" : t.substring(nl + 1)};
        } catch (Exception e) { return null; }
    }

    static String dur(long secs) {
        if (secs < 0) return "-";
        if (secs < 60) return secs + "s";
        return (secs / 3600 > 0 ? secs / 3600 + "h " : "") + (secs % 3600) / 60 + "m " + secs % 60 + "s";
    }
}
