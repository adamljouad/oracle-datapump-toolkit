package dpkit;

import java.util.ArrayList;
import java.util.List;

/** Legge le righe DPKIT_ prodotte da _jobs.sql: quali job Data Pump esistono e in che stato. */
public final class JobsInfo {
    public static final class DpJob {
        public final String owner, name, operation, state;
        DpJob(String o, String n, String op, String st) { owner = o; name = n; operation = op; state = st; }
        public boolean running() { return !state.equalsIgnoreCase("NOT RUNNING"); }
        public String full() { return owner + "." + name; }
        public String tool() { return operation.equalsIgnoreCase("EXPORT") ? "expdp" : "impdp"; }
        @Override public String toString() { return full() + "  (" + operation + ", " + state + ")"; }
    }

    public final List<DpJob> jobs = new ArrayList<DpJob>();
    /** true se lo script e' arrivato in fondo: senza, il risultato non e' affidabile (sqlplus fallito, nessun accesso...). */
    public boolean complete;

    private JobsInfo() {}

    public static JobsInfo parse(String out) {
        JobsInfo r = new JobsInfo();
        for (String l : Env.lines(out)) {
            l = l.trim();
            if (l.startsWith("DPKIT_JOB;")) {
                String[] p = l.split(";", -1);
                if (p.length >= 5) r.jobs.add(new DpJob(p[1].trim(), p[2].trim(), p[3].trim(), p[4].trim()));
            } else if (l.startsWith("DPKIT_FINE;")) r.complete = true;
        }
        return r;
    }

    public List<DpJob> running() { List<DpJob> l = new ArrayList<DpJob>(); for (DpJob j : jobs) if (j.running()) l.add(j); return l; }
    public List<DpJob> stopped() { List<DpJob> l = new ArrayList<DpJob>(); for (DpJob j : jobs) if (!j.running()) l.add(j); return l; }
}
