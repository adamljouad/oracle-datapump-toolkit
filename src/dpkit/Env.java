package dpkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lettura/scrittura di file di testo e dei file NOME=valore. Solo Java 8. */
public final class Env {
    private Env() {}

    public static String readText(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    public static void writeText(Path p, String text) throws IOException {
        if (p.getParent() != null) Files.createDirectories(p.getParent());
        Files.write(p, text.getBytes(StandardCharsets.UTF_8));
    }

    /** Testo di una risorsa dentro il jar (percorso assoluto, es. "/tpl/20_export.sh"). */
    public static String resource(String name) {
        try (InputStream in = Env.class.getResourceAsStream(name)) {
            if (in == null) throw new IllegalStateException("Risorsa mancante nel jar: " + name);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static List<String> lines(String text) {
        List<String> r = new ArrayList<String>();
        for (String l : text.split("\n", -1)) {
            if (l.endsWith("\r")) l = l.substring(0, l.length() - 1);
            r.add(l);
        }
        return r;
    }

    /** Come "grep ^KEY= | head -1 | cut -d= -f2-" : primo valore, senza togliere virgolette. */
    public static String get(List<String> lines, String key) {
        String pre = key + "=";
        for (String l : lines) if (l.startsWith(pre)) return l.substring(pre.length());
        return "";
    }

    /** Legge un config.env come fa genera_kit.sh: ignora commenti, toglie un paio di virgolette. */
    public static Map<String, String> parseConfig(String text) {
        Map<String, String> c = new LinkedHashMap<String, String>();
        for (String line : lines(text)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            int i = line.indexOf('=');
            if (i < 0) continue;
            String k = line.substring(0, i);
            if (!k.matches("[A-Z0-9_]+")) continue;
            String v = line.substring(i + 1);
            if (v.endsWith("\"")) v = v.substring(0, v.length() - 1);
            if (v.startsWith("\"")) v = v.substring(1);
            c.put(k, v);
        }
        return c;
    }

    public static int toInt(String s, int dflt) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return dflt; }
    }
}
