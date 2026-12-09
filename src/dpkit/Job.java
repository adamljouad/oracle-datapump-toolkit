package dpkit;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Un processo esterno (ssh, scp, bash, sqlplus...) con l'output letto a pezzi,
 * così si vedono anche i prompt senza "a capo" (Password:) e si può rispondere.
 */
public final class Job {

    public interface Listener {
        /** Testo ricevuto (già pulito da \r e sequenze ANSI). */
        void text(String s);
        /** Il programma sta chiedendo qualcosa: kind = "password", "conferma" oppure "datapump" (Import>/Export> dopo un attach). */
        void prompt(String kind, String line);
        /** Processo terminato. */
        void done(int code);
    }

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007]*\u0007|\u001B[()][0-9A-B]");

    private final Process proc;
    private final Listener listener;
    private final StringBuilder line = new StringBuilder();
    private boolean promptPending;
    private volatile int exit = Integer.MIN_VALUE;
    private final Thread reader;

    private Job(Process p, Listener l) {
        this.proc = p;
        this.listener = l;
        this.reader = new Thread(new Runnable() { public void run() { pump(); } }, "job-reader");
        this.reader.setDaemon(true);
        this.reader.start();
    }

    public static Job start(List<String> cmd, Map<String, String> env, File cwd, Listener l) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (cwd != null) pb.directory(cwd);
        if (env != null) pb.environment().putAll(env);
        pb.redirectErrorStream(true);
        return new Job(pb.start(), l);
    }

    private void pump() {
        try {
            InputStream in = proc.getInputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                String s = new String(buf, 0, n, StandardCharsets.UTF_8);
                s = ANSI.matcher(s).replaceAll("").replace("\r", "");
                if (s.isEmpty()) continue;
                listener.text(s);
                String pk = null, pl = null;
                synchronized (this) {
                    int nl = s.lastIndexOf('\n');
                    if (nl >= 0) { line.setLength(0); line.append(s.substring(nl + 1)); promptPending = false; }
                    else line.append(s);
                    if (!promptPending) {
                        String kind = detect(line.toString());
                        if (kind != null) { promptPending = true; pk = kind; pl = line.toString(); }
                    }
                }
                if (pk != null) listener.prompt(pk, pl);   // fuori dal lock: la risposta può richiedere tempo
            }
        } catch (IOException ignored) {
            // processo chiuso
        } finally {
            try { exit = proc.waitFor(); } catch (InterruptedException e) { exit = -1; }
            listener.done(exit);
        }
    }

    static String detect(String tail) {
        String t = tail.trim().toLowerCase();
        if (t.isEmpty()) return null;
        if (t.endsWith("import>") || t.endsWith("export>")) return "datapump";
        if ((t.contains("password") || t.contains("passphrase")) && t.endsWith(":")) return "password";
        if (t.endsWith("[s/n]") || t.endsWith("[y/n]") || t.endsWith("(yes/no)?") || t.endsWith("(yes/no/[fingerprint])?")) return "conferma";
        return null;
    }

    /** Invia una riga al processo (password o risposta). Non viene mai scritta nei log. */
    public synchronized void send(String s) {
        try {
            OutputStream o = proc.getOutputStream();
            o.write((s + "\n").getBytes(StandardCharsets.UTF_8));
            o.flush();
        } catch (IOException ignored) {
            // il processo è già finito
        }
        promptPending = false;
        line.setLength(0);
    }

    public void kill() { proc.destroy(); }

    public boolean alive() { return proc.isAlive(); }

    public int waitFor() throws InterruptedException {
        proc.waitFor();
        reader.join(3000);
        return exit == Integer.MIN_VALUE ? proc.exitValue() : exit;
    }
}
