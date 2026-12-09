package dpkit;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;

/** Log su file: tutto quello che compare nella console, con data e ora. Le password non passano di qui. */
public final class RunLog {
    private RunLog() {}

    public static synchronized void append(File f, String text) {
        if (f == null || text == null || text.isEmpty()) return;
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f, true), "UTF-8")) {
            w.write(text);
        } catch (IOException ignored) {
            // il log non deve mai bloccare il lavoro
        }
    }

    public static String stamp() { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()); }

    public static void header(File f, String what) { append(f, "\n=== " + stamp() + "  " + what + "\n"); }
}
