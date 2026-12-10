package dpkit;

import java.awt.GraphicsEnvironment;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/** Punto di ingresso: senza argomenti apre la finestra; con argomenti funziona da riga di comando. */
public final class Main {
    private Main() {}

    static final String VERSIONE = "3.2.5";

    public static void main(String[] a) throws Exception {
        System.setOut(new PrintStream(System.out, true, "UTF-8"));
        System.setErr(new PrintStream(System.err, true, "UTF-8"));
        if (a.length == 0) {
            if (GraphicsEnvironment.isHeadless()) {
                System.err.println("Nessun display disponibile: uso da riga di comando.");
                usage();
                System.exit(1);
            }
            Gui.start();
            return;
        }
        String cmd = a[0];
        if (cmd.equals("gui")) { Gui.start(); return; }
        if (cmd.equals("unisci") && a.length >= 3) {
            Merger.Result r = Merger.merge(Env.lines(Env.readText(Paths.get(a[1]))), Env.lines(Env.readText(Paths.get(a[2]))));
            for (String n : r.notes) System.err.println(n);
            if (a.length >= 4) Env.writeText(Paths.get(a[3]), r.config); else System.out.print(r.config);
        } else if (cmd.equals("genera") && a.length >= 2) {
            Path cfg = Paths.get(a[1]);
            Generator.Kit k = Generator.generate(a[1], Env.readText(cfg), a.length >= 3 ? a[2] : "");
            for (String w : k.warnings) System.out.println(w);
            Path dir = Generator.write(k, Paths.get("."));
            System.out.println("Kit generato in: " + dir + "/");
            for (String f : k.files.keySet()) System.out.println(f);
        } else if (cmd.equals("confronta") && a.length >= 3) {
            Compare.Report r = Compare.conta(Env.readText(Paths.get(a[1])), Env.readText(Paths.get(a[2])));
            System.out.print(r.text);
            System.exit(r.identical ? 0 : 1);
        } else {
            usage();
            System.exit(1);
        }
    }

    private static void usage() {
        System.err.println("Oracle Data Pump Toolkit " + VERSIONE);
        System.err.println("  java -jar DataPumpToolkit.jar                         apre la finestra");
        System.err.println("  java -jar DataPumpToolkit.jar unisci src.env tgt.env [config.env]");
        System.err.println("  java -jar DataPumpToolkit.jar genera config.env [cartella_kit]");
        System.err.println("  java -jar DataPumpToolkit.jar confronta conta_src.txt conta_tgt.txt");
    }
}
