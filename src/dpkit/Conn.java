package dpkit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/** Dove sta un database: sul computer stesso (Locale) oppure su un server raggiunto via SSH. */
public final class Conn {
    public boolean ssh;
    public String host = "";
    public String user = "oracle";
    public String sid = "";
    public String home = "";
    public String pdb = "";
    public String schemi = "";   // solo sorgente: facoltativo

    public String target() { return user + "@" + host; }

    public String descrizione() { return ssh ? target() : "questo computer"; }

    /** SID e HOME possono restare vuoti: si usano quelli gia' impostati nell'ambiente (di questo computer o del profilo dell'utente sul server). */
    public boolean pronto() { return !ssh || (!host.isEmpty() && !user.isEmpty()); }

    /** ORACLE_HOME effettivo in locale: il campo, altrimenti la variabile d'ambiente. */
    public String homeEffettiva() { return !home.isEmpty() ? home : (System.getenv("ORACLE_HOME") == null ? "" : System.getenv("ORACLE_HOME")); }

    /** Righe bash che impostano l'ambiente Oracle: i campi compilati vincono, quelli vuoti lasciano l'ambiente com'e'. */
    private String envLines() {
        StringBuilder b = new StringBuilder();
        if (sid.isEmpty() || home.isEmpty()) {
            // sessione ssh non interattiva: il profilo di solito non viene letto, lo carico solo se manca qualcosa
            b.append("if [ -z \"${ORACLE_HOME:-}\" ] || [ -z \"${ORACLE_SID:-}\" ]; then for f in ~/.bash_profile ~/.profile ~/.bashrc; do [ -f \"$f\" ] && . \"$f\" >/dev/null 2>&1; done; fi\n");
        }
        if (!sid.isEmpty()) b.append("export ORACLE_SID=").append(sq(sid)).append('\n');
        if (!home.isEmpty()) b.append("export ORACLE_HOME=").append(sq(home)).append('\n');
        if (!pdb.isEmpty()) b.append("export ORACLE_PDB_SID=").append(sq(pdb)).append('\n');
        b.append("[ -n \"${ORACLE_HOME:-}\" ] && [ -n \"${ORACLE_SID:-}\" ] || { echo \"ORACLE_SID/ORACLE_HOME non impostati: compilarli nella scheda 1 oppure esportarli nell'ambiente di questo utente\"; exit 1; }\n");
        return b.toString();
    }

    public void save(Properties p, String pre) {
        p.setProperty(pre + ".ssh", String.valueOf(ssh));
        p.setProperty(pre + ".host", host);
        p.setProperty(pre + ".user", user);
        p.setProperty(pre + ".sid", sid);
        p.setProperty(pre + ".home", home);
        p.setProperty(pre + ".pdb", pdb);
        p.setProperty(pre + ".schemi", schemi);
    }

    public void load(Properties p, String pre) {
        ssh = Boolean.parseBoolean(p.getProperty(pre + ".ssh", "false"));
        host = p.getProperty(pre + ".host", "");
        user = p.getProperty(pre + ".user", "oracle");
        sid = p.getProperty(pre + ".sid", "");
        home = p.getProperty(pre + ".home", "");
        pdb = p.getProperty(pre + ".pdb", "");
        schemi = p.getProperty(pre + ".schemi", "");
    }

    /** Tolgo apici e a capo: i valori finiscono in uno script bash tra apici singoli. */
    static String sq(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    /** Script di avvio che imposta l'ambiente Oracle ed esegue un file del kit. */
    public String wrapperRun() {
        StringBuilder b = new StringBuilder();
        b.append("#!/bin/bash\n# Generato da Oracle Data Pump Toolkit: imposta l'ambiente Oracle ed esegue un passo del kit.\n");
        b.append(envLines());
        b.append("export PATH=\"${DPKIT_SHIM:+$DPKIT_SHIM:}$ORACLE_HOME/bin:$PATH\"\n");
        b.append("cd \"$(dirname \"$0\")\" || exit 1\n");
        b.append("case \"$1\" in\n");
        b.append("  *.sql) exec sqlplus / as sysdba @\"$1\" ;;\n");
        b.append("  *.sh)  exec bash \"./$1\" ;;\n");
        b.append("  *)     exec \"$@\" ;;\n");
        b.append("esac\n");
        return b.toString();
    }

    /** Script che lancia raccogli_valori.sh (sorgente o target) nella cartella dove si trova. */
    public String wrapperRaccogli(String modo) {
        StringBuilder b = new StringBuilder();
        b.append("#!/bin/bash\n");
        b.append(envLines());
        b.append("cd \"$(dirname \"$0\")\" || exit 1\n");
        b.append("exec bash ./raccogli_valori.sh ").append(modo);
        if (modo.equals("src") && !schemi.trim().isEmpty()) b.append(' ').append(sq(schemi.trim()));
        b.append('\n');
        return b.toString();
    }

    private List<String> sshOpts() {
        List<String> o = new ArrayList<String>(Arrays.asList("-o", "BatchMode=yes", "-o", "StrictHostKeyChecking=accept-new", "-o", "ConnectTimeout=10"));
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) {
            // una sola connessione riusata da tutti i passi (ssh e scp): niente handshake a ogni comando
            o.addAll(Arrays.asList("-o", "ControlMaster=auto", "-o", "ControlPersist=300", "-o", "ControlPath=/tmp/dpkit-%C"));
        }
        return o;
    }

    /** ssh con terminale forzato: serve per i prompt delle password di expdp/impdp. */
    public List<String> sshCmd(boolean tty, String remoteCommand) {
        List<String> c = new ArrayList<String>();
        c.add("ssh");
        if (tty) c.add("-tt");
        c.addAll(sshOpts());
        c.add(target());
        c.add(remoteCommand);
        return c;
    }

    public List<String> scpUp(List<String> localFiles, String remoteDir) {
        List<String> c = new ArrayList<String>();
        c.add("scp");
        c.addAll(sshOpts());
        c.addAll(localFiles);
        c.add(target() + ":" + remoteDir + "/");
        return c;
    }

    public List<String> scpDown(String remoteFile, String localDir) {
        List<String> c = new ArrayList<String>();
        c.add("scp");
        c.addAll(sshOpts());
        c.add(target() + ":" + remoteFile);
        c.add(localDir);
        return c;
    }
}
