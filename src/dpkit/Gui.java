package dpkit;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** La finestra: 1 Raccogli, 2 Configura, 3 Esegui, con una console comune in basso. */
final class Gui {
    private Gui() {}

    static void start() {
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                setLaf();
                final JFrame f = new JFrame("Oracle Data Pump Toolkit " + Main.VERSIONE);
                final App app = new App(f);
                f.setContentPane(app.root);
                f.setSize(1320, 880);
                f.setMinimumSize(new Dimension(1100, 700));
                f.setLocationRelativeTo(null);
                f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                f.addWindowListener(new java.awt.event.WindowAdapter() {
                    public void windowClosing(java.awt.event.WindowEvent e) { app.saveSettings(); }
                });
                f.setVisible(true);
                if (!new File(System.getProperty("user.home"), ".dpkit_guida_vista").exists())
                    SwingUtilities.invokeLater(new Runnable() { public void run() { app.showGuide(true); } });
            }
        });
    }

    /** Solo per le prove senza schermo: costruisce il contenuto senza aprire la finestra. */
    static JComponent buildForTest(File workDir, int tab, boolean merge, boolean generate) {
        App a = new App(null, workDir);
        if (merge) a.doMerge();
        if (generate) a.doGenerate();
        a.tabs.setSelectedIndex(tab + 1);
        return a.root;
    }

    static void setLaf() { Theme.install(); }

    // ====================================================================== campi del config

    private static final class Def {
        final String key, label, hint, dflt;
        final String[] options;
        Def(String key, String label, String hint, String dflt, String... options) {
            this.key = key; this.label = label; this.hint = hint; this.dflt = dflt; this.options = options;
        }
    }

    private static final Object[][] SECTIONS = {
        {"Essenziale", new Def[] {
            new Def("APP_SCHEMA", "Schemi da migrare", "I nomi degli schemi (gli utenti proprietari delle tabelle) separati da virgola, per esempio HR,SALES. Con 'Raccogli' si compilano da soli.", ""),
            new Def("METODO", "Come migrare", "Con file dump: esporta in file, li copia sul server di destinazione e li importa (adatto a database grandi). Diretto via db link: importa leggendo direttamente dal sorgente, senza file (adatto a database piccoli o medi).", "dump", "dump", "network"),
            new Def("PARALLEL", "Velocita' (parallelismo)", "Quanti processi lavorano insieme. Un numero (2, 4...) oppure auto = in base alle CPU del server, massimo 8. In dubbio lascia il valore proposto.", "2"),
            new Def("DUMP_FILE", "Nome del lavoro", "Serve a dare un nome ai file e al log. Vuoto = automatico (schema + data di oggi).", ""),
        }},
        {"Connessioni", new Def[] {
            new Def("SRC_TNS", "Database sorgente", "Come ci si collega al database di partenza: host:porta/servizio (per esempio 192.168.1.10:1521/orcl) oppure un alias di tnsnames.ora. Per un PDB serve il servizio del PDB, non quello del CDB.", ""),
            new Def("TGT_TNS", "Database target", "Come ci si collega al database di destinazione, nello stesso formato. Deve funzionare dal server su cui gira l'import.", ""),
            new Def("TGT_HOST", "Server target (IP)", "L'IP del server di destinazione, raggiungibile dal sorgente (non 10.0.2.15 se la scheda di VirtualBox e' NAT). Serve per copiare i file.", ""),
        }},
        {"Tablespace sul target", new Def[] {
            new Def("TS_LIST", "Tablespace da creare", "NOME:MB, separati da virgola (i temporanei NOME:MB:T). Con 'Raccogli' si compila da solo. Vuoto = nessun tablespace da creare.", ""),
            new Def("TGT_DF_DIR", "Dove creare i datafile", "Vuoto = Oracle sceglie da solo (OMF). Con ASM senza OMF scrivi +NOMEDISKGROUP.", ""),
        }},
        {"Cosa portare", new Def[] {
            new Def("CONTENT", "Dati e struttura", "all = dati e struttura; metadata_only = solo la struttura (senza righe); data_only = solo i dati.", "all", "all", "metadata_only", "data_only"),
            new Def("TABLE_EXISTS_ACTION", "Se la tabella esiste gia' sul target", "skip = la salta (non tocca niente); append = aggiunge le righe; truncate = svuota e ricarica; replace = la ricrea.", "skip", "skip", "append", "truncate", "replace"),
            new Def("INCLUDE_DDL", "Utenti, ruoli, profili e grant", "yes = ricrea sul target gli utenti (con password e quote), i ruoli custom, i profili e i grant, anche quelli ricevuti su oggetti di altri schemi. Consigliato.", "yes", "yes", "no"),
            new Def("ROLES_SCOPE", "Quali ruoli portare", "utenti = i ruoli assegnati agli utenti degli schemi (e i ruoli contenuti); oggetti = anche i ruoli con grant sugli oggetti degli schemi; tutti = tutti i ruoli custom.", "utenti", "utenti", "oggetti", "tutti"),
            new Def("INCLUDE_EXTRA", "Ruoli, profili e db link (con dump)", "Solo col metodo dump: esporta e importa anche questi oggetti a livello di database.", "yes", "yes", "no"),
            new Def("REMAP_SCHEMA", "Rinomina schemi", "VECCHIO:NUOVO, separati da virgola. Vuoto = stessi nomi.", ""),
            new Def("REMAP_TABLESPACE", "Rinomina tablespace", "VECCHIO:NUOVO, separati da virgola. Vuoto = stessi nomi.", ""),
        }},
        {"Cartelle e directory Oracle (di solito automatiche)", new Def[] {
            new Def("DP_PATH", "Cartella sul server sorgente", "Dove si scrivono i file del lavoro (dump o DDL). Vuoto = /tmp/dpkit_<nome>. Con 'Raccogli' si propone una cartella nella home di oracle. Per grandi volumi scegli un disco capiente.", ""),
            new Def("TGT_DP_PATH", "Cartella sul server target", "Dove arrivano i file e dove finisce il log dell'import. Vuoto = la stessa del sorgente.", ""),
            new Def("DP_DIR", "Nome del directory object", "Il nome con cui Oracle conosce la cartella. Non usare DATA_PUMP_DIR: in un PDB non si puo' ridefinire.", "DP_DIR"),
            new Def("TGT_DP_DIR", "Directory object sul target", "Vuoto = lo stesso nome del sorgente.", ""),
            new Def("FILESIZE", "Dimensione massima di ogni file dump", "Solo col metodo dump. Per esempio 5G.", "5G"),
            new Def("SCN", "SCN", "Indicativo: il passo di export prende da solo quello aggiornato. Puoi lasciarlo com'e'.", ""),
        }},
        {"Utenti e db link", new Def[] {
            new Def("DB_USER", "Utente Data Pump sul sorgente", "L'utente con cui si fa l'export e con cui si crea il db link. Di solito system.", "system"),
            new Def("TGT_DB_USER", "Utente Data Pump sul target", "Vuoto = lo stesso del sorgente.", ""),
            new Def("SSH_USER", "Utente per la copia dei file", "L'utente con cui si copiano i file tra i server (scp). Di solito oracle.", "oracle"),
            new Def("DBLINK", "Nome del db link", "Solo col metodo diretto: il db link viene creato dal toolkit con questo nome. Vuoto = DBLINK_DP.", ""),
        }},
        {"Opzioni avanzate", new Def[] {
            new Def("FLASHBACK", "Consistenza dei dati", "scn = i dati sono tutti allo stesso istante anche se il database e' in uso (consigliato); none = nessuna garanzia.", "scn", "scn", "none"),
            new Def("COMPRESSION", "Compressione dei dump", "none = nessuna; all richiede la licenza Advanced Compression.", "none", "none", "metadata_only", "all"),
            new Def("EXCLUDE_STATS", "Escludi le statistiche", "yes = non porta le statistiche (si ricalcolano a fine import).", "yes", "yes", "no"),
            new Def("DISABLE_ARCHIVE_LOGGING", "Import senza archive log", "yes = piu' veloce, ma NON usarlo se il target ha uno standby.", "no", "no", "yes"),
            new Def("ENCRYPTION", "Dump cifrato", "Obbligatorio se i dati sono cifrati con TDE.", "no", "no", "yes"),
            new Def("SRC_RAC", "Il sorgente e' un RAC", "TRUE = l'export gira su un solo nodo (cluster=n). Con 'Raccogli' si compila da solo.", "", "", "TRUE", "FALSE"),
            new Def("TGT_VERSION", "Versione di destinazione", "Solo se il target ha una versione piu' bassa del sorgente (parametro version= dell'export).", ""),
            new Def("EXTRA_EXPDP", "Parametri extra per l'export", "Opzioni di expdp in piu', per esempio exclude=table:\"IN ('LOG')\"", ""),
            new Def("EXTRA_IMPDP", "Parametri extra per l'import", "Opzioni di impdp in piu'.", ""),
        }},
    };

    // ====================================================================== form di connessione

    private static final class ConnForm {
        final JPanel panel = new JPanel(new GridBagLayout());
        final JRadioButton local = new JRadioButton("Su questo computer (Linux con Oracle)");
        final JRadioButton ssh = new JRadioButton("Via SSH (richiede accesso con chiave)");
        final JTextField host = new JTextField(), user = new JTextField("oracle"), sid = new JTextField(),
                home = new JTextField(), pdb = new JTextField(), schemi = new JTextField();

        ConnForm(String titolo, boolean sorgente) {
            panel.setBorder(BorderFactory.createTitledBorder(titolo));
            ButtonGroup g = new ButtonGroup();
            g.add(local); g.add(ssh);
            GridBagConstraints c = new GridBagConstraints();
            c.insets = new Insets(3, 6, 3, 6); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
            c.gridx = 0; c.gridy = 0; c.gridwidth = 2; panel.add(local, c);
            c.gridy = 1; panel.add(ssh, c);
            c.gridwidth = 1;
            int y = 2;
            y = row(c, y, "Host / IP", host);
            y = row(c, y, "Utente SSH", user);
            y = row(c, y, "ORACLE_SID (vuoto = ambiente)", sid);
            y = row(c, y, "ORACLE_HOME (vuoto = ambiente)", home);
            y = row(c, y, "PDB (se multitenant)", pdb);
            if (sorgente) y = row(c, y, "Schemi (vuoto = tutti)", schemi);
            ssh.addActionListener(e -> toggle());
            local.addActionListener(e -> toggle());
            local.setSelected(true);
            toggle();
        }

        private int row(GridBagConstraints c, int y, String label, JTextField f) {
            c.gridy = y; c.gridx = 0; c.weightx = 0; panel.add(new JLabel(label), c);
            c.gridx = 1; c.weightx = 1; panel.add(f, c);
            return y + 1;
        }

        void toggle() {
            for (JTextField f : new JTextField[] {host, user}) {
                f.setEditable(ssh.isSelected()); f.setFocusable(ssh.isSelected());
                f.setBackground(ssh.isSelected() ? Theme.INPUT : new Color(0x262626));
                f.setForeground(ssh.isSelected() ? Theme.TEXT : Theme.MUTED);
            }
        }

        void read(Conn c) {
            c.ssh = ssh.isSelected(); c.host = host.getText().trim(); c.user = user.getText().trim();
            c.sid = sid.getText().trim(); c.home = home.getText().trim(); c.pdb = pdb.getText().trim(); c.schemi = schemi.getText().trim();
        }

        void write(Conn c) {
            ssh.setSelected(c.ssh); local.setSelected(!c.ssh);
            host.setText(c.host); user.setText(c.user); sid.setText(c.sid); home.setText(c.home); pdb.setText(c.pdb); schemi.setText(c.schemi);
            toggle();
        }
    }

    // ====================================================================== tabella dei passi

    private static final class StepModel extends AbstractTableModel {
        List<Steps.Step> steps = new ArrayList<Steps.Step>();
        List<Boolean> on = new ArrayList<Boolean>();
        List<String> status = new ArrayList<String>();
        final String[] cols = {"", "#", "Dove", "Script", "Cosa fa", "Stato"};

        void set(List<Steps.Step> s) {
            steps = s; on.clear(); status.clear();
            for (Steps.Step st : s) { on.add(!st.optional); status.add(""); }
            fireTableDataChanged();
        }
        public int getRowCount() { return steps.size(); }
        public int getColumnCount() { return cols.length; }
        public String getColumnName(int c) { return cols[c]; }
        public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
        public boolean isCellEditable(int r, int c) { return c == 0; }
        public Object getValueAt(int r, int c) {
            Steps.Step s = steps.get(r);
            switch (c) {
                case 0: return on.get(r);
                case 1: return String.valueOf(r + 1);
                case 2: return s.side.equals("SRC") ? "SORGENTE" : s.side.equals("TGT") ? "TARGET" : "confronto";
                case 3: return s.isCompare() ? (s.file.equals("@conta") ? "conteggi righe" : s.file.equals("@invalidi") ? "oggetti invalidi" : "struttura e hash") : s.file;
                case 4: return s.desc + (s.optional ? "  [facoltativo]" : "");
                default: return status.get(r);
            }
        }
        public void setValueAt(Object v, int r, int c) { if (c == 0) { on.set(r, (Boolean) v); fireTableCellUpdated(r, c); } }
        void setStatus(int r, String s) { status.set(r, s); fireTableCellUpdated(r, 5); }
    }

    // ====================================================================== pagine con barra laterale

    /** Pagine a schede nascoste: la navigazione sta nella barra laterale. Stessi metodi di JTabbedPane che usava il resto del codice. */
    private static final class Pages extends JPanel {
        final java.awt.CardLayout cl = new java.awt.CardLayout();
        final List<String> navs = new ArrayList<String>(), titles = new ArrayList<String>(), subs = new ArrayList<String>();
        int cur = -1;
        Runnable onChange;
        Pages() { setLayout(cl); setOpaque(false); }
        void addTab(String nav, String title, String sub, JComponent c) {
            navs.add(nav); titles.add(title); subs.add(sub);
            add(c, String.valueOf(navs.size() - 1));
        }
        void setSelectedIndex(int i) {
            if (i < 0 || i >= navs.size()) return;
            cur = i; cl.show(this, String.valueOf(i));
            if (onChange != null) onChange.run();
        }
        int getSelectedIndex() { return cur; }
    }

    // ====================================================================== applicazione

    private static final class App implements Session.UI {
        final JFrame frame;
        final JPanel root = new JPanel(new BorderLayout());
        File workDir;
        final Properties props = new Properties();
        final Conn src = new Conn(), tgt = new Conn();
        final ConnForm srcForm = new ConnForm("SORGENTE", true), tgtForm = new ConnForm("TARGET", false);
        final Pages tabs = new Pages();
        final JLabel pageTitle = new JLabel(), pageSub = new JLabel(), folderLbl = new JLabel();
        final List<Theme.NavItem> navItems = new ArrayList<Theme.NavItem>();
        JSplitPane split;
        JPanel consolePanel;
        JScrollPane consoleScroll;
        boolean consoleOpen = true;
        int consoleLoc = -1;
        final JTextArea console = new JTextArea();
        final JTextField consoleIn = new JTextField();
        final JTextField workField = new JTextField();
        final JLabel srcStatus = new JLabel(), tgtStatus = new JLabel();
        final JButton btnMerge = new JButton("Unisci e continua  →");
        final Map<String, JComponent> fields = new LinkedHashMap<String, JComponent>();
        final Map<String, String> hidden = new LinkedHashMap<String, String>();
        final javax.swing.JTextPane notes = new javax.swing.JTextPane();
        final JLabel kitLabel = new JLabel("Nessun kit generato.");
        final StepModel model = new StepModel();
        final JTable table = new JTable(model);
        final JCheckBox chkConfirm = new JCheckBox("Chiedi conferma prima di ogni passo", true);
        final List<JButton> actionButtons = new ArrayList<JButton>();
        final Map<Integer, String> stepErrors = new java.util.concurrent.ConcurrentHashMap<Integer, String>();
        final JLabel credLbl = new JLabel();
        volatile String doneMsg;
        final JButton btnCancel = new JButton("Annulla");
        final JLabel statusLbl = new JLabel("Pronto");
        final javax.swing.JProgressBar progress = new javax.swing.JProgressBar();
        final StringBuilder capture = new StringBuilder();
        volatile boolean capturing;
        char[] pwSrc, pwTgt;                       // password Data Pump: solo in memoria, mai su file ne' nel log
        volatile String curSide = "";
        final JCheckBox chkKeepGoing = new JCheckBox("Sequenza autonoma: prosegui dopo gli errori", true);
        final JCheckBox chkBg = new JCheckBox("Export/import in background", true);
        int pollSeconds = Integer.getInteger("dpkit.poll", 15);
        final List<Theme.Collapsible> secBoxes = new ArrayList<Theme.Collapsible>();
        final List<Theme.TabItem> topTabs = new ArrayList<Theme.TabItem>();
        final JLabel helpLbl = new JLabel();
        static final Set<String> FULL = new HashSet<String>(java.util.Arrays.asList("APP_SCHEMA", "METODO", "TS_LIST", "REMAP_SCHEMA", "REMAP_TABLESPACE", "EXTRA_EXPDP", "EXTRA_IMPDP"));
        final Session session = new Session(this);
        final ExecutorService pool = Executors.newSingleThreadExecutor(new ThreadFactory() {
            public Thread newThread(Runnable r) { Thread t = new Thread(r, "lavoro"); t.setDaemon(true); return t; }
        });
        Generator.Kit kit;
        File kitDir;
        final Set<String> prepared = new HashSet<String>();

        App(JFrame frame) { this(frame, null); }

        App(JFrame frame, File forcedWork) {
            this.frame = frame;
            workDir = forcedWork != null ? forcedWork : defaultWorkDir();
            workDir.mkdirs();
            loadSettings();
            root.setOpaque(true);
            root.setBackground(Theme.BG);
            workField.setText(workDir.getAbsolutePath());
            workField.setEditable(false);
            workField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                void upd() { String t = workField.getText(); File f = new File(t); folderLbl.setText(f.getName().isEmpty() ? t : f.getName()); folderLbl.setToolTipText(t); }
                public void insertUpdate(javax.swing.event.DocumentEvent e) { upd(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { upd(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { upd(); }
            });
            { File f = workDir; folderLbl.setText(f.getName().isEmpty() ? f.getAbsolutePath() : f.getName()); folderLbl.setToolTipText(f.getAbsolutePath()); }

            tabs.addTab("Lavori", "I tuoi lavori", "Ogni kit generato resta qui, anche dopo aver chiuso il programma: scegli un lavoro e riprendi da dove eri rimasto.", buildJobsTab());
            tabs.addTab("Raccogli", "1 \u00b7 Raccogli", "Passo 1 di 3: dimmi dove stanno il database di partenza (sorgente) e quello di arrivo (target). Il programma li legge e propone i valori.", buildCollectTab());
            tabs.addTab("Configura", "2 \u00b7 Configura", "Passo 2 di 3: controlla i valori proposti, soprattutto Essenziale e Connessioni. Il resto e' gia' pronto. Poi premi Genera kit.", buildConfigTab());
            tabs.addTab("Esegui", "3 \u00b7 Esegui", "Passo 3 di 3: esegui i passi in ordine (sono gia' tutti spuntati). Lo stato resta salvato: puoi chiudere e riprendere da Lavori. Doppio clic su un passo = cosa e' successo.", buildRunTab());

            // ---- console (scura)
            console.setEditable(false);
            console.setFont(Theme.monoFont(12.5f));
            console.setLineWrap(true);
            console.setBackground(Theme.CONSOLE_BG); console.setForeground(Theme.CONSOLE_FG); console.setCaretColor(Theme.CONSOLE_FG);
            console.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
            JPanel cp = new JPanel(new BorderLayout(0, 0));
            cp.putClientProperty("dpkit.keepOpaque", Boolean.TRUE);
            cp.setOpaque(true); cp.setBackground(Theme.CONSOLE_BG);
            JPanel ch = new JPanel(new BorderLayout());
            JLabel cl = new JLabel("CONSOLE");
            cl.putClientProperty("dpkit.raw", Boolean.TRUE);
            cl.setFont(Theme.font(11f, Font.BOLD)); cl.setForeground(Theme.SIDEBAR_MUTED);
            ch.add(cl, BorderLayout.WEST);
            JPanel cb = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            JButton clear = Theme.button("Pulisci", "side"), openLog = Theme.button("Apri log", "side");
            clear.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10)); openLog.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
            clear.addActionListener(e -> console.setText(""));
            openLog.addActionListener(e -> { File l = logFile(); if (l.isFile()) openFolder(l); else info("Il log non esiste ancora."); });
            cb.add(clear); cb.add(openLog);
            ch.add(cb, BorderLayout.EAST);
            ch.setBorder(BorderFactory.createEmptyBorder(8, 14, 6, 10));
            cp.add(ch, BorderLayout.NORTH);
            consoleScroll = new JScrollPane(console);
            consoleScroll.putClientProperty("dpkit.raw", Boolean.TRUE);
            consoleScroll.setBorder(null);
            cp.add(consoleScroll, BorderLayout.CENTER);
            JPanel in = new JPanel(new BorderLayout(8, 0));
            JLabel rl = new JLabel("Risposta manuale");
            rl.putClientProperty("dpkit.raw", Boolean.TRUE); rl.setFont(Theme.font(12f, Font.PLAIN)); rl.setForeground(Theme.SIDEBAR_MUTED);
            in.add(rl, BorderLayout.WEST);
            consoleIn.putClientProperty("dpkit.raw", Boolean.TRUE);
            consoleIn.setBackground(new Color(0x1E1E1E)); consoleIn.setForeground(Theme.CONSOLE_FG); consoleIn.setCaretColor(Theme.CONSOLE_FG);
            consoleIn.setFont(Theme.monoFont(12.5f));
            consoleIn.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0x3C3C3C)), BorderFactory.createEmptyBorder(4, 8, 4, 8)));
            in.add(consoleIn, BorderLayout.CENTER);
            JButton send = Theme.button("Invia", "side");
            Theme.style(btnCancel, "sidedanger");
            send.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12)); btnCancel.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            right.add(send); right.add(btnCancel);
            in.add(right, BorderLayout.EAST);
            in.setBorder(BorderFactory.createEmptyBorder(6, 14, 10, 10));
            cp.add(in, BorderLayout.SOUTH);
            send.addActionListener(e -> sendManual());
            consoleIn.addActionListener(e -> sendManual());
            btnCancel.addActionListener(e -> { session.cancel(); append("\n[annullato]\n"); });
            btnCancel.setEnabled(false);
            consolePanel = cp;
            cp.setPreferredSize(new Dimension(100, 230));
            cp.setMinimumSize(new Dimension(100, 90));

            // ---- sottotitolo di pagina e stato
            pageSub.setFont(Theme.font(13f, Font.PLAIN)); pageSub.setForeground(Theme.MUTED);
            pageSub.putClientProperty("dpkit.raw", Boolean.TRUE);
            pageSub.setBorder(BorderFactory.createEmptyBorder(14, 28, 6, 28));
            statusLbl.setFont(Theme.font(12.5f, Font.PLAIN)); statusLbl.setForeground(Theme.MUTED);
            statusLbl.putClientProperty("dpkit.raw", Boolean.TRUE);
            progress.setIndeterminate(true);
            progress.setVisible(false);
            progress.setPreferredSize(new Dimension(90, 8));
            progress.setBorderPainted(false);

            JPanel pagesWrap = new JPanel(new BorderLayout());
            pagesWrap.setBorder(BorderFactory.createEmptyBorder(0, 28, 6, 28));
            pagesWrap.add(tabs, BorderLayout.CENTER);
            split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, pagesWrap, cp);
            split.setResizeWeight(1.0);
            Theme.flatSplit(split);
            split.setOpaque(false);
            split.addComponentListener(new java.awt.event.ComponentAdapter() {
                boolean done;
                @Override public void componentResized(java.awt.event.ComponentEvent e) {
                    if (!done && split.getHeight() > 300) { done = true; split.setDividerLocation(split.getHeight() - 200); }
                }
            });
            JPanel main = new JPanel(new BorderLayout());
            main.add(pageSub, BorderLayout.NORTH);
            main.add(split, BorderLayout.CENTER);
            root.add(buildTopBar(), BorderLayout.NORTH);
            root.add(main, BorderLayout.CENTER);
            root.setPreferredSize(new Dimension(1280, 860));
            tabs.onChange = new Runnable() { public void run() {
                int i = tabs.getSelectedIndex();
                for (int k = 0; k < topTabs.size(); k++) topTabs.get(k).setActive(k == i);
                if (i >= 0) pageSub.setText(tabs.subs.get(i));
            }};

            srcForm.write(src); tgtForm.write(tgt);
            loadConfig(Env.resource("/opzioni.txt"));      // valori di default
            if (new File(workDir, "config.env").isFile()) {
                try { loadConfig(Env.readText(new File(workDir, "config.env").toPath())); } catch (IOException ignored) { }
            }
            refreshEnvStatus();
            refreshJobs();
            tabs.setSelectedIndex(jobsModel.getRowCount() > 0 ? 0 : 1);
            Theme.skin(root);
            consoleScroll.setBorder(null);
            show("Cartella di lavoro: " + workDir.getAbsolutePath() + "\n");
        }

        /** Barra superiore: marchio, schede numerate, stato e strumenti (report, console, cartella di lavoro). */
        JComponent buildTopBar() {
            JPanel bar = new JPanel(new BorderLayout(16, 0));
            bar.putClientProperty("dpkit.keepOpaque", Boolean.TRUE);
            bar.setOpaque(true); bar.setBackground(Theme.SURFACE);
            bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                BorderFactory.createEmptyBorder(0, 20, 0, 14)));
            JLabel brand = new JLabel("<html><b style='font-size:14px'>Data Pump</b> <span style='color:#64748b'>Toolkit " + Main.VERSIONE + "</span></html>");
            brand.putClientProperty("dpkit.raw", Boolean.TRUE);
            brand.setFont(Theme.font(13f, Font.PLAIN)); brand.setForeground(Theme.TEXT);
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
            String[] badges = {"L", "1", "2", "3"};
            for (int i = 0; i < tabs.navs.size(); i++) {
                final int idx = i;
                Theme.TabItem it = new Theme.TabItem(badges[i], tabs.navs.get(i));
                it.onClick(e -> tabs.setSelectedIndex(idx));
                topTabs.add(it); row.add(it);
            }
            JPanel left = new JPanel(new BorderLayout(26, 0));
            left.add(brand, BorderLayout.WEST); left.add(row, BorderLayout.CENTER);

            JButton rep = Theme.button("Report errori", "ghost"), con = Theme.button("Console", "ghost"), gui = Theme.button("Guida", "ghost");
            gui.setToolTipText("Come si usa, in quattro passi");
            gui.addActionListener(e -> showGuide(false));
            rep.setToolTipText("Report per passo: esito, durata, cause probabili e output");
            con.setToolTipText("Mostra o nasconde la console con l'output");
            rep.addActionListener(e -> showReport(-1));
            con.addActionListener(e -> toggleConsole());
            final JButton folderBtn = Theme.button("", "ghost");
            final JPopupMenu fm = new JPopupMenu();
            JMenuItem change = new JMenuItem("Cambia cartella di lavoro..."), open = new JMenuItem("Apri la cartella");
            change.addActionListener(e -> chooseWorkDir());
            open.addActionListener(e -> openFolder(workDir));
            fm.add(change); fm.add(open);
            folderBtn.addActionListener(e -> fm.show(folderBtn, 0, folderBtn.getHeight()));
            folderLbl.addPropertyChangeListener(ev -> {
                folderBtn.setText("Cartella: " + folderLbl.getText()); folderBtn.setToolTipText(folderLbl.getToolTipText());
            });
            folderBtn.setText("Cartella: " + folderLbl.getText()); folderBtn.setToolTipText(folderLbl.getToolTipText());
            folderBtn.setIcon(Theme.arrow(true, Theme.MUTED)); folderBtn.setHorizontalTextPosition(SwingConstants.LEFT); folderBtn.setIconTextGap(8);
            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
            right.add(statusLbl); right.add(progress); right.add(gui); right.add(rep); right.add(con); right.add(folderBtn);
            bar.add(left, BorderLayout.WEST); bar.add(right, BorderLayout.EAST);
            return bar;
        }

        void toggleConsole() {
            consoleOpen = !consoleOpen;
            if (consoleOpen) { split.setBottomComponent(consolePanel); if (consoleLoc > 0) split.setDividerLocation(consoleLoc); else split.setDividerLocation(split.getHeight() - 240); }
            else { consoleLoc = split.getDividerLocation(); split.setBottomComponent(null); }
            split.revalidate(); split.repaint();
        }

        // ---------------------------------------------------------------- scheda lavori

        final javax.swing.table.DefaultTableModel jobsModel = new javax.swing.table.DefaultTableModel(new String[] {"Lavoro (kit)", "Ultima attivita'", "Stato"}, 0) {
            public boolean isCellEditable(int r, int c) { return false; }
        };
        final JTable jobsTable = new JTable(jobsModel);
        final List<File> jobDirs = new ArrayList<File>();

        final JPanel jobsStack = new JPanel(new java.awt.CardLayout());

        JComponent buildJobsTab() {
            JPanel p = new JPanel(new BorderLayout(0, 14));
            p.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
            Theme.styleTable(jobsTable, 40);
            jobsTable.getColumnModel().getColumn(0).setPreferredWidth(280);
            jobsTable.getColumnModel().getColumn(1).setPreferredWidth(150);
            jobsTable.getColumnModel().getColumn(2).setPreferredWidth(520);
            jobsTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
            jobsTable.addMouseListener(new java.awt.event.MouseAdapter() {
                public void mouseClicked(java.awt.event.MouseEvent e) { if (e.getClickCount() == 2) openSelectedJob(false); }
            });
            jobsTable.getColumnModel().getColumn(0).setCellRenderer(new Theme.ZebraRenderer() {
                public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                    Component x = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                    x.setFont(Theme.font(13.5f, Font.BOLD));
                    return x;
                }
            });
            jobsTable.getColumnModel().getColumn(1).setCellRenderer(new Theme.ZebraRenderer() {
                public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                    Component x = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                    x.setForeground(Theme.MUTED);
                    return x;
                }
            });
            jobsTable.getColumnModel().getColumn(2).setCellRenderer(new Theme.ZebraRenderer() {
                public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                    Component x = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                    String d = v == null ? "" : v.toString();
                    x.setForeground(d.contains("BACKGROUND") ? Theme.INFO : d.contains("errori") || d.contains("ERRORE") ? Theme.ERR : Theme.NEUTRAL);
                    return x;
                }
            });
            JScrollPane sp = new JScrollPane(jobsTable);
            sp.putClientProperty("dpkit.raw", Boolean.TRUE); sp.setBorder(null);
            JPanel empty = new JPanel(new java.awt.GridBagLayout());
            JLabel el = new JLabel("<html><div style='text-align:center'><span style='font-size:16px'><b>Ancora nessun lavoro</b></span><br><br>"
                + "<span style='color:#64748b'>Un lavoro e' un kit di script generato per una migrazione.<br>Parti raccogliendo i valori dei due database.</span></div></html>", SwingConstants.CENTER);
            el.putClientProperty("dpkit.raw", Boolean.TRUE);
            JButton first = Theme.button("Crea il primo lavoro  \u2192", "primary");
            first.addActionListener(e -> tabs.setSelectedIndex(1));
            java.awt.GridBagConstraints gc = new java.awt.GridBagConstraints();
            gc.gridx = 0; gc.gridy = 0; gc.insets = new Insets(0, 0, 18, 0);
            empty.add(el, gc);
            gc.gridy = 1; gc.insets = new Insets(0, 0, 0, 0);
            empty.add(first, gc);
            jobsStack.setOpaque(false);
            jobsStack.add(sp, "tabella"); jobsStack.add(empty, "vuoto");
            JPanel card = new JPanel(new BorderLayout());
            card.setBorder(Theme.cardFlat());
            card.add(jobsStack, BorderLayout.CENTER);
            p.add(card, BorderLayout.CENTER);
            JPanel b = new JPanel(new Theme.WrapLayout(FlowLayout.LEFT, 8, 0));
            JButton open = primary(new JButton("Apri e continua")), follow = new JButton("Apri e segui il background"), folder = new JButton("Apri cartella"), refresh = new JButton("Aggiorna");
            open.addActionListener(e -> openSelectedJob(false));
            follow.addActionListener(e -> openSelectedJob(true));
            folder.addActionListener(e -> { int r = jobsTable.getSelectedRow(); if (r >= 0) openFolder(jobDirs.get(r)); });
            refresh.addActionListener(e -> refreshJobs());
            JButton del = Theme.button("Elimina lavoro...", "danger");
            del.setToolTipText("Cancella da questo computer la cartella del lavoro selezionato (config, log, report)");
            del.addActionListener(e -> deleteSelectedJob());
            JButton nuovo = Theme.button("+  Nuovo lavoro", "ghost");
            nuovo.addActionListener(e -> tabs.setSelectedIndex(1));
            b.add(open); b.add(follow); b.add(folder); b.add(refresh); b.add(del); b.add(nuovo);
            p.add(b, BorderLayout.SOUTH);
            return p;
        }

        /** Rilegge la cartella di lavoro: ogni sottocartella con config.usato.env e' un lavoro. */
        void refreshJobs() {
            jobDirs.clear();
            File[] all = workDir.listFiles();
            List<File> l = new ArrayList<File>();
            if (all != null) for (File d : all) if (d.isDirectory() && new File(d, "config.usato.env").isFile()) l.add(d);
            java.util.Collections.sort(l, new java.util.Comparator<File>() {
                public int compare(File a, File b) { return Long.compare(lastActivity(b), lastActivity(a)); }
            });
            final java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm");
            final List<Object[]> rows = new ArrayList<Object[]>();
            for (File d : l) {
                KitState ks = new KitState(d);
                Map<String, String> st = ks.load();
                String last = "";
                for (Map.Entry<String, String> e : st.entrySet()) last = e.getKey() + ": " + e.getValue();
                String sum = st.isEmpty() ? "mai eseguito" : ks.summary(0) + "   (ultimo: " + last + ")";
                if (new File(d, "pipe_attivo.txt").isFile()) sum = "SEQUENZA AUTONOMA SUL SERVER (IN BACKGROUND)  " + sum;
                if (d.equals(kitDir)) sum = "[aperto]  " + sum;
                rows.add(new Object[] {d.getName(), df.format(new java.util.Date(lastActivity(d))), sum});
                jobDirs.add(d);
            }
            Runnable r = new Runnable() { public void run() {
                int sel = jobsTable.getSelectedRow();
                jobsModel.setRowCount(0);
                for (Object[] o : rows) jobsModel.addRow(o);
                if (sel >= 0 && sel < jobsModel.getRowCount()) jobsTable.setRowSelectionInterval(sel, sel);
                else if (jobsModel.getRowCount() > 0) jobsTable.setRowSelectionInterval(0, 0);
                ((java.awt.CardLayout) jobsStack.getLayout()).show(jobsStack, jobsModel.getRowCount() == 0 ? "vuoto" : "tabella");
            }};
            if (SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
        }

        static long lastActivity(File d) {
            long m = d.lastModified();
            for (String n : new String[] {"stato_passi.txt", "log_esecuzione.txt", "bg_state.txt"}) { File f = new File(d, n); if (f.isFile()) m = Math.max(m, f.lastModified()); }
            return m;
        }

        void openSelectedJob(boolean followBgNow) {
            int r = jobsTable.getSelectedRow();
            if (r < 0 || r >= jobDirs.size()) { info("Seleziona un lavoro dall'elenco."); return; }
            if (!loadKit(jobDirs.get(r))) return;
            tabs.setSelectedIndex(3);
            List<String> bgl = readBg();
            if (pipeMarker().isFile()) {
                if (followBgNow || choose("In questo lavoro c'e' una sequenza autonoma avviata sul server.\nVuoi riprendere a seguirla?", "Si', segui", "No, piu' tardi") == 0) followPipeAsync();
                return;
            }
            boolean pending = false;
            for (String v : new KitState(kitDir).load().values()) if (v.contains("background")) pending = true;
            if (followBgNow && !bgl.isEmpty()) doFollow();
            else if (pending && !bgl.isEmpty()) {
                if (choose("In questo lavoro c'e' un export/import avviato in background sul server.\nVuoi riprendere a seguirne il log?", "Si', segui", "No, piu' tardi") == 0) doFollow();
            }
        }

        /** Rimette negli stati della tabella quelli salvati su disco per il kit aperto. */
        void restoreStatuses() {
                Map<String, String> st = new KitState(kitDir).load();
                List<String> bgl = readBg();
                for (int i = 0; i < model.steps.size(); i++) {
                    Steps.Step x = model.steps.get(i);
                    String v = st.get(x.file);
                    if (v == null) continue;
                    if (v.startsWith("in corso") && pipeMarker().isFile()) v = "in corso (sequenza sul server)";
                    else if (v.startsWith("in corso") || v.contains("background")) {
                        boolean inBg = false;
                        for (String e : bgl) if (e.startsWith(x.file + ";")) inBg = true;
                        v = inBg ? "in background sul server" : "interrotto (programma chiuso)";
                    }
                    model.status.set(i, v);
                    if (v.startsWith("OK") || v.equals("IDENTICO")) model.on.set(i, false);
                }
            model.fireTableDataChanged();
        }

        /** Riapre un kit gia' generato: configurazione, passi e stato di ciascuno. */
        boolean loadKit(File dir) {
            try {
                String text = Env.readText(new File(dir, "config.usato.env").toPath());
                loadConfig(text);
                Generator.Kit k = Generator.generate("config.env", text, dir.getName());
                kit = k; kitDir = dir; prepared.clear(); stepErrors.clear();
                model.set(Steps.forKit(k));
                restoreStatuses();
                model.fireTableDataChanged();
                kitLabel.setText("<html>Lavoro aperto: <b>" + esc(dir.getName()) + "</b>  <small>(" + esc(dir.getAbsolutePath()) + ")</small></html>");
                append("\nLavoro riaperto: " + dir.getName() + ". Stato dei passi ripristinato.\n");
                refreshJobs(); refreshCred();
                return true;
            } catch (Exception e) {
                info("Non riesco ad aprire il lavoro: " + e.getMessage());
                return false;
            }
        }

        // ---------------------------------------------------------------- impostazioni

        static File defaultWorkDir() {
            try {
                File jar = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
                File base = jar.isFile() ? jar.getParentFile() : jar;
                File w = new File(base, "lavoro");
                if (w.isDirectory() || w.mkdirs()) if (w.canWrite()) return w;
            } catch (Exception ignored) {
                // si usa la home
            }
            return new File(System.getProperty("user.home"), "DataPump_lavoro");
        }

        void loadSettings() {
            props.clear();
            File f = new File(workDir, "dpkit.properties");
            if (f.isFile()) {
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) { props.load(new java.io.InputStreamReader(in, "UTF-8")); } catch (IOException ignored) { }
            }
            src.load(props, "src"); tgt.load(props, "tgt");
        }

        void saveSettings() {
            srcForm.read(src); tgtForm.read(tgt);
            src.save(props, "src"); tgt.save(props, "tgt");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(new File(workDir, "dpkit.properties"))) {
                props.store(new java.io.OutputStreamWriter(out, "UTF-8"), "Oracle Data Pump Toolkit: connessioni (nessuna password)");
            } catch (IOException ignored) {
                // non bloccante
            }
        }

        /** Guida in quattro passi: all'avvio la prima volta, poi dal pulsante Guida. */
        void showGuide(boolean first) {
            String h = "<html><body style='width:500px;font-family:sans-serif'>"
                + "<h2 style='margin:0 0 6px 0'>Come si usa</h2>"
                + "<p>Questo programma sposta uno o piu' <b>schemi</b> Oracle da un database a un altro con Data Pump, "
                + "e poi controlla che sia arrivato tutto. Non serve conoscere i comandi: segui le schede in alto.</p>"
                + "<p><b>1 - Raccogli.</b> Indica dove stanno i due database: questo computer (se ci sei sopra, come utente oracle) "
                + "oppure un server raggiunto via SSH con chiave. Premi <i>Raccogli</i>: il programma legge i valori da solo "
                + "(servizi, tablespace, RAC, cartelle) e li propone.</p>"
                + "<p><b>2 - Configura.</b> Controlla solo <i>Essenziale</i> e <i>Connessioni</i>: schemi da migrare, come migrare e i due database. "
                + "Tutto il resto ha un valore gia' pronto. Poi <i>Genera kit</i>.</p>"
                + "<p><b>3 - Esegui.</b> Seleziona i passi e premi <i>Esegui selezionati</i>, oppure "
                + "<i>Esegui in autonomia sul server</i> per lasciar girare tutto anche a PC spento. "
                + "Le password te le chiede il programma al momento: non vengono mai salvate.</p>"
                + "<p><b>4 - Controlla.</b> I passi di confronto dicono se righe e oggetti coincidono. "
                + "<i>Report errori</i> spiega ogni errore e se e' grave. A fine lavoro: <i>Altro &gt; Pulizia a fine lavoro</i>.</p>"
                + "<p><b>Quale metodo scegliere?</b> <i>Con file dump</i> per database grandi o reti lente. "
                + "<i>Diretto via db link</i> per database piccoli o medi: niente file, meno passi.</p>"
                + "<p style='color:#666'>I passi che modificano qualcosa chiedono conferma. Se ti blocchi, apri la <i>Console</i>.</p>"
                + "</body></html>";
            javax.swing.JEditorPane ep = new javax.swing.JEditorPane("text/html", h);
            ep.setEditable(false); ep.setOpaque(false);
            JScrollPane sp = new JScrollPane(ep, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            sp.setPreferredSize(new Dimension(580, 440)); sp.setBorder(null);
            JCheckBox no = new JCheckBox("Non mostrare piu' all'avvio");
            no.setSelected(first);
            JPanel pn = new JPanel(new BorderLayout(0, 6));
            pn.add(sp, BorderLayout.CENTER); pn.add(no, BorderLayout.SOUTH);
            JOptionPane.showMessageDialog(root, pn, "Guida", JOptionPane.PLAIN_MESSAGE);
            if (no.isSelected()) { try { new File(System.getProperty("user.home"), ".dpkit_guida_vista").createNewFile(); } catch (IOException ignored) { } }
        }

        void chooseWorkDir() {
            JFileChooser ch = new JFileChooser(workDir);
            ch.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (ch.showOpenDialog(root) == JFileChooser.APPROVE_OPTION) {
                saveSettings();
                workDir = ch.getSelectedFile();
                workField.setText(workDir.getAbsolutePath());
                loadSettings();
                srcForm.write(src); tgtForm.write(tgt);
                kit = null; kitDir = null; prepared.clear(); model.set(new ArrayList<Steps.Step>()); kitLabel.setText("Nessun kit generato.");
                refreshEnvStatus();
                show("Cartella di lavoro: " + workDir.getAbsolutePath() + "\n");
            }
        }

        static void openFolder(File d) {
            try { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(d); } catch (Exception ignored) { }
        }

        // ---------------------------------------------------------------- console e dialoghi (Session.UI)

        public void log(String s) { append(s); }

        /** Console, log su file e (durante un export/import) copia per il riepilogo. */
        void append(final String s) {
            RunLog.append(logFile(), s);
            if (capturing) synchronized (capture) { capture.append(s); }
            show(s);
        }

        File logFile() {
            File k = kitDir;
            return k != null ? new File(k, "log_esecuzione.txt") : new File(workDir, "log_raccolta.txt");
        }

        void state(final String s) {
            SwingUtilities.invokeLater(new Runnable() { public void run() { statusLbl.setText(s); } });
        }

        private final StringBuilder pendingOut = new StringBuilder();
        private boolean flushScheduled;

        /** Accoda il testo e aggiorna la console al massimo una volta ogni 80 ms (con output lunghi la finestra resta fluida). */
        void show(final String s) {
            boolean schedule;
            synchronized (pendingOut) {
                pendingOut.append(s);
                schedule = !flushScheduled;
                flushScheduled = true;
            }
            if (!schedule) return;
            javax.swing.Timer t = new javax.swing.Timer(80, new java.awt.event.ActionListener() {
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    String chunk;
                    synchronized (pendingOut) { chunk = pendingOut.toString(); pendingOut.setLength(0); flushScheduled = false; }
                    console.append(chunk);
                    int len = console.getDocument().getLength();
                    if (len > 300000) { try { console.getDocument().remove(0, len - 200000); } catch (Exception ignored) { } }
                    console.setCaretPosition(console.getDocument().getLength());
                }
            });
            t.setRepeats(false);
            SwingUtilities.invokeLater(new Runnable() { public void run() { t.start(); } });
        }

        /** Esegue sul thread grafico e aspetta: se ci siamo gia' (click su un pulsante) esegue direttamente. */
        static void onEdt(Runnable r) throws Exception {
            if (SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeAndWait(r);
        }

        char[] pwFor(String side) { return side.equals("SRC") ? pwSrc : side.equals("TGT") ? pwTgt : null; }

        public String ask(final String kind, final String line) {
            if (kind.equals("password") && line.trim().equalsIgnoreCase("password:")) {
                char[] known = pwFor(curSide);
                if (known != null) { append("(password inviata)\n"); return new String(known); }
            }
            // il db link (passo 25, che gira sul target) chiede la password del SORGENTE
            if (kind.equals("password") && line.toLowerCase().contains("sorgente") && pwSrc != null) { append("(password del sorgente inviata)\n"); return new String(pwSrc); }
            final String[] ans = new String[1];
            try {
                onEdt(new Runnable() {
                    public void run() {
                        if (kind.equals("password")) {
                            JPasswordField pw = new JPasswordField(24);
                            JPanel p = new JPanel(new BorderLayout(0, 6));
                            p.add(new JLabel("<html>Il programma chiede:<br><b>" + esc(line.trim()) + "</b></html>"), BorderLayout.NORTH);
                            p.add(pw, BorderLayout.CENTER);
                            JOptionPane op = new JOptionPane(p, JOptionPane.QUESTION_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
                            javax.swing.JDialog d = op.createDialog(root, "Password");
                            d.addWindowFocusListener(new java.awt.event.WindowAdapter() {
                                public void windowGainedFocus(java.awt.event.WindowEvent e) { pw.requestFocusInWindow(); }
                            });
                            d.setVisible(true);
                            Object v = op.getValue();
                            ans[0] = (v instanceof Integer && (Integer) v == JOptionPane.OK_OPTION) ? new String(pw.getPassword()) : null;
                            pw.setText("");
                        } else if (kind.equals("datapump")) {
                            String[] opz = {"STATUS", "EXIT_CLIENT", "Altro comando..."};
                            int r = JOptionPane.showOptionDialog(root, "Agganciato al job Data Pump (" + line.trim() + ").\n\nSTATUS mostra l'avanzamento.\nEXIT_CLIENT esce: il job sul server continua.",
                                "Job Data Pump", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opz, opz[0]);
                            if (r == 0) ans[0] = "STATUS";
                            else if (r == 2) {
                                String t = JOptionPane.showInputDialog(root, "Comando (es. PARALLEL=4, START_JOB, CONTINUE_CLIENT):");
                                ans[0] = t == null || t.trim().isEmpty() ? "STATUS" : t.trim();
                            } else ans[0] = "EXIT_CLIENT";
                        } else {
                            int r = JOptionPane.showConfirmDialog(root, "Il programma chiede:\n" + line.trim() + "\n\nRispondere di sì?", "Conferma", JOptionPane.YES_NO_OPTION);
                            String l = line.toLowerCase();
                            String yes = l.contains("[s/n]") ? "s" : l.contains("[y/n]") ? "y" : "yes";
                            String no = l.contains("[s/n]") || l.contains("[y/n]") ? "n" : "no";
                            ans[0] = r == JOptionPane.YES_OPTION ? yes : no;
                        }
                    }
                });
            } catch (Exception e) {
                return null;
            }
            return ans[0];
        }

        void sendManual() {
            String t = consoleIn.getText();
            consoleIn.setText("");
            if (!session.send(t)) append("(nessun programma in attesa di una risposta)\n");
        }

        static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

        int choose(final String msg, final String... options) {
            final int[] r = {-1};
            try {
                onEdt(new Runnable() {
                    public void run() { r[0] = JOptionPane.showOptionDialog(root, msg, "Data Pump Toolkit", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]); }
                });
            } catch (Exception e) { return -1; }
            return r[0];
        }

        /** Dialogo con testo scorrevole (errori, output): stesse scelte di choose(), ma si puo' leggere e scorrere tutto. */
        int chooseText(final String title, final String head, final String body, final String... options) {
            final int[] r = {-1};
            try {
                onEdt(new Runnable() { public void run() {
                    JPanel p = new JPanel(new BorderLayout(0, 6));
                    JLabel h = new JLabel("<html>" + esc(head).replace("\n", "<br>") + "</html>");
                    p.add(h, BorderLayout.NORTH);
                    JTextArea ta = new JTextArea(body, 16, 90);
                    ta.setEditable(false);
                    ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
                    ta.setCaretPosition(0);
                    p.add(new JScrollPane(ta), BorderLayout.CENTER);
                    r[0] = JOptionPane.showOptionDialog(root, p, title, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
                }});
            } catch (Exception e) { return -1; }
            return r[0];
        }

        /** Testo degli errori di un passo: righe di errore in cima, poi la coda dell'output. */
        static String errorText(String out) {
            List<String> e = ErrorScan.errors(out);
            StringBuilder b = new StringBuilder();
            if (!e.isEmpty()) b.append(ErrorScan.classify(out)).append('\n');
            if (e.isEmpty()) b.append("(nessuna riga di errore riconosciuta: sotto l'ultima parte dell'output)\n");
            else { b.append("TUTTE LE RIGHE DI ERRORE (").append(e.size()).append("):\n"); for (String x : e) b.append("  ").append(x).append('\n'); }
            b.append("\n---- ultime righe dell'output ----\n").append(ErrorScan.tail(out, 40)).append('\n');
            return b.toString();
        }

        /** Testo del report: una riga per passo (esito, durata, errori) e sotto le cause probabili. */
        String reportText(List<Integer> rows) {
            StringBuilder b = new StringBuilder(), causes = new StringBuilder();
            Map<String, String> saved = new KitState(kitDir).load();
            b.append("\u2550\u2550\u2550\u2550 REPORT ESECUZIONE \u2014 ").append(kitDir.getName()).append(" \u2550\u2550\u2550\u2550\n");
            b.append(String.format("%-4s %-26s %-34s %9s  %s%n", "#", "Passo", "Esito", "Durata", "Errori (da controllare / a cascata / attesi)"));
            int bad = 0;
            for (int i : rows) {
                if (i < 0 || i >= model.steps.size()) continue;
                String f = model.steps.get(i).file, v = saved.get(f);
                if (v == null) continue;
                String[] L = StepLog.load(kitDir, f);
                ErrorScan.Result r = L == null ? null : ErrorScan.scan(L[3]);
                b.append(String.format("%-4s %-26s %-34s %9s  %s%n", "[" + (i + 1) + "]", f, v.length() > 34 ? v.substring(0, 33) + "~" : v,
                    L == null ? "-" : StepLog.dur(Long.parseLong(L[1])), r == null || r.nReal() + r.nCasc() + r.nBen() == 0 ? "-" : r.nReal() + " / " + r.nCasc() + " / " + r.nBen()));
                if (v.startsWith("ERRORE") || v.startsWith("saltato")) bad++;
                if (L != null) for (String cz : ErrorScan.causes(L[3])) causes.append("  [").append(i + 1).append("] ").append(f).append(": ").append(cz.length() > 150 ? cz.substring(0, 150) + "..." : cz).append('\n');
            }
            if (causes.length() > 0) b.append("\nCAUSE DA CONTROLLARE:\n").append(causes);
            else b.append(bad > 0 ? "\nNessuna causa riconosciuta nei log: apri il Report errori per vedere i passi in errore.\n" : "\nNessun errore da controllare.\n");
            return b.toString();
        }

        /** Scrive report_esecuzione.txt nel kit e ne restituisce il testo. */
        String writeReport(List<Integer> rows) {
            String t = reportText(rows);
            try { Env.writeText(new File(kitDir, "report_esecuzione.txt").toPath(), t); } catch (IOException ignored) { /* non bloccante */ }
            return t;
        }

        javax.swing.JDialog reportDlg;

        /** Report per passo: elenco a sinistra (esito, durata, errori), dettaglio a destra (cause, righe di errore, output completo a richiesta). */
        void showReport(final int selRow) {
            try { onEdt(new Runnable() { public void run() { buildReport(selRow); } }); } catch (Exception ignored) { }
        }

        void buildReport(int selRow) {
            if (kit == null || kitDir == null) { info("Apri prima un lavoro."); return; }
            final Map<String, String> saved = new KitState(kitDir).load();
            final List<Integer> idx = new ArrayList<Integer>();
            final Map<Integer, String[]> logs = new java.util.HashMap<Integer, String[]>();
            for (int i = 0; i < model.steps.size(); i++) {
                String f = model.steps.get(i).file;
                String[] L = StepLog.load(kitDir, f);
                if (saved.containsKey(f) || L != null) { idx.add(i); logs.put(i, L); }
            }
            if (idx.isEmpty()) { info("Nessun passo eseguito in questo lavoro: il report si riempie man mano che esegui i passi."); return; }
            final javax.swing.table.DefaultTableModel tm = new javax.swing.table.DefaultTableModel(new String[] {"#", "Passo", "Esito", "Durata", "Da controllare", "A cascata", "Attesi"}, 0) {
                public boolean isCellEditable(int r, int c) { return false; }
            };
            int pick = 0, firstBad = -1;
            for (int k = 0; k < idx.size(); k++) {
                int i = idx.get(k);
                String f = model.steps.get(i).file;
                String[] L = logs.get(i);
                String v = saved.containsKey(f) ? saved.get(f) : (L != null ? L[2] : "");
                ErrorScan.Result r = L == null ? null : ErrorScan.scan(L[3]);
                tm.addRow(new Object[] {i + 1, f, v, L == null ? "-" : StepLog.dur(Long.parseLong(L[1])), r == null ? "-" : r.nReal(), r == null ? "-" : r.nCasc(), r == null ? "-" : r.nBen()});
                if (firstBad < 0 && (v.startsWith("ERRORE") || (r != null && r.nReal() > 0))) firstBad = k;
                if (i == selRow) pick = k;
            }
            if (selRow < 0) pick = firstBad >= 0 ? firstBad : idx.size() - 1;
            final JTable t = new JTable(tm);
            Theme.styleTable(t, 30);
            t.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
            int[] w = {32, 190, 190, 70, 90, 80, 60};
            for (int c = 0; c < w.length; c++) t.getColumnModel().getColumn(c).setPreferredWidth(w[c]);
            t.setDefaultRenderer(Object.class, new Theme.ZebraRenderer() {
                public Component getTableCellRendererComponent(JTable tb, Object val, boolean sel, boolean foc, int r, int c) {
                    Component x = super.getTableCellRendererComponent(tb, val, sel, foc, r, c);
                    String stt = String.valueOf(tb.getValueAt(r, 2));
                    int real = tb.getValueAt(r, 4) instanceof Integer ? (Integer) tb.getValueAt(r, 4) : 0;
                    if (!sel) x.setForeground(stt.startsWith("ERRORE") || real > 0 ? Theme.ERR : stt.startsWith("saltato") || stt.startsWith("CON ") || stt.startsWith("interrotto") ? Theme.WARN : stt.startsWith("OK") || stt.equals("IDENTICO") ? Theme.OK : Theme.TEXT);
                    return x;
                }
            });
            final JTextArea ta = new JTextArea();
            ta.setEditable(false); ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            final JCheckBox full = new JCheckBox("Mostra anche l'output completo del passo");
            final Runnable upd = new Runnable() { public void run() {
                int k = t.getSelectedRow();
                if (k < 0) return;
                int i = idx.get(k);
                Steps.Step st = model.steps.get(i);
                String[] L = logs.get(i);
                StringBuilder b = new StringBuilder();
                b.append("PASSO ").append(st.file).append(" \u2014 ").append(sideLabel(st.side)).append('\n');
                b.append("Esito: ").append(tm.getValueAt(k, 2)).append("    Durata: ").append(tm.getValueAt(k, 3));
                if (L != null) b.append("    Eseguito: ").append(new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new java.util.Date(Long.parseLong(L[0]))));
                b.append("\n\n");
                if (L == null) b.append("(output non disponibile: il passo non e' stato eseguito da questo programma, oppure la sequenza sul server non e' ancora stata raccolta)\n");
                else {
                    String o = L[3];
                    if (ErrorScan.errors(o).isEmpty()) b.append("Nessuna riga di errore riconosciuta.\n");
                    else {
                        b.append(ErrorScan.classify(o)).append('\n');
                        List<String> cz = ErrorScan.causes(o);
                        if (!cz.isEmpty()) { b.append("---- RIGHE DA CONTROLLARE ----\n"); for (String x : cz) b.append(x).append('\n'); }
                        else b.append("(nessuna riga da controllare: restano solo errori a cascata o attesi)\n");
                    }
                    if (full.isSelected()) b.append("\n---- OUTPUT COMPLETO ----\n").append(o);
                    else b.append("\n(spunta \"Mostra anche l'output completo\" per vedere tutto il passo)\n");
                }
                ta.setText(b.toString()); ta.setCaretPosition(0);
            }};
            t.getSelectionModel().addListSelectionListener(new javax.swing.event.ListSelectionListener() { public void valueChanged(javax.swing.event.ListSelectionEvent e) { if (!e.getValueIsAdjusting()) upd.run(); } });
            full.addActionListener(e -> upd.run());
            JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(t), new JScrollPane(ta));
            sp.setResizeWeight(0.35); sp.setDividerLocation(190);
            JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
            JButton save = new JButton("Salva report"), folder = new JButton("Apri cartella esiti");
            save.addActionListener(e -> { List<Integer> all = new ArrayList<Integer>(idx); writeReport(all); info("Report scritto in " + new File(kitDir, "report_esecuzione.txt").getAbsolutePath()); });
            folder.addActionListener(e -> openFolder(new File(kitDir, "esiti")));
            bar.add(full); bar.add(save); bar.add(folder);
            if (reportDlg != null) reportDlg.dispose();
            reportDlg = new javax.swing.JDialog(SwingUtilities.getWindowAncestor(root), "Report errori \u2014 " + kitDir.getName(), java.awt.Dialog.ModalityType.MODELESS);
            reportDlg.setLayout(new BorderLayout());
            reportDlg.add(sp, BorderLayout.CENTER); reportDlg.add(bar, BorderLayout.SOUTH);
            reportDlg.setSize(980, 640); reportDlg.setLocationRelativeTo(root);
            reportDlg.setVisible(true);
            t.setRowSelectionInterval(pick, pick); upd.run();
        }

        /** Mostra gli errori memorizzati per un passo (doppio clic sulla riga) o per tutti. */
        void showErrors(int row) {
            StringBuilder b = new StringBuilder();
            if (row >= 0) {
                String t = stepErrors.get(row);
                if (t == null) { info("Nessun errore registrato per questo passo in questa sessione.\nIl log completo e' nel file " + logFile().getName() + " (pulsante Apri log)."); return; }
                b.append(t);
            } else {
                List<Integer> ks = new ArrayList<Integer>(stepErrors.keySet());
                java.util.Collections.sort(ks);
                for (int k : ks) b.append("===== [").append(k + 1).append("] ").append(model.steps.get(k).file).append(" =====\n").append(stepErrors.get(k)).append('\n');
                if (ks.isEmpty()) { info("Nessun errore registrato in questa sessione."); return; }
            }
            int c = chooseText("Errori", row >= 0 ? "Passo " + (row + 1) + ": " + model.steps.get(row).file : "Errori di tutti i passi (questa sessione)", b.toString(), "Chiudi", "Apri il log completo");
            if (c == 1) { File l = logFile(); if (l.isFile()) openFolder(l); }
        }

        void info(String msg) { JOptionPane.showMessageDialog(root, msg, "Data Pump Toolkit", JOptionPane.INFORMATION_MESSAGE); }

        void busy(final boolean b) {
            SwingUtilities.invokeLater(new Runnable() {
                public void run() {
                    for (JButton x : actionButtons) x.setEnabled(!b);
                    btnCancel.setEnabled(b);
                    progress.setVisible(b);
                    if (!b) { refreshEnvStatus(); statusLbl.setText(doneMsg != null ? doneMsg : "Pronto"); doneMsg = null; refreshJobs(); }
                }
            });
        }

        void async(final String what, final Runnable r) {
            RunLog.header(logFile(), what);
            state(what + "...");
            busy(true);
            session.reset();
            pool.submit(new Runnable() {
                public void run() {
                    try { r.run(); } catch (Throwable t) { append("\nErrore: " + t + "\n"); } finally { busy(false); }
                }
            });
        }

        static JButton primary(JButton b) { return Theme.style(b, "primary"); }

        JButton action(String text) {
            JButton b = new JButton(text);
            actionButtons.add(b);
            return b;
        }

        // ---------------------------------------------------------------- scheda 1: raccogli

        JComponent buildCollectTab() {
            JPanel p = new JPanel(new BorderLayout(0, 14));
            p.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
            p.add(Theme.note("<b>Su questo computer</b> se sei collegato al server dove gira Oracle (come utente oracle); <b>Via SSH</b> se lavori da un altro computer. ORACLE_SID e ORACLE_HOME si possono lasciare vuoti: si usano quelli gia' impostati. <b>Raccogli valori</b> legge solo (nessuna modifica, nessuna password). Hai gia' i file <b>valori_*.env</b>? <b>Carica file</b>."), BorderLayout.NORTH);
            JPanel grid = new JPanel(new GridLayout(1, 2, 18, 0));
            grid.add(side(srcForm, srcStatus, true));
            grid.add(side(tgtForm, tgtStatus, false));
            p.add(grid, BorderLayout.CENTER);
            JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            btnMerge.addActionListener(e -> doMerge());
            actionButtons.add(btnMerge);
            primary(btnMerge);
            bottom.add(btnMerge);
            p.add(bottom, BorderLayout.SOUTH);
            return p;
        }

        JComponent side(final ConnForm f, JLabel status, final boolean isSrc) {
            JPanel stack = new JPanel();
            stack.setLayout(new javax.swing.BoxLayout(stack, javax.swing.BoxLayout.Y_AXIS));
            stack.setBorder(null);
            String cardTitle = ((javax.swing.border.TitledBorder) f.panel.getBorder()).getTitle();
            f.panel.setBorder(null);
            f.panel.setAlignmentX(Component.LEFT_ALIGNMENT);
            stack.add(f.panel);
            JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
            b.setAlignmentX(Component.LEFT_ALIGNMENT);
            JButton test = action("Prova connessione"), go = action("Raccogli valori"), load = action("Carica file...");
            Theme.style(load, "ghost");
            test.addActionListener(e -> doCheck(f, isSrc));
            go.addActionListener(e -> doCollect(f, isSrc));
            load.addActionListener(e -> loadEnvFile(isSrc));
            primary(go);
            b.add(test); b.add(go); b.add(load);
            stack.add(b);
            status.setAlignmentX(Component.LEFT_ALIGNMENT);
            status.setBorder(BorderFactory.createEmptyBorder(2, 8, 0, 0));
            stack.add(status);
            JPanel wrap = new JPanel(new BorderLayout());
            wrap.setBorder(Theme.card(cardTitle, isSrc ? Theme.INFO : Theme.WARN));
            wrap.add(stack, BorderLayout.NORTH);
            return wrap;
        }

        void refreshEnvStatus() {
            boolean a = new File(workDir, "valori_src.env").isFile(), b = new File(workDir, "valori_tgt.env").isFile();
            srcStatus.setText(a ? "<html><font color='#2e7d32'>valori_src.env presente</font></html>" : "<html><font color='#757575'>valori_src.env non ancora raccolto</font></html>");
            tgtStatus.setText(b ? "<html><font color='#2e7d32'>valori_tgt.env presente</font></html>" : "<html><font color='#757575'>valori_tgt.env non ancora raccolto</font></html>");
            btnMerge.setEnabled(a && b);
        }

        void doCheck(ConnForm f, boolean isSrc) {
            final Conn c = isSrc ? src : tgt;
            f.read(c);
            if (c.ssh && c.host.isEmpty()) { info("Inserisci host e utente SSH."); return; }
            saveSettings();
            final String nome = isSrc ? "sorgente" : "target";
            async("Prova connessione " + nome, new Runnable() { public void run() {
                append("\n== Prova connessione " + nome + " (" + c.descrizione() + ")\n");
                append(session.check(c) ? "Connessione riuscita.\n" : "Connessione NON riuscita.\n");
            }});
        }

        void doCollect(ConnForm f, boolean isSrc) {
            final Conn c = isSrc ? src : tgt;
            f.read(c);
            if (!c.pronto()) { info("Compila host e utente SSH."); return; }
            saveSettings();
            final String modo = isSrc ? "src" : "tgt";
            async("Raccolta valori " + modo, new Runnable() { public void run() {
                append("\n== Raccolta valori " + (isSrc ? "sorgente" : "target") + " (" + c.descrizione() + ")\n");
                boolean ok = session.collect(c, modo, workDir);
                append(ok ? "Fatto: valori_" + modo + ".env e report_" + modo + ".txt in " + workDir + "\n" : "Raccolta non riuscita: leggi i messaggi sopra.\n");
            }});
        }

        void loadEnvFile(boolean isSrc) {
            JFileChooser ch = new JFileChooser(workDir);
            if (ch.showOpenDialog(root) != JFileChooser.APPROVE_OPTION) return;
            File dest = new File(workDir, isSrc ? "valori_src.env" : "valori_tgt.env");
            try {
                if (!ch.getSelectedFile().getCanonicalFile().equals(dest.getCanonicalFile()))
                    Files.copy(ch.getSelectedFile().toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
                List<String> l = Env.lines(Env.readText(dest.toPath()));
                String chiave = isSrc ? "SRC_SID" : "TGT_SID";
                if (Env.get(l, chiave).isEmpty()) info("Il file non sembra un valori_" + (isSrc ? "src" : "tgt") + ".env (manca " + chiave + ").");
            } catch (IOException e) {
                info("Non riesco a leggere il file: " + e.getMessage());
            }
            refreshEnvStatus();
        }

        void doMerge() {
            try {
                Merger.Result r = Merger.merge(Env.lines(Env.readText(new File(workDir, "valori_src.env").toPath())),
                                               Env.lines(Env.readText(new File(workDir, "valori_tgt.env").toPath())));
                // se il target e' raggiunto via SSH, il suo host e' un buon valore per TGT_HOST
                loadConfig(r.config);
                tgtForm.read(tgt);
                JTextField th = (JTextField) fields.get("TGT_HOST");
                if (tgt.ssh && !tgt.host.isEmpty() && (th.getText().trim().isEmpty() || th.getText().trim().equals("10.0.2.15")))
                    th.setText(tgt.host);
                srcForm.read(src);
                List<String> shown = new ArrayList<String>(r.notes);
                if (getField("SRC_TNS").isEmpty() && !r.srcBest.isEmpty()) {
                    String h = src.ssh && !src.host.isEmpty() ? src.host : r.srcHostName;
                    setField("SRC_TNS", h + ":" + r.srcPort + "/" + r.srcBest);
                    shown.add("OK: connessione al sorgente proposta dai servizi attivi: controllala.");
                }
                if (getField("TGT_TNS").isEmpty() && !r.tgtBest.isEmpty()) {
                    String h = tgt.ssh && !tgt.host.isEmpty() ? tgt.host : r.tgtHostName;
                    setField("TGT_TNS", h + ":" + r.tgtPort + "/" + r.tgtBest);
                    shown.add("OK: connessione al target proposta dai servizi attivi: controllala.");
                }
                showNotes(shown);
                tabs.setSelectedIndex(2);
            } catch (IOException e) {
                info("Errore di lettura: " + e.getMessage());
            }
        }

        // ---------------------------------------------------------------- scheda 2: configura

        /** Pannello a griglia che non viene mai compresso sotto la sua altezza naturale. */
        /** Pannello nello scroll che segue la larghezza della vista (niente scorrimento orizzontale, campi mai tagliati). */
        class FormPane extends JPanel implements javax.swing.Scrollable {
            FormPane() { super(new BorderLayout()); }
            public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
            public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) { return 16; }
            public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) { return 120; }
            public boolean getScrollableTracksViewportWidth() { return true; }
            public boolean getScrollableTracksViewportHeight() { return false; }
        }

        class FitBox extends JPanel {
            FitBox() { super(); setLayout(new javax.swing.BoxLayout(this, javax.swing.BoxLayout.Y_AXIS)); }
            @Override public Dimension getMinimumSize() { return getPreferredSize(); }
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        }

        class FitPanel extends JPanel {
            FitPanel() { super(new GridBagLayout()); }
            @Override public Dimension getMinimumSize() { return getPreferredSize(); }
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        }

        JComponent buildConfigTab() {
            JPanel p = new JPanel(new BorderLayout(0, 12));
            p.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
            JPanel form = new JPanel();
            form.setLayout(new javax.swing.BoxLayout(form, javax.swing.BoxLayout.Y_AXIS));
            for (int i = 0; i < SECTIONS.length; i++) addSection(form, SECTIONS[i], i < 2);
            JPanel formWrap = new FormPane();
            formWrap.add(form, BorderLayout.NORTH);
            JScrollPane fs = new JScrollPane(formWrap);
            fs.putClientProperty("dpkit.raw", Boolean.TRUE);
            fs.setBorder(null);
            fs.getVerticalScrollBar().setUnitIncrement(16);
            fs.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

            // colonna di destra: aiuto sul campo + avvisi del confronto
            helpLbl.putClientProperty("dpkit.raw", Boolean.TRUE);
            helpLbl.setFont(Theme.font(12.5f, Font.PLAIN)); helpLbl.setForeground(Theme.TEXT);
            helpLbl.setVerticalAlignment(SwingConstants.TOP);
            helpLbl.setText("<html><body style='width:280px'>Clicca su un campo per leggere a cosa serve. Le sezioni chiuse (con la freccia a destra) si aprono con un clic sul titolo.</body></html>");
            JPanel helpCard = new JPanel(new BorderLayout());
            helpCard.setBorder(Theme.card("Aiuto sul campo", Theme.INFO));
            helpCard.add(helpLbl, BorderLayout.CENTER);
            helpCard.setPreferredSize(new Dimension(340, 140));
            notes.setEditable(false);
            notes.setBackground(Theme.SURFACE);
            JScrollPane ns = new JScrollPane(notes);
            ns.putClientProperty("dpkit.raw", Boolean.TRUE);
            ns.setBorder(Theme.card("Avvisi dal confronto sorgente/target", Theme.WARN));
            ns.setPreferredSize(new Dimension(340, 200));
            JPanel rightCol = new JPanel(new BorderLayout(0, 12));
            rightCol.add(helpCard, BorderLayout.NORTH);
            rightCol.add(ns, BorderLayout.CENTER);

            JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, fs, rightCol);
            sp.setResizeWeight(0.7);
            Theme.flatSplit(sp);
            sp.setOpaque(false);
            p.add(sp, BorderLayout.CENTER);

            JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            final JButton expand = new JButton("Espandi tutto");
            expand.addActionListener(e -> {
                boolean any = false;
                for (Theme.Collapsible c : secBoxes) if (!c.isOpen()) any = true;
                for (Theme.Collapsible c : secBoxes) c.setOpen(any);
                expand.setText(any ? "Comprimi" : "Espandi tutto");
            });
            JButton load = action("Carica config.env...");
            load.addActionListener(e -> {
                JFileChooser ch = new JFileChooser(workDir);
                if (ch.showOpenDialog(root) == JFileChooser.APPROVE_OPTION) {
                    try { loadConfig(Env.readText(ch.getSelectedFile().toPath())); } catch (IOException ex) { info("Errore: " + ex.getMessage()); }
                }
            });
            JButton gen = action("Genera kit  \u2192");
            primary(gen);
            gen.addActionListener(e -> doGenerate());
            b.add(expand); b.add(load); b.add(gen);
            p.add(b, BorderLayout.SOUTH);
            return p;
        }

        /** Una sezione a scomparsa: campi su due colonne, etichetta sopra; l'aiuto del campo compare a destra quando lo selezioni. */
        void addSection(JPanel form, Object[] sec, boolean open) {
            JPanel grid = new FitPanel();
            GridBagConstraints c = new GridBagConstraints();
            c.anchor = GridBagConstraints.NORTHWEST; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1;
            int col = 0, y = 0;
            Def[] defs = (Def[]) sec[1];
            for (int di = 0; di < defs.length; di++) {
                Def d = defs[di];
                JComponent comp;
                if (d.options.length > 0) {
                    JComboBox<String> cb = new JComboBox<String>(d.options);
                    if (d.key.equals("METODO")) cb.setRenderer(new javax.swing.DefaultListCellRenderer() {
                        @Override public Component getListCellRendererComponent(javax.swing.JList<?> l, Object v, int i, boolean sel, boolean foc) {
                            String t = "dump".equals(v) ? "Con file dump: esporta, copia e importa (database grandi)" : "network".equals(v) ? "Diretto via db link: senza file (database piccoli o medi)" : String.valueOf(v);
                            return super.getListCellRendererComponent(l, t, i, sel, foc);
                        }
                    });
                    comp = cb;
                } else comp = new JTextField(10);
                comp.setPreferredSize(new Dimension(180, 30));
                comp.setToolTipText(d.hint.isEmpty() ? null : d.hint);
                fields.put(d.key, comp);
                final String help = "<html><body style='width:280px'><b>" + esc(d.label) + "</b>" + (d.hint.isEmpty() ? "" : "<br>" + esc(d.hint)) + "</body></html>";
                comp.addFocusListener(new java.awt.event.FocusAdapter() {
                    @Override public void focusGained(java.awt.event.FocusEvent e) { helpLbl.setText(help); }
                });
                JLabel lab = new JLabel(d.label);
                lab.putClientProperty("dpkit.raw", Boolean.TRUE);
                lab.setFont(Theme.font(12f, Font.BOLD)); lab.setForeground(Theme.MUTED);
                JPanel cell = new JPanel(new BorderLayout(0, 3));
                cell.add(lab, BorderLayout.NORTH); cell.add(comp, BorderLayout.CENTER);
                boolean full = FULL.contains(d.key);
                if (full && col == 1) { col = 0; y++; }
                boolean alone = !full && col == 0 && (di == defs.length - 1 || FULL.contains(defs[di + 1].key));
                if (alone) full = true;                // ultimo campo della riga: occupa tutta la larghezza
                c.gridy = y; c.gridx = col; c.gridwidth = full ? 2 : 1;
                c.insets = new Insets(0, col == 0 ? 0 : 8, 10, (col == 0 && !full) ? 8 : 0);
                grid.add(cell, c);
                if (full || col == 1) { col = 0; y++; } else col = 1;
            }
            Theme.Collapsible box = new Theme.Collapsible((String) sec[0], grid, open);
            box.setAlignmentX(Component.LEFT_ALIGNMENT);
            secBoxes.add(box);
            JPanel wrap = new FitBox();
            wrap.setLayout(new BorderLayout());
            wrap.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
            wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
            wrap.add(box, BorderLayout.CENTER);
            form.add(wrap);
        }

        String getField(String key) {
            JComponent c = fields.get(key);
            if (c instanceof JTextField) return ((JTextField) c).getText().trim();
            Object o = ((JComboBox<?>) c).getSelectedItem();
            return o == null ? "" : o.toString();
        }

        void setField(String key, String v) {
            JComponent c = fields.get(key);
            if (c instanceof JTextField) ((JTextField) c).setText(v);
            else ((JComboBox<?>) c).setSelectedItem(v);
        }

        void loadConfig(String text) {
            Map<String, String> m = Env.parseConfig(text);
            hidden.clear();
            for (Map.Entry<String, String> e : m.entrySet()) if (!fields.containsKey(e.getKey())) hidden.put(e.getKey(), e.getValue());
            for (Object[] sec : SECTIONS) for (Def d : (Def[]) sec[1]) {
                String v = m.get(d.key);
                setField(d.key, (v == null || v.isEmpty()) ? d.dflt : v);
            }
            // le sezioni chiuse si aprono da sole se contengono valori diversi dal predefinito
            for (int si = 2; si < SECTIONS.length && si < secBoxes.size(); si++) {
                boolean nd = false;
                for (Def d : (Def[]) SECTIONS[si][1]) if (!getField(d.key).equals(d.dflt)) nd = true;
                if (nd) secBoxes.get(si).setOpen(true);
            }
        }

        String configText() {
            StringBuilder b = new StringBuilder("# config.env generato da Oracle Data Pump Toolkit\n");
            for (Map.Entry<String, String> e : hidden.entrySet()) b.append(e.getKey()).append("=\"").append(e.getValue()).append("\"\n");
            for (String k : fields.keySet()) { String v = getField(k); if (!v.isEmpty()) b.append(k).append("=\"").append(v).append("\"\n"); }
            return b.toString();
        }

        void showNotes(List<String> n) {
            javax.swing.text.StyledDocument d = notes.getStyledDocument();
            try {
                d.remove(0, d.getLength());
                for (String line : n) {
                    javax.swing.text.SimpleAttributeSet a = new javax.swing.text.SimpleAttributeSet();
                    Color col = line.startsWith("ATTENZIONE") ? Theme.ERR : line.startsWith("Nota") ? Theme.WARN
                        : line.startsWith("OK") ? Theme.OK : Theme.TEXT;
                    javax.swing.text.StyleConstants.setForeground(a, col);
                    d.insertString(d.getLength(), line + "\n\n", a);
                }
            } catch (javax.swing.text.BadLocationException ignored) {
                // non puo' succedere: si scrive sempre in coda
            }
            notes.setCaretPosition(0);
        }

        void doGenerate() { doGenerate(true); }

        void doGenerate(boolean switchTab) {
            String text = configText();
            try {
                Generator.Kit k = Generator.generate("config.env", text, "");
                Env.writeText(new File(workDir, "config.env").toPath(), text);
                kitDir = Generator.write(k, workDir.toPath()).toFile();
                kit = k;
                for (String w : k.warnings) append(w + "\n");
                model.set(Steps.forKit(k));
                prepared.clear(); stepErrors.clear();
                restoreStatuses();
                kitLabel.setText("<html>Lavoro: <b>" + esc(kitDir.getName()) + "</b>  <small>(" + esc(kitDir.getAbsolutePath()) + ")</small></html>");
                new KitState(kitDir).load();
                append("\nKit generato in " + kitDir + " (" + k.files.size() + " file). Il log delle esecuzioni e' in " + logFile().getName() + ".\n");
                saveSettings();
                if (switchTab) tabs.setSelectedIndex(3);
                refreshJobs();
            } catch (Generator.MissingException e) {
                StringBuilder nm = new StringBuilder();
                String firstKey = null;
                for (String k : e.keys) {
                    for (Object[] sec : SECTIONS) for (Def d : (Def[]) sec[1]) if (d.key.equals(k)) {
                        if (nm.length() > 0) nm.append(", ");
                        nm.append(d.label);
                        if (firstKey == null) firstKey = k;
                        for (int si = 0; si < SECTIONS.length && si < secBoxes.size(); si++) if (SECTIONS[si] == sec) secBoxes.get(si).setOpen(true);
                    }
                }
                final JComponent target = firstKey == null ? null : fields.get(firstKey);
                if (target != null) javax.swing.SwingUtilities.invokeLater(() -> { target.scrollRectToVisible(target.getBounds()); target.requestFocusInWindow(); });
                JOptionPane.showMessageDialog(root, "Manca ancora: " + nm + ".\nCompila il campo evidenziato (il primo e' gia' selezionato) e premi di nuovo Genera kit.", "Manca qualcosa", JOptionPane.WARNING_MESSAGE);
            } catch (IllegalArgumentException e) {
                JOptionPane.showMessageDialog(root, e.getMessage(), "Valore non valido", JOptionPane.WARNING_MESSAGE);
            } catch (IOException e) {
                info("Errore di scrittura: " + e.getMessage());
            }
        }

        // ---------------------------------------------------------------- scheda 3: esegui

        static JPanel toolRow(String caption, Component... comps) {
            JPanel row = new JPanel(new BorderLayout(10, 0));
            JLabel cl = new JLabel(caption);
            cl.putClientProperty("dpkit.raw", Boolean.TRUE);
            cl.setFont(Theme.font(10.5f, Font.BOLD)); cl.setForeground(Theme.MUTED);
            cl.setPreferredSize(new Dimension(86, 30));
            row.add(cl, BorderLayout.WEST);
            JPanel flow = new JPanel(new Theme.WrapLayout(FlowLayout.LEFT, 6, 2));
            for (Component c : comps) flow.add(c);
            row.add(flow, BorderLayout.CENTER);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            return row;
        }

        JComponent buildRunTab() {
            JPanel p = new JPanel(new BorderLayout(0, 12));
            p.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
            JPanel n = new JPanel(new BorderLayout(0, 10));
            JPanel banner = new JPanel(new BorderLayout());
            banner.setBorder(Theme.card(null, null));
            kitLabel.putClientProperty("dpkit.raw", Boolean.TRUE);
            kitLabel.setFont(Theme.font(13f, Font.PLAIN)); kitLabel.setForeground(Theme.TEXT);
            banner.add(kitLabel, BorderLayout.CENTER);
            n.add(banner, BorderLayout.NORTH);
            p.add(n, BorderLayout.NORTH);

            Theme.styleTable(table, 36);
            table.putClientProperty("dpkit.sideChips", 2);
            table.getColumnModel().getColumn(0).setMaxWidth(44);
            table.getColumnModel().getColumn(0).setCellRenderer(new Theme.CheckRenderer());
            table.getColumnModel().getColumn(1).setMaxWidth(44);
            table.getColumnModel().getColumn(2).setPreferredWidth(110);
            table.getColumnModel().getColumn(3).setPreferredWidth(190);
            table.getColumnModel().getColumn(4).setPreferredWidth(430);
            table.getColumnModel().getColumn(5).setPreferredWidth(190);
            table.getColumnModel().getColumn(1).setCellRenderer(new Theme.ZebraRenderer() {
                public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                    Component x = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                    x.setForeground(Theme.MUTED);
                    return x;
                }
            });
            table.getColumnModel().getColumn(2).setCellRenderer(new Theme.ChipRenderer(false));
            table.getColumnModel().getColumn(3).setCellRenderer(new Theme.ZebraRenderer() {
                public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                    Component x = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                    x.setFont(Theme.monoFont(12.5f));
                    return x;
                }
            });
            table.getColumnModel().getColumn(5).setCellRenderer(new Theme.ChipRenderer(false));
            table.addMouseListener(new java.awt.event.MouseAdapter() {
                public void mouseClicked(java.awt.event.MouseEvent e) { if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) showReport(table.getSelectedRow()); }
            });
            table.setToolTipText("Doppio clic su un passo per aprire il suo report (cause, errori, output)");
            JScrollPane tsp = new JScrollPane(table);
            tsp.putClientProperty("dpkit.raw", Boolean.TRUE); tsp.setBorder(null);
            JPanel tcard = new JPanel(new BorderLayout());
            tcard.setBorder(Theme.cardFlat());
            tcard.add(tsp, BorderLayout.CENTER);
            p.add(tcard, BorderLayout.CENTER);

            JButton run = primary(action("Esegui selezionati"));
            run.addActionListener(e -> runSelected(false));
            JButton dry = action("Anteprima comandi");
            dry.addActionListener(e -> runSelected(true));
            JButton all = new JButton("Tutti"), none = new JButton("Nessuno"), folder = new JButton("Cartella del kit");
            all.addActionListener(e -> { for (int i = 0; i < model.on.size(); i++) model.on.set(i, true); model.fireTableDataChanged(); });
            none.addActionListener(e -> { for (int i = 0; i < model.on.size(); i++) model.on.set(i, false); model.fireTableDataChanged(); });
            folder.addActionListener(e -> { if (kitDir != null) openFolder(kitDir); });
            JButton jobsBtn = action("Stato job"), attachBtn = action("Riaggancia");
            jobsBtn.setToolTipText("Mostra i job Data Pump presenti e il loro avanzamento (sola lettura)");
            attachBtn.setToolTipText("Si riaggancia a un job che gira sul server (dopo una disconnessione)");
            jobsBtn.addActionListener(e -> doJobs());
            attachBtn.addActionListener(e -> doAttach());
            JButton autoBtn = primary(action("Esegui in autonomia sul server")), stopPipeBtn = Theme.style(action("Ferma sequenza"), "danger");
            autoBtn.setToolTipText("Avvia l'intera sequenza sul server sorgente: continua anche se chiudi il programma. Poi riapri il lavoro dalla pagina Lavori.");
            stopPipeBtn.setToolTipText("Ferma la sequenza autonoma sul server (i job Data Pump gia' partiti continuano: vedi Stato job)");
            autoBtn.addActionListener(e -> doAutonomous());
            stopPipeBtn.addActionListener(e -> doStopPipe());
            JButton credBtn = new JButton("Utenti e password..."), followBtn = action("Segui background"), errBtn = new JButton("Report errori");
            credBtn.setToolTipText("Imposta utente e password Data Pump di sorgente e target una volta sola: restano in memoria");
            followBtn.setToolTipText("Riprende a seguire un export/import lanciato in background sul server");
            errBtn.setToolTipText("Report per passo: esito, durata, cause probabili e output. Resta disponibile anche dopo aver chiuso il programma.");
            chkBg.setToolTipText("Il job parte staccato dal terminale: puoi chiudere la finestra o perdere la connessione. Serve la password nelle Credenziali.");
            chkKeepGoing.setToolTipText("Prosegue anche dopo errori, saltando solo i passi che dipendono da quello fallito.");
            credBtn.addActionListener(e -> credentialsDialog(true, true));
            followBtn.addActionListener(e -> doFollow());
            errBtn.addActionListener(e -> showReport(-1));
            refreshCred();
            JButton retryBtn = new JButton("Riparti dal fallito");
            retryBtn.setToolTipText("Seleziona i passi non ancora riusciti (falliti, saltati, interrotti o mai eseguiti) e lascia fuori quelli gia' OK, poi li rilancia");
            retryBtn.addActionListener(e -> restartFromFailed());

            // banner: selezione rapida dei passi
            JPanel selBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            all.setText("Seleziona tutti"); none.setText("Nessuno");
            selBox.add(all); selBox.add(none);
            banner.add(selBox, BorderLayout.EAST);

            // menu "Altro": le azioni meno frequenti
            final JButton more = new JButton("Altro");
            more.setIcon(Theme.arrow(true, Theme.MUTED)); more.setHorizontalTextPosition(SwingConstants.LEFT); more.setIconTextGap(8);
            more.setToolTipText("Anteprima comandi, stato dei job sul server, report, cartella del kit");
            final JPopupMenu pop = new JPopupMenu();
            final List<JMenuItem> items = new ArrayList<JMenuItem>();
            final List<JButton> srcBtns = new ArrayList<JButton>();
            Object[][] entries = {
                {"Anteprima comandi (non esegue nulla)", dry}, {"-", null},
                {"Stato job Data Pump sul server", jobsBtn}, {"Riaggancia a un job", attachBtn}, {"Segui export/import in background", followBtn}, {"-", null},
                {"Report errori", errBtn}, {"Apri la cartella del kit", folder}, {"-", null},
                {"Pulizia a fine lavoro (cartelle dump e directory object)...", (Runnable) this::cleanupWizard},
                {"Rimuovi il kit copiato sui server...", (Runnable) this::removeServerKit}};
            for (Object[] en : entries) {
                if ("-".equals(en[0])) { pop.addSeparator(); continue; }
                JMenuItem mi = new JMenuItem((String) en[0]);
                if (en[1] instanceof Runnable) {
                    final Runnable act = (Runnable) en[1];
                    mi.addActionListener(e -> act.run());
                    pop.add(mi); items.add(mi); srcBtns.add(run);      // abilitata come "Esegui": non durante un'esecuzione
                    continue;
                }
                final JButton src0 = (JButton) en[1];
                mi.setToolTipText(src0.getToolTipText());
                mi.addActionListener(e -> src0.doClick());
                pop.add(mi); items.add(mi); srcBtns.add(src0);
            }
            more.addActionListener(e -> {
                for (int i = 0; i < items.size(); i++) items.get(i).setEnabled(srcBtns.get(i).isEnabled());
                pop.show(more, 0, more.getHeight());
            });

            JPanel tool = new JPanel();
            tool.setLayout(new javax.swing.BoxLayout(tool, javax.swing.BoxLayout.Y_AXIS));
            tool.setBorder(Theme.card(null, null));
            JPanel r1 = new JPanel(new BorderLayout(10, 0));
            JPanel l1 = new JPanel(new Theme.WrapLayout(FlowLayout.LEFT, 8, 2));
            l1.add(run); l1.add(autoBtn); l1.add(retryBtn); l1.add(stopPipeBtn);
            JPanel rr = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
            rr.add(credBtn); rr.add(more);
            r1.add(l1, BorderLayout.CENTER); r1.add(rr, BorderLayout.EAST);
            r1.setAlignmentX(Component.LEFT_ALIGNMENT);
            JPanel r2 = new JPanel(new Theme.WrapLayout(FlowLayout.LEFT, 16, 2));
            r2.add(chkConfirm); r2.add(chkBg); r2.add(chkKeepGoing); r2.add(credLbl);
            r2.setAlignmentX(Component.LEFT_ALIGNMENT);
            tool.add(r1); tool.add(javax.swing.Box.createVerticalStrut(6)); tool.add(r2);
            n.add(tool, BorderLayout.CENTER);
            return p;
        }

        String sideLabel(String side) { Conn c = side.equals("SRC") ? src : tgt; return (side.equals("SRC") ? "SORGENTE " : "TARGET ") + "(" + c.descrizione() + ", SID " + c.sid + ")"; }

        /** Passo concluso con successo: non va rifatto. */
        static boolean isDone(String v) { return v != null && (v.startsWith("OK") || v.equals("IDENTICO") || v.startsWith("CON ")); }

        /** Seleziona i passi da rifare (non riusciti, saltati, interrotti o mai eseguiti, gia' scelti o obbligatori) e li rilancia. */
        void restartFromFailed() {
            if (kit == null) { info("Apri o genera prima un lavoro."); return; }
            int first = -1, n = 0;
            for (int i = 0; i < model.steps.size(); i++) {
                String v = model.status.get(i);
                boolean redo = !isDone(v) && (!model.steps.get(i).optional || model.on.get(i) || (v != null && (v.startsWith("ERRORE") || v.startsWith("saltato") || v.startsWith("interrotto") || v.startsWith("annullato"))));
                if (v != null && v.startsWith("in coda")) redo = false;
                if (v != null && (v.startsWith("in background") || v.startsWith("in corso"))) redo = false;
                model.on.set(i, redo);
                if (redo) { n++; if (first < 0) first = i; }
            }
            model.fireTableDataChanged();
            if (n == 0) { info("Non c'e' niente da rilanciare: tutti i passi risultano riusciti (o ancora in corso sul server)."); return; }
            Steps.Step fs = model.steps.get(first);
            int c = choose("Riparto dal passo " + (first + 1) + " (" + fs.file + "): " + n + " passi da eseguire, quelli gia' riusciti restano fuori.\n\nCome li eseguo?", "Autonomia sul server", "In primo piano", "Annulla");
            if (c == 0) doAutonomous();
            else if (c == 1) runSelected(false);
        }

        void runSelected(final boolean dry) {
            if (kit == null) { info("Genera prima il kit (scheda 2)."); return; }
            srcForm.read(src); tgtForm.read(tgt); saveSettings();
            final List<Integer> rows = new ArrayList<Integer>();
            for (int i = 0; i < model.steps.size(); i++) if (model.on.get(i)) rows.add(i);
            if (rows.isEmpty()) { info("Nessun passo selezionato."); return; }
            boolean needSrc = false, needTgt = false;
            for (int i : rows) { String s = model.steps.get(i).side; if (s.equals("SRC")) needSrc = true; if (s.equals("TGT")) needTgt = true; }
            if (needSrc && !src.pronto()) { info("Sorgente: compila host e utente SSH (scheda 1)."); return; }
            if (needTgt && !tgt.pronto()) { info("Target: compila host e utente SSH (scheda 1)."); return; }
            final boolean confirm = chkConfirm.isSelected();
            if (!dry && rows.size() > 1 && chkBg.isSelected()) {
                int ch = choose("Stai eseguendo " + rows.size() + " passi con la casella \"in background\".\n\n"
                    + "In questa modalita' ogni export/import gira sul server, ma i passi successivi li lancia questo programma: se lo chiudi, la sequenza si ferma dopo il passo in corso.\n\n"
                    + "Per lasciarla andare da sola anche a programma chiuso usa \"Esegui in autonomia sul server\".",
                    "Continua cosi'", "Annulla");
                if (ch != 0) return;
            }
            if (!dry) {
                boolean askSrc = false, askTgt = false;
                for (int i : rows) {
                    String f = model.steps.get(i).file;
                    if (f.matches("(20_export|25_export_extra|25_tgt_dblink)\\.sh") && pwSrc == null) askSrc = true;
                    if (f.matches("(50_import|55_import_extra)\\.sh") && pwTgt == null) askTgt = true;
                }
                if (askSrc || askTgt) credentialsDialog(true, true);
            }
            final Conn cs = copy(src), ct = copy(tgt);
            for (int i : rows) model.setStatus(i, "");
            async(dry ? "Anteprima" : "Esecuzione", new Runnable() { public void run() {
                append("\n==== " + (dry ? "Anteprima" : "Esecuzione") + " di " + rows.size() + " passi\n");
                for (int i : rows) {
                    if (session.isCancelled()) break;
                    Steps.Step st = model.steps.get(i);
                    final int row = i;
                    Conn c = st.side.equals("SRC") ? cs : ct;
                    if (st.isCompare()) {
                        if (dry) { append("[" + (i + 1) + "] confronto: scarica i risultati dai server e li confronta qui\n"); continue; }
                        if (confirm) {
                            int ch = choose("Passo " + (i + 1) + ": " + st.desc + "\n\nScarico i risultati dai due server e li confronto qui.", "Esegui", "Salta", "Interrompi");
                            if (ch != 0) { if (ch == 1) { setStatus(row, "saltato"); continue; } break; }
                        }
                        setStatus(row, "in corso...");
                        String r = st.file.equals("@conta") ? compareConta(cs, ct) : st.file.equals("@invalidi") ? compareInvalidi(cs, ct) : compareDeep(cs, ct);
                        setStatus(row, r);
                        continue;
                    }
                    if (dry) {
                        append("[" + (i + 1) + "] " + sideLabel(st.side) + "\n    " + String.join(" ", Session.stepCommand(c, st.side, kitDir, kit.dir, st.file)) + "\n");
                        continue;
                    }
                    if (confirm) {
                        int ch = choose("Passo " + (i + 1) + " di " + model.steps.size() + ": " + st.file + "\n" + st.desc + "\n\nDove: " + sideLabel(st.side)
                            + (st.interactive ? "\nChiederà una password o una conferma." : ""), "Esegui", "Salta", "Interrompi");
                        if (ch != 0) { if (ch == 1) { setStatus(row, "saltato"); continue; } break; }
                    }
                    if (!ensurePrepared(c, st.side)) { setStatus(row, "ERRORE copia kit"); break; }
                    setStatus(row, "in corso...");
                    state("Passo " + (i + 1) + " di " + model.steps.size() + ": " + st.file);
                    append("\n\u2550\u2550\u2550\u2550 [" + (i + 1) + "/" + model.steps.size() + "] " + st.file + " \u2014 " + sideLabel(st.side) + " \u2550\u2550\u2550\u2550\n");
                    final long t0 = System.currentTimeMillis();
                    boolean jobs = st.file.matches("(20_export|25_export_extra|50_import|55_import_extra)\\.sh");
                    boolean dp = jobs || st.file.matches("(36_tgt_ddl|56_tgt_grant_ruoli)\\.sh");
                    curSide = st.side;
                    if (jobs) {
                        int pc = preCheckJobs(c, st.side);
                        if (pc == 1) { setStatus(row, "saltato"); continue; }
                        if (pc == 2) { setStatus(row, "annullato"); break; }
                    }
                    boolean bg = chkBg.isSelected() && st.file.matches("(20_export|25_export_extra|50_import)\\.sh") && pwFor(st.side) != null;
                    if (!bg && chkBg.isSelected() && st.file.matches("(20_export|25_export_extra|50_import)\\.sh"))
                        append("(per il background serve la password nelle Credenziali: eseguo il passo in primo piano)\n");
                    int rc = 0;
                    String out = "";
                    if (bg) {
                        setStatus(row, "in background...");
                        Object[] r = runBackground(c, st);
                        rc = (Integer) r[0];
                        out = (String) r[1];
                        if (rc == -9) { setStatus(row, "in background sul server"); append("\nSmesso di seguire: il job continua sul server (Segui background per riprendere).\n"); break; }
                        if (rc == -8) bg = false;
                    }
                    if (!bg) {
                        synchronized (capture) { capture.setLength(0); }
                        capturing = true;
                        char[] known = pwFor(st.side);
                        if (known != null && st.file.matches("(20_export|25_export_extra|50_import)\\.sh")) {
                            append("(password gia' impostata: nessun prompt)\n");
                            rc = session.run(Session.pwCommand(c, st.side, kitDir, kit.dir, st.file), kitDir, new String(known));
                        } else {
                            rc = session.runStep(c, st.side, kitDir, kit.dir, st.file);
                        }
                        capturing = false;
                        if (session.isCancelled()) { setStatus(row, "annullato"); break; }
                        synchronized (capture) { out = capture.toString(); }
                    }
                    String stText = rc == 0 ? "OK" : "ERRORE " + rc;
                    if (dp) stText = dpStatus(rc, out, stText);
                    setStatus(row, stText);
                    long secs = (System.currentTimeMillis() - t0) / 1000;
                    StepLog.save(kitDir, st.file, stText, secs, out);
                    ErrorScan.Result er = ErrorScan.scan(out);
                    append("\n\u2500\u2500 esito " + st.file + ": " + stText + " in " + StepLog.dur(secs)
                        + (er.nReal() + er.nCasc() + er.nBen() > 0 ? "  |  errori: " + er.nReal() + " da controllare, " + er.nCasc() + " a cascata, " + er.nBen() + " attesi" : "") + "\n");
                    int shown = 0;
                    for (String cz : ErrorScan.causes(out)) { if (shown++ >= 5) { append("   ...altre cause nel Report errori\n"); break; } append("   causa probabile: " + (cz.length() > 140 ? cz.substring(0, 140) + "..." : cz) + "\n"); }
                    boolean warn = rc == 0 && (stText.startsWith("OK,") || stText.startsWith("CON "));
                    if (rc != 0 || warn) stepErrors.put(row, errorText(out)); else stepErrors.remove(row);
                    if (rc != 0) {
                        append("\n[il passo e' terminato con codice " + rc + "]\n");
                        int ch = chooseText("Passo con errori", "Il passo " + st.file + " e' terminato con errore (codice " + rc + "): " + stText
                            + ".\nQui sotto trovi gli errori; il log completo e' nella console e nel file " + logFile().getName() + ".",
                            stepErrors.get(row), "Continua comunque", "Interrompi", "Vedi il report");
                        if (ch == 2) { showReport(row); ch = choose("Continuare con i passi successivi?", "Continua", "Interrompi") == 0 ? 0 : 1; }
                        if (ch != 0) break;
                    }
                }
                int nOk = 0, nErr = 0;
                Map<String, String> saved = new KitState(kitDir).load();
                for (int i : rows) { String v = saved.get(model.steps.get(i).file); if (v == null) continue; if (v.startsWith("ERRORE") || v.startsWith("DIFFERENZE")) nErr++; else if (v.startsWith("OK") || v.equals("IDENTICO")) nOk++; }
                append("\n==== fine: " + nOk + " passi OK" + (nErr > 0 ? ", " + nErr + " CON ERRORI (doppio clic sulla riga del passo, o pulsante Report errori, per leggerli)" : "") + "\n");
                doneMsg = nErr > 0 ? "Finito con " + nErr + " passi in errore: doppio clic sulla riga per i dettagli" : "Finito";
                append("\n" + writeReport(rows));
            }});
        }

        void credentialsDialog(final boolean needSrc, final boolean needTgt) {
            try {
                onEdt(new Runnable() { public void run() {
                    JTextField ua = new JTextField(getField("DB_USER").isEmpty() ? "system" : getField("DB_USER"), 18);
                    String tu = getField("TGT_DB_USER");
                    JTextField ub = new JTextField(tu.isEmpty() ? ua.getText() : tu, 18);
                    JPasswordField a = new JPasswordField(18), b = new JPasswordField(18);
                    if (pwSrc != null) a.setText(new String(pwSrc));
                    if (pwTgt != null) b.setText(new String(pwTgt));
                    JPanel p = new JPanel(new GridBagLayout());
                    GridBagConstraints c = new GridBagConstraints();
                    c.anchor = GridBagConstraints.WEST; c.insets = new Insets(3, 4, 3, 4);
                    c.gridy = 0; c.gridx = 1; p.add(new JLabel("Utente"), c); c.gridx = 2; p.add(new JLabel("Password"), c);
                    c.gridy = 1; c.gridx = 0; p.add(new JLabel("<html><b>Sorgente</b> (export)</html>"), c); c.gridx = 1; p.add(ua, c); c.gridx = 2; p.add(a, c);
                    c.gridy = 2; c.gridx = 0; p.add(new JLabel("<html><b>Target</b> (import)</html>"), c); c.gridx = 1; p.add(ub, c); c.gridx = 2; p.add(b, c);
                    c.gridy = 3; c.gridx = 0; c.gridwidth = 3; c.insets = new Insets(10, 4, 2, 4);
                    p.add(new JLabel("<html><small>Le password restano solo in memoria fino alla chiusura del programma e non finiscono mai nei log.<br>"
                        + "Con la password impostata qui, export e import partono senza chiederla.<br>"
                        + "Se cambi un utente, il kit viene rigenerato (gli stati dei passi restano).</small></html>"), c);
                    int r = JOptionPane.showConfirmDialog(root, p, "Credenziali Data Pump", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
                    if (r == JOptionPane.OK_OPTION) {
                        wipe(pwSrc); pwSrc = a.getPassword().length == 0 ? null : a.getPassword();
                        wipe(pwTgt); pwTgt = b.getPassword().length == 0 ? null : b.getPassword();
                        String nu = ua.getText().trim().isEmpty() ? "system" : ua.getText().trim();
                        String nt = ub.getText().trim().equals(nu) ? "" : ub.getText().trim();
                        boolean changed = !nu.equals(getField("DB_USER").isEmpty() ? "system" : getField("DB_USER")) || !nt.equals(getField("TGT_DB_USER"));
                        setField("DB_USER", nu); setField("TGT_DB_USER", nt);
                        if (changed && kit != null) { doGenerate(false); append("Utenti Data Pump aggiornati: kit rigenerato, verra' ricopiato sui server.\n"); }
                    }
                    a.setText(""); b.setText("");
                    refreshCred();
                }});
            } catch (Exception ignored) { }
        }

        void refreshCred() {
            final String t = "Credenziali: sorgente " + (pwSrc != null ? "\u2713" : "\u2013") + "   target " + (pwTgt != null ? "\u2713" : "\u2013")
                + "   (utente " + (getField("DB_USER").isEmpty() ? "system" : getField("DB_USER"))
                + (getField("TGT_DB_USER").isEmpty() ? "" : " / " + getField("TGT_DB_USER")) + ")";
            SwingUtilities.invokeLater(new Runnable() { public void run() { credLbl.setText(t); } });
        }

        static void wipe(char[] c) { if (c != null) java.util.Arrays.fill(c, ' '); }

        File bgState() { return new File(kitDir, "bg_state.txt"); }

        void rememberBg(String step, String side) {
            List<String> l = readBg();
            String e = step + ";" + side;
            if (l.contains(e)) return;
            l.add(e);
            try { Env.writeText(bgState().toPath(), String.join("\n", l) + "\n"); } catch (java.io.IOException ignored) { }
        }

        List<String> readBg() {
            List<String> l = new ArrayList<String>();
            if (kitDir != null && bgState().isFile()) try { for (String x : Env.lines(Env.readText(bgState().toPath()))) if (x.contains(";")) l.add(x.trim()); } catch (java.io.IOException ignored) { }
            return l;
        }

        /** Riepilogo Data Pump dell'output di un passo: scrive il resoconto in console e restituisce il testo di stato. */
        String dpStatus(int rc, String out, String fallback) {
            ImportSummary sm = ImportSummary.parse(out);
            String stText = fallback;
            if (sm.jobFound || sm.hasCodes()) {
                append(sm.report());
                String t = sm.status();
                if (!t.isEmpty()) stText = rc == 0 ? t : t + " (codice " + rc + ")";
            }
            return stText;
        }

        /** Lancia un export/import staccato dal terminale e ne segue il log. Restituisce {codice, output}; codice -9 = ho smesso di seguire. */
        Object[] runBackground(Conn c, Steps.Step st) {
            char[] pw = pwFor(st.side);
            append("Avvio in background sul server: " + st.file + ". Puoi chiudere la finestra: il job resta in esecuzione (poi: Segui background).\n");
            int[] rc = new int[1];
            String out = session.capture(Session.bgCommand(c, st.side, kitDir, kit.dir, st.file), kitDir, new String(pw), rc);
            if (out.contains("GIA_IN_CORSO")) append("Questo passo e' gia' in corso sul server: mi riaggancio al suo log.\n");
            else if (rc[0] != 0 || !out.contains("AVVIATO")) { append(out + "\nLancio in background non riuscito (codice " + rc[0] + ").\n"); return new Object[] {rc[0] == 0 ? 1 : rc[0], out}; }
            else append(out);
            rememberBg(st.file, st.side);
            return followBg(c, st);
        }

        /** Segue il log di un passo in background finche' non finisce (o finche' non premi Annulla). */
        Object[] followBg(Conn c, Steps.Step st) {
            long off = 0;
            StringBuilder all = new StringBuilder();
            int fails = 0;
            append("Seguo il log ogni " + pollSeconds + " s. Annulla = smetto di seguire, il job continua sul server.\n");
            while (true) {
                int[] rc = new int[1];
                String out = session.capture(Session.pollCommand(c, kitDir, kit.dir, st.file, off), kitDir, null, rc);
                if (session.isCancelled()) return new Object[] {-9, all.toString()};
                int k = out.lastIndexOf("DPKIT_BG;");
                if (k < 0) {
                    if (fails++ % 5 == 0) append("(server non raggiungibile, riprovo: il job non e' toccato)\n");
                } else {
                    fails = 0;
                    String text = out.substring(0, k);
                    if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
                    String[] m = out.substring(k).trim().split(";");
                    if (m.length < 3) { append("Risposta inattesa dal server.\n"); return new Object[] {1, all.toString()}; }
                    text = text.replace("DPKIT_READY\n", "");
                    if (!text.isEmpty()) { all.append(text); append(text); }
                    try { off = Long.parseLong(m[2].trim()); } catch (NumberFormatException e) { /* resta l'offset precedente */ }
                    String stt = m[1].trim();
                    if (stt.equals("nokit")) { append("Cartella del kit non trovata sul server.\n"); return new Object[] {1, all.toString()}; }
                    if (!stt.equals("run")) {
                        int code; try { code = Integer.parseInt(stt); } catch (NumberFormatException e) { code = 1; }
                        append("\n[il job in background e' terminato con codice " + code + "]\n");
                        return new Object[] {code, all.toString()};
                    }
                }
                for (int i = 0; i < pollSeconds * 2 && !session.isCancelled(); i++) {
                    try { Thread.sleep(500); } catch (InterruptedException e) { return new Object[] {-9, all.toString()}; }
                }
                if (session.isCancelled()) return new Object[] {-9, all.toString()};
            }
        }

        void doFollow() {
            if (kit == null) { info("Genera prima il kit (scheda 2)."); return; }
            if (pipeMarker().isFile()) { followPipeAsync(); return; }
            final List<String> ent = readBg();
            if (ent.isEmpty()) { info("Nessun passo e' stato avviato in background da questo kit."); return; }
            srcForm.read(src); tgtForm.read(tgt); saveSettings();
            String pick = ent.get(ent.size() - 1);
            if (ent.size() > 1) {
                Object v = JOptionPane.showInputDialog(root, "Quale passo?", "Segui background", JOptionPane.QUESTION_MESSAGE, null, ent.toArray(), pick);
                if (v == null) return;
                pick = (String) v;
            }
            final String[] pe = pick.split(";");
            final Conn c = copy(pe[1].equals("SRC") ? src : tgt);
            if (!c.pronto()) { info("Compila host e utente SSH."); return; }
            int ri = -1;
            for (int i = 0; i < model.steps.size(); i++) if (model.steps.get(i).file.equals(pe[0])) ri = i;
            final int row = ri;
            final Steps.Step st = ri >= 0 ? model.steps.get(ri) : null;
            if (st == null) { info("Il passo " + pe[0] + " non e' piu' nel kit."); return; }
            async("Segui background", new Runnable() { public void run() {
                append("\n==== Seguo " + st.file + " su " + sideLabel(st.side) + "\n");
                setStatus(row, "in background...");
                Object[] r = followBg(c, st);
                int rc = (Integer) r[0];
                if (rc == -9) { setStatus(row, "in background sul server"); append("\nSmesso di seguire: il job continua sul server.\n"); return; }
                setStatus(row, dpStatus(rc, (String) r[1], rc == 0 ? "OK" : "ERRORE " + rc));
            }});
        }

        // ---------------------------------------------------------------- sequenza autonoma sul server

        File pipeMarker() { return new File(kitDir, "pipe_attivo.txt"); }

        static final java.util.regex.Pattern PIPE_NEEDS_SRC = java.util.regex.Pattern.compile("(20_export|25_export_extra|25_tgt_dblink)\\.sh");
        static final java.util.regex.Pattern PIPE_NEEDS_TGT = java.util.regex.Pattern.compile("(50_import|55_import_extra)\\.sh");

        void doAutonomous() {
            if (kit == null) { info("Genera prima il kit (scheda 2)."); return; }
            srcForm.read(src); tgtForm.read(tgt); saveSettings();
            if (pipeMarker().isFile()) { info("C'e' gia' una sequenza autonoma avviata per questo lavoro: usa \"Segui background\" per seguirla o \"Ferma sequenza\"."); return; }
            final List<String> steps = new ArrayList<String>();
            boolean needSrc = false, needTgt = false, confirmSteps = false;
            final List<Integer> rows = new ArrayList<Integer>();
            for (int i = 0; i < model.steps.size(); i++) {
                if (!model.on.get(i)) continue;
                Steps.Step st = model.steps.get(i);
                if (st.isCompare()) continue;                            // i confronti li fa il programma, a fine sequenza
                steps.add(st.side + ":" + st.file); rows.add(i);
                if (PIPE_NEEDS_SRC.matcher(st.file).matches()) needSrc = true;
                if (PIPE_NEEDS_TGT.matcher(st.file).matches()) needTgt = true;
                if (st.file.matches("(36_tgt_ddl|55_import_extra|56_tgt_grant_ruoli|90_pulizia_src|90_pulizia_tgt|95_rimuovi_src|95_rimuovi_tgt)\\.sh")) confirmSteps = true;
            }
            if (steps.isEmpty()) { info("Nessun passo selezionato."); return; }
            if (!src.pronto() || !tgt.pronto()) { info("Compila host e utente SSH."); return; }
            String host = getField("TGT_HOST"), sshUser = getField("SSH_USER").isEmpty() ? "oracle" : getField("SSH_USER");
            if (host.isEmpty()) { info("Manca TGT_HOST nella configurazione (scheda 2): serve al sorgente per raggiungere il target."); return; }
            if ((needSrc && pwSrc == null) || (needTgt && pwTgt == null)) {
                credentialsDialog(true, true);
                if ((needSrc && pwSrc == null) || (needTgt && pwTgt == null)) { info("Servono le password Data Pump: la sequenza autonoma non puo' chiederle mentre gira."); return; }
            }
            String conf = "s";
            if (confirmSteps) {
                int c = choose("Nella selezione ci sono passi che di solito chiedono conferma (DDL di profili/ruoli/utenti, grant, import extra).\nIn autonomia non c'e' nessuno che risponde: li applico?", "Applica", "Salta questi passi", "Annulla");
                if (c == 2 || c < 0) return;
                conf = c == 0 ? "s" : "n";
            }
            if (choose("Avvio sul server sorgente " + src.descrizione() + " una sequenza di " + steps.size() + " passi.\n\nContinua anche se chiudi il programma o perdi la connessione. " + (chkKeepGoing.isSelected() ? "Prosegue anche dopo errori, saltando solo i passi che dipendono da quello fallito." : "Si ferma al primo errore.") + "\n"
                + "Le password vanno al server una volta, restano solo in memoria del processo e non finiscono in log.\n\nPer tornare: scheda Lavori, \"Apri e continua\".", "Avvia", "Annulla") != 0) return;
            final Conn cs = copy(src), ct = copy(tgt);
            final String fconf = conf, fhost = host, fuser = sshUser, sp = pwSrc == null ? "" : new String(pwSrc), tp = pwTgt == null ? "" : new String(pwTgt);
            final List<String> fsteps = steps;
            final boolean fkeep = chkKeepGoing.isSelected();
            async("Sequenza autonoma", new Runnable() { public void run() {
                if (!ensurePrepared(cs, "SRC") || !ensurePrepared(ct, "TGT")) { append("Copia del kit non riuscita: sequenza non avviata.\n"); return; }
                // controllo preliminare dal sorgente: ssh verso il target, kit e binari Oracle
                int[] crc = new int[1];
                String chk = session.capture(Session.pipeCommand(cs, kitDir, kit.dir, java.util.Arrays.asList("check", fhost, fuser)), kitDir, null, crc);
                StringBuilder rep = new StringBuilder(); boolean bad = false, any = false;
                for (String line : chk.split("\\r?\\n")) {
                    if (!line.startsWith("DPKIT_CHK;")) continue;
                    String[] p = line.split(";", 3);
                    if (p.length < 3 || p[1].equals("FINE")) { if (p.length >= 2 && p[1].equals("FINE")) any = true; continue; }
                    rep.append(p[1].equals("OK") ? "  OK  " : p[1].equals("INFO") ? "  info  " : "  ERRORE  ").append(p[2]).append('\n');
                    if (p[1].equals("KO")) bad = true;
                }
                append("\nControllo preliminare:\n" + (rep.length() == 0 ? "  (nessuna risposta dal server)\n" : rep.toString()));
                if (!any || bad) {
                    int cc = chooseText("Controllo preliminare", any ? "Qualcosa non va: la sequenza si fermerebbe. Conviene sistemare prima." : "Il controllo non ha risposto (server raggiungibile? kit copiato?).",
                        rep.length() == 0 ? chk : rep.toString(), "Annulla", "Avvia comunque");
                    if (cc != 1) { append("Avvio annullato dopo il controllo preliminare.\n"); return; }
                }
                List<String> args = new ArrayList<String>();
                args.add("start"); args.add(fhost); args.add(fuser); args.add(fconf); args.add(fkeep ? "continua" : "ferma"); args.addAll(fsteps);
                int[] rc = new int[1];
                String out = session.capture(Session.pipeCommand(cs, kitDir, kit.dir, args), kitDir, sp + "\n" + tp, rc);
                if (out.contains("GIA_IN_CORSO")) { append("Una sequenza e' gia' in corso sul server: mi aggancio.\n"); }
                else if (rc[0] != 0 || !out.contains("AVVIATA")) { append(out + "\nAvvio non riuscito (codice " + rc[0] + ").\n"); return; }
                else append("Sequenza avviata sul server sorgente. " + out.trim() + "\n");
                try { Env.writeText(pipeMarker().toPath(), new java.util.Date() + "\n"); } catch (IOException ignored) { }
                for (int r : rows) setStatus(r, "in coda (server)");
                refreshJobs();
                followPipe(cs);
            }});
        }

        void followPipeAsync() {
            srcForm.read(src); saveSettings();
            final Conn cs = copy(src);
            if (!cs.pronto()) { info("Compila host e utente SSH."); return; }
            async("Segui sequenza autonoma", new Runnable() { public void run() { followPipe(cs); } });
        }

        /** Segue la sequenza autonoma: aggiorna lo stato dei passi dal server e mostra il log. Annulla = smetto di seguire. */
        void followPipe(Conn cs) {
            long off = 0;
            StringBuilder all = new StringBuilder();
            Map<String, String> last = new java.util.HashMap<String, String>();
            int fails = 0;
            append("\n==== Seguo la sequenza autonoma sul server ogni " + pollSeconds + " s. Annulla = smetto di seguire: la sequenza continua.\n");
            while (true) {
                int[] rc = new int[1];
                String out = session.capture(Session.pipeCommand(cs, kitDir, kit.dir, java.util.Arrays.asList("poll", String.valueOf(off))), kitDir, null, rc);
                if (session.isCancelled()) { append("\nSmesso di seguire: la sequenza continua sul server (Segui background per riprendere).\n"); return; }
                int k = out.lastIndexOf("DPKIT_PIPE;");
                if (k < 0) { if (fails++ % 5 == 0) append("(server non raggiungibile, riprovo: la sequenza non e' toccata)\n"); }
                else {
                    fails = 0;
                    String[] m = out.substring(k).trim().split(";");
                    StringBuilder text = new StringBuilder();
                    for (String line : out.substring(0, k).split("\\r?\\n", -1)) {
                        if (line.startsWith("DPKIT_ST;")) {
                            String[] p = line.split(";", 3);
                            if (p.length == 3 && !p[2].equals(last.get(p[1]))) {
                                last.put(p[1], p[2]);
                                for (int i = 0; i < model.steps.size(); i++) if (model.steps.get(i).file.equals(p[1])) setStatus(i, p[2]);
                            }
                        } else text.append(line).append('\n');
                    }
                    String t = text.toString();
                    if (t.endsWith("\n\n")) t = t.substring(0, t.length() - 1);
                    if (!t.trim().isEmpty()) { all.append(t); append(t); collectPipeErrors(all.toString()); }   // l'output di ogni passo resta consultabile gia' durante la sequenza
                    if (m.length >= 3) try { off = Long.parseLong(m[2].trim()); } catch (NumberFormatException e) { /* resta l'offset */ }
                    String stt = m.length >= 2 ? m[1].trim() : "run";
                    if (!stt.equals("run")) {
                        pipeMarker().delete();
                        if (stt.equals("nessuna") || stt.equals("interrotta")) append("\n[la sequenza non risulta in esecuzione sul server: " + stt + "]\n");
                        else append("\n==== sequenza finita con codice " + stt + "\n");
                        collectPipeErrors(all.toString());
                        List<Integer> rws = new ArrayList<Integer>();
                        Map<String, String> sv = new KitState(kitDir).load();
                        for (int i = 0; i < model.steps.size(); i++) if (sv.containsKey(model.steps.get(i).file)) rws.add(i);
                        append("\n" + writeReport(rws));
                        doneMsg = stt.equals("0") ? "Sequenza completata" : "Sequenza finita con passi in errore o saltati: doppio clic sul passo per i dettagli";
                        refreshJobs();
                        return;
                    }
                }
                for (int i = 0; i < pollSeconds * 2 && !session.isCancelled(); i++) {
                    try { Thread.sleep(500); } catch (InterruptedException e) { return; }
                }
                if (session.isCancelled()) { append("\nSmesso di seguire: la sequenza continua sul server.\n"); return; }
            }
        }

        /** Divide il log della sequenza per passo (righe "==== PASSO x"), salva l'output di ciascuno e memorizza gli errori dei passi non riusciti. */
        void collectPipeErrors(String log) {
            String[] parts = log.split("(?m)^==== PASSO ");
            Map<String, String> saved = new KitState(kitDir).load();
            java.util.regex.Pattern esito = java.util.regex.Pattern.compile("---- esito \\S+: (.*) in (\\d+)s ----");
            for (String part : parts) {
                java.util.regex.Matcher fm = java.util.regex.Pattern.compile("^(\\S+?):?\\s").matcher(part);
                if (!fm.find()) continue;
                String file = fm.group(1);
                int row = -1;
                for (int i = 0; i < model.steps.size(); i++) if (model.steps.get(i).file.equals(file)) row = i;
                if (row < 0) continue;
                String v = saved.get(file);
                long secs = -1;
                java.util.regex.Matcher em = esito.matcher(part);
                if (em.find()) { v = em.group(1); secs = Long.parseLong(em.group(2)); }
                StepLog.save(kitDir, file, v == null ? "" : v, secs, part);
                if (v != null && (v.startsWith("ERRORE") || v.startsWith("CON "))) stepErrors.put(row, errorText(part));
            }
        }

        // ---------------------------------------------------------------- pulizia a fine lavoro

        /** Seleziona solo i passi 95 (file del job, cartella dump, directory object) e li esegue in primo piano, uno alla volta, con conferma. */
        void cleanupWizard() {
            if (kit == null) { info("Apri prima un lavoro."); return; }
            int first = -1;
            for (int i = 0; i < model.steps.size(); i++) {
                boolean is95 = model.steps.get(i).file.startsWith("95_rimuovi_");
                model.on.set(i, is95);
                if (is95 && first < 0) first = i;
            }
            model.fireTableDataChanged();
            if (first < 0) { info("Questo kit non ha i passi di pulizia (95): rigenera il kit con la versione 3.1 o successiva."); return; }
            int c = choose("Pulizia a fine lavoro, passo per passo (ogni cancellazione chiede conferma nella console):\n\n"
                + " 1. SORGENTE: file del job (dump, DDL con hash delle password, log), cartella del dump se l'ha creata il toolkit e se e' vuota, directory object\n"
                + " 2. TARGET: la stessa cosa sul target\n\n"
                + "Una cartella con dentro altri file non viene mai rimossa.\n"
                + "Fallo solo dopo aver controllato che l'import e i confronti siano andati bene.\n\n"
                + "Dopo, con Altro > \"Rimuovi il kit dai server\", puoi togliere anche gli script copiati sui server.", "Avvia la pulizia", "Annulla");
            if (c == 0) runSelected(false);
        }

        /** Toglie dai server raggiunti via SSH la cartella del kit copiata da prepare() (script, esiti e log del lavoro sul server). */
        void removeServerKit() {
            if (kit == null || kitDir == null) { info("Apri prima un lavoro."); return; }
            if (!kit.dir.matches("kit_[A-Za-z0-9_.-]+")) { info("Il nome del kit non e' quello atteso: non cancello niente."); return; }
            srcForm.read(src); tgtForm.read(tgt);
            final Conn cs = copy(src), ct = copy(tgt);
            if (!cs.ssh && !ct.ssh) {
                info("Sorgente e target sono 'questo computer': il kit non e' stato copiato altrove, e' la cartella del lavoro.\nPer eliminarlo usa \"Elimina lavoro\" nella pagina Lavori.");
                return;
            }
            StringBuilder where = new StringBuilder();
            if (cs.ssh) where.append("\n - sorgente ").append(cs.target());
            if (ct.ssh) where.append("\n - target ").append(ct.target());
            if (choose("Rimuovo ~/" + kit.dir + " dai server raggiunti via SSH:" + where
                + "\n\nContiene gli script copiati e i log di esecuzione sul server. I dump e le cartelle Data Pump non vengono toccati.\n"
                + "Assicurati che nessuna sequenza in autonomia sia ancora in corso.", "Rimuovi", "Annulla") != 0) return;
            final String name = kit.dir;
            async("Rimozione del kit dai server", new Runnable() { public void run() {
                for (Conn c : new Conn[] {cs, ct}) {
                    if (!c.ssh) continue;
                    int[] rc = new int[1];
                    session.capture(c.sshCmd(false, "rm -rf ~/" + name), kitDir, null, rc);
                    append(rc[0] == 0 ? "Kit rimosso da " + c.target() + ".\n" : "Rimozione non riuscita su " + c.target() + " (codice " + rc[0] + ").\n");
                }
                prepared.clear();
            }});
        }

        /** Elimina da questo computer la cartella di un lavoro (config, log, report): solo se e' dentro la cartella di lavoro. */
        void deleteSelectedJob() {
            int r = jobsTable.getSelectedRow();
            if (r < 0 || r >= jobDirs.size()) { info("Seleziona prima un lavoro dall'elenco."); return; }
            File d = jobDirs.get(r);
            try {
                File par = d.getCanonicalFile().getParentFile();
                if (par == null || !par.equals(workDir.getCanonicalFile()) || !new File(d, "config.usato.env").isFile()) {
                    info("Non cancello questa cartella: non e' un lavoro della cartella di lavoro corrente."); return;
                }
            } catch (IOException e) { info("Errore: " + e.getMessage()); return; }
            if (new File(d, "pipe_attivo.txt").isFile()
                && choose("Questo lavoro risulta con una sequenza autonoma sul server ancora attiva. Lo elimino lo stesso?", "Elimina", "Annulla") != 0) return;
            if (choose("Elimino il lavoro " + d.getName() + " da questo computer?\n\nSi perdono config, log, report e risultati dei confronti di questo kit.\n"
                + "Le cartelle Data Pump sui server non vengono toccate: per quelle usa la pulizia a fine lavoro (Altro nella pagina Esegui).", "Elimina", "Annulla") != 0) return;
            try {
                java.nio.file.Files.walkFileTree(d.toPath(), new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                    @Override public java.nio.file.FileVisitResult visitFile(java.nio.file.Path f, java.nio.file.attribute.BasicFileAttributes a) throws IOException {
                        java.nio.file.Files.delete(f); return java.nio.file.FileVisitResult.CONTINUE;
                    }
                    @Override public java.nio.file.FileVisitResult postVisitDirectory(java.nio.file.Path dir, IOException e) throws IOException {
                        java.nio.file.Files.delete(dir); return java.nio.file.FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) { info("Eliminazione non riuscita: " + e.getMessage()); refreshJobs(); return; }
            append("Lavoro eliminato: " + d.getName() + "\n");
            if (d.equals(kitDir)) {
                kit = null; kitDir = null; prepared.clear(); stepErrors.clear();
                model.set(new ArrayList<Steps.Step>());
                kitLabel.setText("Nessun kit generato.");
            }
            refreshJobs();
        }

        void doStopPipe() {
            if (kit == null) { info("Apri prima un lavoro."); return; }
            srcForm.read(src); saveSettings();
            final Conn cs = copy(src);
            if (!cs.pronto()) { info("Compila host e utente SSH."); return; }
            if (choose("Fermo la sequenza autonoma sul server?\nI job Data Pump gia' partiti continuano: li gestisci con Stato job / Riaggancia.", "Ferma", "Annulla") != 0) return;
            async("Ferma sequenza", new Runnable() { public void run() {
                int[] rc = new int[1];
                String out = session.capture(Session.pipeCommand(cs, kitDir, kit.dir, java.util.Arrays.asList("stop")), kitDir, null, rc);
                append(out.contains("FERMATA") ? "Sequenza fermata sul server.\n" : "Nessuna sequenza in corso sul server.\n");
                pipeMarker().delete();
                refreshJobs();
            }});
        }

        /** Esegue _jobs.sql sul lato indicato e ne restituisce l'elenco dei job; null se non e' riuscito. */
        JobsInfo queryJobs(Conn c, String side) {
            if (!ensurePrepared(c, side)) return null;
            synchronized (capture) { capture.setLength(0); }
            capturing = true;
            int rc = session.runStep(c, side, kitDir, kit.dir, "_jobs.sql");
            capturing = false;
            String out;
            synchronized (capture) { out = capture.toString(); }
            JobsInfo ji = JobsInfo.parse(out);
            return rc == 0 && ji.complete ? ji : null;
        }

        /** Prima di un export/import: c'e' gia' un job in corso? 0 = continua, 1 = salta il passo, 2 = interrompi. */
        int preCheckJobs(Conn c, String side) {
            append("Controllo i job Data Pump gia' presenti su " + (side.equals("SRC") ? "sorgente" : "target") + " ...\n");
            JobsInfo ji = queryJobs(c, side);
            if (ji == null) { append("(controllo non riuscito: continuo senza)\n"); return 0; }
            List<JobsInfo.DpJob> run = ji.running(), stop = ji.stopped();
            if (!stop.isEmpty()) append("Nota: " + stop.size() + " job fermi (NOT RUNNING): " + stop + ". Se sono residui vecchi vanno rimossi, altrimenti si possono riprendere con Riaggancia.\n");
            if (run.isEmpty()) { append("Nessun job in corso.\n"); return 0; }
            StringBuilder b = new StringBuilder();
            for (JobsInfo.DpJob j : run) b.append("  ").append(j).append('\n');
            append("ATTENZIONE: ci sono gia' job Data Pump in corso:\n" + b);
            int ch = choose("Ci sono gia' job Data Pump in corso sul " + (side.equals("SRC") ? "SORGENTE" : "TARGET") + ":\n\n" + b
                + "\nSe una disconnessione ha interrotto il programma, il job sul server sta ancora girando: usa Riaggancia invece di rilanciare.",
                "Lancia comunque", "Salta il passo", "Interrompi");
            return ch == 0 ? 0 : ch == 1 ? 1 : 2;
        }

        String sideChoice(String what) {
            int ch = choose(what + ": su quale server?", "Sorgente", "Target", "Annulla");
            return ch == 0 ? "SRC" : ch == 1 ? "TGT" : null;
        }

        void doJobs() {
            if (kit == null) { info("Genera prima il kit (scheda 2)."); return; }
            srcForm.read(src); tgtForm.read(tgt); saveSettings();
            final String side = sideChoice("Stato job");
            if (side == null) return;
            final Conn c = copy(side.equals("SRC") ? src : tgt);
            if (!c.pronto()) { info("Compila host e utente SSH."); return; }
            async("Stato job", new Runnable() { public void run() {
                append("\n==== Stato job Data Pump su " + sideLabel(side) + "\n");
                JobsInfo ji = queryJobs(c, side);
                append(ji == null ? "\nNon sono riuscito a leggere i job (vedi sopra).\n" : "\n" + ji.jobs.size() + " job trovati.\n");
            }});
        }

        void doAttach() {
            if (kit == null) { info("Genera prima il kit (scheda 2)."); return; }
            srcForm.read(src); tgtForm.read(tgt); saveSettings();
            final String side = sideChoice("Riaggancia");
            if (side == null) return;
            final Conn c = copy(side.equals("SRC") ? src : tgt);
            if (!c.pronto()) { info("Compila host e utente SSH."); return; }
            final String user = getField("DB_USER").isEmpty() ? "system" : getField("DB_USER");
            final String tns = getField(side.equals("SRC") ? "SRC_TNS" : "TGT_TNS");
            async("Riaggancia", new Runnable() { public void run() {
                append("\n==== Riaggancia a un job su " + sideLabel(side) + "\n");
                JobsInfo ji = queryJobs(c, side);
                if (ji == null) { append("Non riesco a leggere i job.\n"); return; }
                if (ji.jobs.isEmpty()) { append("Nessun job Data Pump da riagganciare.\n"); return; }
                JobsInfo.DpJob pick = ji.jobs.get(0);
                if (ji.jobs.size() > 1) {
                    final Object[] opts = ji.jobs.toArray();
                    final Object[] sel = new Object[1];
                    try { onEdt(new Runnable() { public void run() {
                        sel[0] = JOptionPane.showInputDialog(root, "Quale job?", "Riaggancia", JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
                    }}); } catch (Exception e) { return; }
                    if (sel[0] == null) return;
                    pick = (JobsInfo.DpJob) sel[0];
                }
                String conn = tns.isEmpty() ? user : user + "@" + tns;
                append("Mi aggancio a " + pick.full() + " con " + pick.tool() + " (chiede la password). EXIT_CLIENT lascia il job in esecuzione.\n");
                java.util.List<String> args = new ArrayList<String>(java.util.Arrays.asList(pick.tool(), conn, "attach=" + pick.full()));
                synchronized (capture) { capture.setLength(0); }
                int rc = session.run(Session.rawCommand(c, side, kitDir, kit.dir, args), kitDir);
                append("\n[riaggancio terminato, codice " + rc + "; il job sul server non e' stato fermato]\n");
            }});
        }

        Conn copy(Conn c) {
            Conn n = new Conn();
            n.ssh = c.ssh; n.host = c.host; n.user = c.user; n.sid = c.sid; n.home = c.home; n.pdb = c.pdb; n.schemi = c.schemi;
            return n;
        }

        boolean ensurePrepared(Conn c, String side) {
            String key = side + "|" + (kit == null ? "" : kit.dir) + "|" + c.target() + "|" + c.sid + "|" + c.home + "|" + c.pdb;
            if (prepared.contains(key)) return true;
            if (!c.ssh && Session.isWindows()) { append("Il modo 'questo computer' funziona solo su Linux: usa SSH.\n"); return false; }
            boolean ok = session.prepare(c, side, kitDir, kit.dir);
            if (ok) prepared.add(key);
            return ok;
        }

        void setStatus(final int row, final String s) {
            if (kitDir != null && row >= 0 && row < model.steps.size()) new KitState(kitDir).put(model.steps.get(row).file, s);
            SwingUtilities.invokeLater(new Runnable() { public void run() { model.setStatus(row, s); } });
        }

        // ---------------------------------------------------------------- confronti

        String compareConta(Conn cs, Conn ct) {
            if (!ensurePrepared(cs, "SRC") || !ensurePrepared(ct, "TGT")) return "ERRORE";
            if (!session.fetch(cs, kitDir, kit.dir, "conta_src.txt")) { append("Manca conta_src.txt: esegui prima 60_verifica_src.sql.\n"); return "ERRORE manca src"; }
            if (!session.fetch(ct, kitDir, kit.dir, "conta_tgt.txt")) { append("Manca conta_tgt.txt: esegui prima 61_verifica_tgt.sql.\n"); return "ERRORE manca tgt"; }
            try {
                String a = Env.readText(new File(kitDir, "conta_src.txt").toPath()), b = Env.readText(new File(kitDir, "conta_tgt.txt").toPath());
                a = applyRemap(a, getField("REMAP_SCHEMA"));
                Compare.Report r = Compare.conta(a, b);
                append("\n=== Confronto conteggi righe\n" + r.text);
                return r.identical ? "IDENTICO" : "DIFFERENZE";
            } catch (IOException e) { append("Errore: " + e.getMessage() + "\n"); return "ERRORE"; }
        }

        String compareInvalidi(Conn cs, Conn ct) {
            if (!ensurePrepared(cs, "SRC") || !ensurePrepared(ct, "TGT")) return "ERRORE";
            if (!session.fetch(cs, kitDir, kit.dir, "invalidi_src.txt")) { append("Manca invalidi_src.txt: esegui prima 60_verifica_src.sql.\n"); return "ERRORE manca src"; }
            if (!session.fetch(ct, kitDir, kit.dir, "invalidi_tgt.txt")) { append("Manca invalidi_tgt.txt: esegui prima 61_verifica_tgt.sql (dopo 70_post_import.sql, che ricompila).\n"); return "ERRORE manca tgt"; }
            try {
                String a = Env.readText(new File(kitDir, "invalidi_src.txt").toPath()), b = Env.readText(new File(kitDir, "invalidi_tgt.txt").toPath());
                a = applyRemap(a, getField("REMAP_SCHEMA"));
                Compare.Report r = Compare.invalidi(a, b);
                append("\n" + r.text);
                return r.identical ? "IDENTICO" : "DIFFERENZE: nuovi invalidi";
            } catch (IOException e) { append("Errore: " + e.getMessage() + "\n"); return "ERRORE"; }
        }

        /** Con REMAP_SCHEMA i nomi nel sorgente vanno portati ai nomi del target prima del confronto. */
        static String applyRemap(String text, String remap) {
            if (remap.isEmpty()) return text;
            StringBuilder out = new StringBuilder();
            for (String line : Env.lines(text)) {
                for (String p : remap.replace(',', ' ').trim().split("\\s+")) {
                    int i = p.indexOf(':');
                    if (i > 0 && line.startsWith(p.substring(0, i) + ".")) { line = p.substring(p.lastIndexOf(':') + 1) + line.substring(i); break; }
                }
                out.append(line).append('\n');
            }
            return out.toString();
        }

        String compareDeep(Conn cs, Conn ct) {
            if (!getField("REMAP_SCHEMA").isEmpty()) append("Nota: con REMAP_SCHEMA i nomi di struttura e hash differiscono: il confronto profondo va letto a mano.\n");
            if (!ensurePrepared(cs, "SRC") || !ensurePrepared(ct, "TGT")) return "ERRORE";
            boolean all = true, same = true;
            String[] pair = {"struttura", "hash"};
            for (String t : pair) {
                boolean a = session.fetch(cs, kitDir, kit.dir, t + "_src.txt"), b = session.fetch(ct, kitDir, kit.dir, t + "_tgt.txt");
                if (!a || !b) { append("Mancano " + t + "_src.txt / " + t + "_tgt.txt: esegui prima i passi 63/64.\n"); all = false; continue; }
                try {
                    Compare.Report r = Compare.profondo(t, Env.readText(new File(kitDir, t + "_src.txt").toPath()), Env.readText(new File(kitDir, t + "_tgt.txt").toPath()));
                    append("\n" + r.text);
                    if (!r.identical) same = false;
                } catch (IOException e) { append("Errore: " + e.getMessage() + "\n"); all = false; }
            }
            return !all ? "ERRORE file mancanti" : same ? "IDENTICO" : "DIFFERENZE";
        }
    }
}
