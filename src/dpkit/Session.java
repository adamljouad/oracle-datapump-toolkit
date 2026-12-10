package dpkit;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * Esegue i passi del kit sul computer locale o su un server via SSH.
 * Tutti i metodi sono bloccanti: la finestra li chiama da un thread di lavoro.
 */
public final class Session {

    public interface UI {
        void log(String s);
        /** Chiede una risposta (password o conferma). Restituisce null se l'utente annulla. */
        String ask(String kind, String line);
    }

    private final UI ui;
    private volatile Job current;
    private volatile boolean cancelled;

    public Session(UI ui) { this.ui = ui; }

    public void cancel() {
        cancelled = true;
        Job j = current;
        if (j != null) j.kill();
    }

    public void reset() { cancelled = false; }

    /** Invia testo al processo in corso (risposta digitata a mano nella console). */
    public boolean send(String text) {
        Job j = current;
        if (j == null || !j.alive()) return false;
        j.send(text);
        return true;
    }

    public boolean isCancelled() { return cancelled; }

    // ------------------------------------------------------------------ esecuzione di un comando

    public static boolean haveScript() {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String d : path.split(File.pathSeparator)) if (new File(d, "script").canExecute()) return true;
        return false;
    }

    public static boolean isWindows() { return System.getProperty("os.name", "").toLowerCase().contains("win"); }

    /** Lancia un comando, mostra l'output, risponde ai prompt tramite la UI. Restituisce il codice di uscita. */
    public int run(List<String> cmd, File cwd) { return run(cmd, cwd, null); }

    /** Come run, ma invia subito una riga allo stdin del processo (la password, che quindi non passa da nessun prompt). */
    public int run(List<String> cmd, File cwd, String firstInput) {
        if (cancelled) return -1;
        final Job[] holder = new Job[1];
        final CountDownLatch ready = new CountDownLatch(1);
        Job.Listener l = new Job.Listener() {
            public void text(String s) { ui.log(s); }
            public void prompt(String kind, String line) {
                try { ready.await(); } catch (InterruptedException e) { return; }
                String ans = ui.ask(kind, line);
                if (ans == null) holder[0].kill(); else holder[0].send(ans);
            }
            public void done(int code) { }
        };
        try {
            Job j = Job.start(cmd, null, cwd, l);
            holder[0] = j;
            current = j;
            ready.countDown();
            if (firstInput != null) j.send(firstInput);
            int code = j.waitFor();
            current = null;
            return code;
        } catch (IOException e) {
            ui.log("Impossibile lanciare '" + cmd.get(0) + "': " + e.getMessage() + "\n");
            if (cmd.get(0).equals("ssh") || cmd.get(0).equals("scp"))
                ui.log("Serve il client OpenSSH (ssh e scp) nel PATH. Su Windows 10/11: Impostazioni > App > Funzionalita' facoltative > Client OpenSSH.\n");
            return -2;
        } catch (InterruptedException e) {
            return -1;
        }
    }

    private static String sq(String s) { return Conn.sq(s); }

    // ------------------------------------------------------------------ comandi per i passi

    private static String wrapperName(String side) { return "_run_" + side.toLowerCase() + ".sh"; }

    /** Comando completo per eseguire un file del kit sul server indicato. */
    public static List<String> stepCommand(Conn c, String side, File kitDir, String kitName, String file) {
        if (c.ssh) return c.sshCmd(true, "bash " + kitName + "/" + wrapperName(side) + " " + file);
        File w = new File(kitDir, wrapperName(side)).getAbsoluteFile();
        if (haveScript())
            return new ArrayList<String>(Arrays.asList("script", "-qefc", "bash " + sq(w.getPath()) + " " + sq(file), "/dev/null"));
        return new ArrayList<String>(Arrays.asList("bash", w.getPath(), file));
    }

    /** Script di sola lettura che elenca i job Data Pump e il loro avanzamento. Le righe DPKIT_ sono per il programma. */
    static final String JOBS_SQL =
        "set pagesize 200 linesize 180 feedback off trimspool on verify off\n"
      + "col owner_name format a14\ncol job_name format a30\ncol operation format a10\ncol job_mode format a10\ncol state format a14\n"
      + "col opname format a30\ncol target_desc format a22\n"
      + "prompt === Job Data Pump presenti nel database\n"
      + "select owner_name, job_name, operation, job_mode, state, degree, attached_sessions from dba_datapump_jobs order by owner_name, job_name;\n"
      + "prompt === Avanzamento dei job in corso\n"
      + "select opname, target_desc, sofar, totalwork, round(100*sofar/totalwork) pct, time_remaining restano_s from v$session_longops "
      + "where totalwork > 0 and sofar < totalwork and opname in (select job_name from dba_datapump_jobs);\n"
      + "set heading off\n"
      + "select 'DPKIT_JOB;'||owner_name||';'||job_name||';'||operation||';'||state from dba_datapump_jobs;\n"
      + "select 'DPKIT_FINE;'||count(*) from dual;\n"
      + "exit\n";

    /**
     * Lancia un passo staccato dal terminale: sopravvive alla chiusura della finestra e alla caduta della connessione.
     * La password arriva dallo stdin (una riga) e passa da una fifo: non finisce mai su disco ne' tra gli argomenti.
     */
    static String bgScript() {
        String t = Env.resource("/bg.sh");
        return t.endsWith("\n") ? t : t + "\n";
    }

    static String pipeScript() {
        String t = Env.resource("/pipe.sh");
        return t.endsWith("\n") ? t : t + "\n";
    }

    /** Orchestratore sul server sorgente (start/poll/stop). Per start la password sorgente e target vanno allo stdin, una per riga. */
    public static List<String> pipeCommand(Conn c, File kitDir, String kitName, List<String> args) {
        if (c.ssh) {
            StringBuilder a = new StringBuilder();
            for (String x : args) a.append(' ').append(sq(x));
            return c.sshCmd(false, "bash " + kitName + "/_pipe.sh" + a);
        }
        List<String> l = new ArrayList<String>(Arrays.asList("bash", new File(kitDir, "_pipe.sh").getAbsolutePath()));
        l.addAll(args);
        return l;
    }

    static String pwScript() {
        String t = Env.resource("/pw.sh");
        return t.endsWith("\n") ? t : t + "\n";
    }

    /** Passo con password nota: nessun prompt, la password va allo stdin (una riga). */
    public static List<String> pwCommand(Conn c, String side, File kitDir, String kitName, String step) {
        if (c.ssh) return c.sshCmd(false, "bash " + kitName + "/_pw.sh " + wrapperName(side) + " " + sq(step));
        return new ArrayList<String>(Arrays.asList("bash", new File(kitDir, "_pw.sh").getAbsolutePath(), wrapperName(side), step));
    }

    public static List<String> bgCommand(Conn c, String side, File kitDir, String kitName, String step) {
        if (c.ssh) return c.sshCmd(false, "bash " + kitName + "/_bg.sh " + wrapperName(side) + " " + sq(step));
        return new ArrayList<String>(Arrays.asList("bash", new File(kitDir, "_bg.sh").getAbsolutePath(), wrapperName(side), step));
    }

    /** Legge il log del passo in background dal byte offset in poi; l'ultima riga e' DPKIT_BG;stato;dimensione (stato = run oppure il codice di uscita). */
    public static List<String> pollCommand(Conn c, File kitDir, String kitName, String step, long offset) {
        String b = step.contains(".") ? step.substring(0, step.lastIndexOf('.')) : step;
        String dir = c.ssh ? kitName : kitDir.getAbsolutePath();
        String script = "cd " + sq(dir) + " 2>/dev/null || { echo 'DPKIT_BG;nokit;0'; exit 0; }; "
            + "L=log_bg_" + b + ".txt; D=bg_" + b + ".done; S=$(wc -c < \"$L\" 2>/dev/null || echo 0); "
            + "[ \"$S\" -gt " + offset + " ] && head -c \"$S\" \"$L\" | tail -c +" + (offset + 1) + "; "
            + "echo; if [ -f \"$D\" ]; then echo \"DPKIT_BG;$(cat \"$D\");$S\"; else echo \"DPKIT_BG;run;$S\"; fi";
        if (c.ssh) return c.sshCmd(false, script);
        return new ArrayList<String>(Arrays.asList("bash", "-c", script));
    }

    /** Esegue un comando senza mostrarne l'output e lo restituisce; l'eventuale input va allo stdin. rc[0] = codice di uscita. */
    public String capture(List<String> cmd, File cwd, String input, int[] rc) {
        final StringBuilder sb = new StringBuilder();
        try {
            Job j = Job.start(cmd, null, cwd, new Job.Listener() {
                public void text(String t) { synchronized (sb) { sb.append(t); } }
                public void prompt(String kind, String line) { }
                public void done(int code) { }
            });
            current = j;
            if (input != null) j.send(input);
            rc[0] = j.waitFor();
            current = null;
        } catch (IOException e) {
            sb.append("Impossibile lanciare '").append(cmd.get(0)).append("': ").append(e.getMessage()).append('\n');
            rc[0] = -2;
        } catch (InterruptedException e) {
            rc[0] = -1;
        }
        synchronized (sb) { return sb.toString(); }
    }

    /** Comando per lanciare un programma qualsiasi (es. impdp ... attach=) con l'ambiente Oracle del lato indicato. */
    public static List<String> rawCommand(Conn c, String side, File kitDir, String kitName, List<String> args) {
        StringBuilder a = new StringBuilder();
        for (String x : args) a.append(' ').append(sq(x));
        if (c.ssh) return c.sshCmd(true, "bash " + kitName + "/" + wrapperName(side) + a);
        File w = new File(kitDir, wrapperName(side)).getAbsoluteFile();
        if (haveScript())
            return new ArrayList<String>(Arrays.asList("script", "-qefc", "bash " + sq(w.getPath()) + a, "/dev/null"));
        List<String> l = new ArrayList<String>(Arrays.asList("bash", w.getPath()));
        l.addAll(args);
        return l;
    }

    /** Scrive i wrapper e, se serve, copia il kit sul server. */
    public boolean prepare(Conn c, String side, File kitDir, String kitName) {
        try {
            File w = new File(kitDir, wrapperName(side));
            Env.writeText(w.toPath(), c.wrapperRun());
            Env.writeText(new File(kitDir, "_jobs.sql").toPath(), JOBS_SQL);
            File bg = new File(kitDir, "_bg.sh");
            Env.writeText(bg.toPath(), bgScript());
            File pw = new File(kitDir, "_pw.sh");
            Env.writeText(pw.toPath(), pwScript());
            pw.setExecutable(true, false);
            File pipe = new File(kitDir, "_pipe.sh");
            Env.writeText(pipe.toPath(), pipeScript());
            pipe.setExecutable(true, false);
            bg.setExecutable(true, false);
            w.setExecutable(true, false);
        } catch (IOException e) {
            ui.log("Non riesco a scrivere lo script di avvio: " + e.getMessage() + "\n");
            return false;
        }
        if (!c.ssh) return true;
        ui.log("Copio il kit su " + c.target() + ":" + kitName + " ...\n");
        if (run(c.sshCmd(false, "mkdir -p " + kitName), null) != 0) return false;
        List<String> files = new ArrayList<String>();
        File[] all = kitDir.listFiles();
        if (all != null) for (File f : all) {
            String n = f.getName();
            if (!f.isFile()) continue;
            if (n.startsWith("conta_") || n.startsWith("invalidi_") || n.startsWith("struttura_") || n.startsWith("hash_") || n.startsWith("log_") || n.startsWith("bg_")
                || n.equals("stato_passi.txt") || n.equals("pipe_attivo.txt") || n.startsWith("pipe.")) continue;   // risultati, log e stato, non script
            if (n.startsWith("_run_") && !n.equals(wrapperName(side))) continue;
            files.add(f.getName());     // solo nomi: scp lanciato dalla cartella del kit (niente "C:\..." che scp scambia per un host)
        }
        // si copia in una cartella d'appoggio e poi si sposta: un passo in background sta eseguendo i vecchi file, e sovrascriverli a meta' lo romperebbe
        if (run(c.sshCmd(false, "mkdir -p " + kitName + "/.upd"), null) != 0) return false;
        if (run(c.scpUp(files, kitName + "/.upd"), kitDir) != 0) return false;
        return run(c.sshCmd(false, "cd " + kitName + " && mv -f .upd/* . && chmod +x *.sh"), null) == 0;
    }

    public int runStep(Conn c, String side, File kitDir, String kitName, String file) {
        return run(stepCommand(c, side, kitDir, kitName, file), kitDir);
    }

    /** Porta un file prodotto sul server (es. conta_src.txt) nella cartella locale del kit. */
    public boolean fetch(Conn c, File kitDir, String kitName, String file) {
        if (!c.ssh) return new File(kitDir, file).isFile();
        return run(c.scpDown(kitName + "/" + file, "."), kitDir) == 0;
    }

    /** Prova la connessione. */
    public boolean check(Conn c) {
        if (!c.ssh) {
            if (isWindows()) { ui.log("Modo 'questo computer' richiede Linux con Oracle: su Windows usare SSH.\n"); return false; }
            File sq = new File(c.homeEffettiva(), "bin/sqlplus");
            ui.log(sq.canExecute() ? "OK: trovato " + sq + (c.home.isEmpty() ? " (ORACLE_HOME preso dall'ambiente)" : "") + "\n" : "ATTENZIONE: " + sq + " non trovato (ORACLE_HOME vuoto o errato: compilalo o esportalo prima di aprire il programma)\n");
            return sq.canExecute();
        }
        String chk = c.home.isEmpty()
            ? "echo connessione-ok; hostname; for f in ~/.bash_profile ~/.profile ~/.bashrc; do [ -f \"$f\" ] && . \"$f\" >/dev/null 2>&1; done; echo \"ORACLE_HOME=$ORACLE_HOME ORACLE_SID=$ORACLE_SID\"; ls \"$ORACLE_HOME/bin/sqlplus\""
            : "echo connessione-ok; hostname; ls " + sq(c.home + "/bin/sqlplus");
        int rc = run(c.sshCmd(false, chk), null);
        return rc == 0;
    }

    /** Lancia raccogli_valori.sh (src o tgt) e porta i file nella cartella di lavoro. */
    public boolean collect(Conn c, String modo, File workDir) {
        try {
            Env.writeText(new File(workDir, "raccogli_valori.sh").toPath(), Env.resource("/raccogli_valori.sh"));
            File w = new File(workDir, "_raccogli_" + modo + ".sh");
            Env.writeText(w.toPath(), c.wrapperRaccogli(modo));
        } catch (IOException e) {
            ui.log("Errore di scrittura: " + e.getMessage() + "\n");
            return false;
        }
        if (!c.ssh) {
            return run(new ArrayList<String>(Arrays.asList("bash", new File(workDir, "_raccogli_" + modo + ".sh").getAbsolutePath())), workDir) == 0;
        }
        String rd = "dpkit_raccolta";
        if (run(c.sshCmd(false, "mkdir -p " + rd), null) != 0) return false;
        if (run(c.scpUp(Arrays.asList("raccogli_valori.sh", "_raccogli_" + modo + ".sh"), rd), workDir) != 0) return false;
        if (run(c.sshCmd(true, "bash " + rd + "/_raccogli_" + modo + ".sh"), workDir) != 0) return false;
        boolean ok = run(c.scpDown(rd + "/valori_" + modo + ".env", "."), workDir) == 0;
        run(c.scpDown(rd + "/report_" + modo + ".txt", "."), workDir);
        return ok;
    }
}
