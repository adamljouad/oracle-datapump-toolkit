package dpkit;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.ButtonModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;

/** Aspetto dell'interfaccia: palette, font, bottoni piatti, card, chip di stato, barre di scorrimento sottili. Solo Swing standard (Java 8). */
final class Theme {
    private Theme() {}

    static final Color BG = new Color(0xF3F5F9), SURFACE = Color.WHITE, SIDEBAR = new Color(0x0F172A), SIDEBAR_HI = new Color(0x1E293B),
        SIDEBAR_TXT = new Color(0xCBD5E1), SIDEBAR_MUTED = new Color(0x64748B), ACCENT = new Color(0x2563EB), ACCENT_DK = new Color(0x1D4ED8),
        ACCENT_LT = new Color(0xDBEAFE), TEXT = new Color(0x0F172A), MUTED = new Color(0x64748B), BORDER = new Color(0xE2E8F0),
        ROW_ALT = new Color(0xF8FAFC), OK = new Color(0x15803D), OK_BG = new Color(0xDCFCE7), WARN = new Color(0xB45309), WARN_BG = new Color(0xFEF3C7),
        ERR = new Color(0xB91C1C), ERR_BG = new Color(0xFEE2E2), INFO = new Color(0x1D4ED8), INFO_BG = new Color(0xDBEAFE),
        NEUTRAL = new Color(0x475569), NEUTRAL_BG = new Color(0xE2E8F0), CONSOLE_BG = new Color(0x0B1220), CONSOLE_FG = new Color(0xD6E2F0);

    private static String family = "Dialog";
    private static String mono = Font.MONOSPACED;

    static Font font(float size, int style) { return new Font(family, style, 1).deriveFont(style, size); }
    static Font monoFont(float size) { return new Font(mono, Font.PLAIN, 1).deriveFont(Font.PLAIN, size); }

    private static String pick(String[] wanted, String dflt) {
        Set<String> have = new HashSet<String>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String w : wanted) if (have.contains(w)) return w;
        return dflt;
    }

    /** Da chiamare una volta, prima di creare i componenti. */
    static void install() {
        try {
            for (UIManager.LookAndFeelInfo i : UIManager.getInstalledLookAndFeels())
                if ("Nimbus".equals(i.getName())) { UIManager.setLookAndFeel(i.getClassName()); break; }
        } catch (Exception ignored) { /* resta l'aspetto standard */ }
        family = pick(new String[] {"Inter", "Segoe UI", "SF Pro Text", "Helvetica Neue", "Roboto", "Open Sans", "Noto Sans", "Ubuntu", "DejaVu Sans"}, "Dialog");
        mono = pick(new String[] {"JetBrains Mono", "Cascadia Mono", "Consolas", "Menlo", "DejaVu Sans Mono", "Liberation Mono"}, Font.MONOSPACED);
        UIManager.put("defaultFont", font(13f, Font.PLAIN));
        UIManager.put("control", BG);
        UIManager.put("nimbusBase", new Color(0x334155));
        UIManager.put("nimbusBlueGrey", new Color(0x94A3B8));
        UIManager.put("nimbusFocus", ACCENT);
        UIManager.put("nimbusSelectionBackground", ACCENT);
        UIManager.put("nimbusLightBackground", Color.WHITE);
        UIManager.put("text", TEXT);
        UIManager.put("Panel.background", BG);
        UIManager.put("OptionPane.background", BG);
        UIManager.put("TextField.background", Color.WHITE);
        UIManager.put("ToolTip[Enabled].backgroundPainter", null);
        UIManager.put("ToolTip.background", new Color(0x1E293B));
        UIManager.put("ToolTip.foreground", Color.WHITE);
        UIManager.put("ToolTip.border", BorderFactory.createEmptyBorder(5, 8, 5, 8));
    }

    // ------------------------------------------------------------------ bottoni

    static final String KIND = "dpkit.kind";

    static JButton button(String text, String kind) {
        JButton b = new JButton(text);
        return style(b, kind);
    }

    static <T extends AbstractButton> T style(T b, String kind) {
        b.putClientProperty(KIND, kind);
        b.setUI(new FlatButtonUI());
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setFocusPainted(false);
        b.setRolloverEnabled(true);
        b.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        b.setFont(font(13f, "primary".equals(kind) ? Font.BOLD : Font.PLAIN));
        b.setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 14));
        return b;
    }

    static final class FlatButtonUI extends BasicButtonUI {
        @Override public void paint(Graphics g, JComponent c) {
            AbstractButton b = (AbstractButton) c;
            ButtonModel m = b.getModel();
            String kind = String.valueOf(b.getClientProperty(KIND));
            boolean on = b.isEnabled(), hover = on && m.isRollover(), down = on && (m.isArmed() || m.isPressed());
            Color fill, line = null, fg;
            if ("primary".equals(kind)) { fill = down ? new Color(0x1E40AF) : hover ? ACCENT_DK : ACCENT; fg = Color.WHITE; }
            else if ("danger".equals(kind)) { fill = down ? new Color(0xFECACA) : hover ? ERR_BG : Color.WHITE; line = new Color(0xFCA5A5); fg = ERR; }
            else if ("ghost".equals(kind)) { fill = down ? ACCENT_LT : hover ? new Color(0xEFF4FF) : null; fg = ACCENT_DK; }
            else if ("side".equals(kind)) { fill = down ? SIDEBAR_HI : hover ? SIDEBAR_HI : null; line = new Color(0x334155); fg = SIDEBAR_TXT; }
            else if ("sidedanger".equals(kind)) { fill = down || hover ? new Color(0x3B1218) : null; line = new Color(0x7F1D1D); fg = new Color(0xFCA5A5); }
            else { fill = down ? new Color(0xE2E8F0) : hover ? new Color(0xF1F5F9) : Color.WHITE; line = new Color(0xCBD5E1); fg = TEXT; }
            if (!on) {
                if ("primary".equals(kind)) fill = new Color(0x93B4F5);
                else if (fill != null) fill = kind.startsWith("side") ? null : new Color(0xF8FAFC);
                fg = "primary".equals(kind) ? Color.WHITE : kind.startsWith("side") ? SIDEBAR_MUTED : new Color(0x94A3B8);
                if (line != null) line = kind.startsWith("side") ? new Color(0x1E293B) : new Color(0xE2E8F0);
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = c.getWidth(), h = c.getHeight();
            if (fill != null) { g2.setColor(fill); g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 10, 10)); }
            if (line != null) { g2.setColor(line); g2.setStroke(new BasicStroke(1f)); g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 10, 10)); }
            g2.dispose();
            c.setForeground(fg);
            super.paint(g, c);
        }
        @Override protected void paintText(Graphics g, JComponent c, java.awt.Rectangle r, String text) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(c.getFont()); g2.setColor(c.getForeground());
            FontMetrics fm = g2.getFontMetrics();
            javax.swing.plaf.basic.BasicGraphicsUtils.drawStringUnderlineCharAt(g2, text, -1, r.x, r.y + fm.getAscent());
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ bordi

    /** Card bianca con angoli arrotondati e, se c'e', un titolo in alto. */
    static final class CardBorder extends AbstractBorder {
        final String title; final Color accent; final int pad;
        CardBorder(String title, Color accent) { this(title, accent, -1); }
        CardBorder(String title, Color accent, int pad) { this.title = title; this.accent = accent; this.pad = pad; }
        @Override public Insets getBorderInsets(Component c) { return pad >= 0 ? new Insets(pad, pad, pad, pad) : new Insets(title == null ? 14 : 38, 16, 14, 16); }
        @Override public Insets getBorderInsets(Component c, Insets i) { Insets n = getBorderInsets(c); i.set(n.top, n.left, n.bottom, n.right); return i; }
        @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setColor(SURFACE); g2.fill(new RoundRectangle2D.Float(x, y, w - 1, h - 1, 14, 14));
            g2.setColor(BORDER); g2.draw(new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, w - 1, h - 1, 14, 14));
            if (title != null) {
                int tx = x + 16;
                if (accent != null) { g2.setColor(accent); g2.fill(new RoundRectangle2D.Float(x + 16, y + 15, 4, 16, 3, 3)); tx = x + 26; }
                g2.setColor(TEXT); g2.setFont(font(13.5f, Font.BOLD));
                g2.drawString(title, tx, y + 28);
            }
            g2.dispose();
        }
    }

    static Border card(String title, Color accent) { return new CardBorder(title, accent); }
    /** Card con bordo stretto: per tabelle e contenuti che riempiono tutta la card. */
    static Border cardFlat() { return new CardBorder(null, null, 3); }

    /** Divisore sottile con una maniglia, invece di quello standard. */
    static void flatSplit(javax.swing.JSplitPane sp) {
        sp.setBorder(null);
        sp.setDividerSize(10);
        sp.setUI(new javax.swing.plaf.basic.BasicSplitPaneUI() {
            @Override public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider() {
                return new javax.swing.plaf.basic.BasicSplitPaneDivider(this) {
                    @Override public void paint(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(BG); g2.fillRect(0, 0, getWidth(), getHeight());
                        g2.setColor(new Color(0xCBD5E1));
                        if (getWidth() > getHeight()) g2.fill(new RoundRectangle2D.Float(getWidth() / 2 - 22, getHeight() / 2 - 1.5f, 44, 3, 3, 3));
                        else g2.fill(new RoundRectangle2D.Float(getWidth() / 2 - 1.5f, getHeight() / 2 - 22, 3, 44, 3, 3));
                        g2.dispose();
                    }
                };
            }
        });
    }

    static Border fieldBorder() {
        return BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0xCBD5E1)), BorderFactory.createEmptyBorder(5, 8, 5, 8));
    }

    // ------------------------------------------------------------------ chip di stato

    /** {testo, colore testo, colore sfondo} per uno stato di passo, oppure null se non c'e' nulla da mostrare. */
    static Object[] statusStyle(String st) {
        if (st == null || st.isEmpty()) return null;
        if (st.equals("OK") || st.equals("IDENTICO")) return new Object[] {st, OK, OK_BG};
        if (st.startsWith("OK,") || st.startsWith("CON ")) return new Object[] {st, WARN, WARN_BG};
        if (st.startsWith("ERRORE") || st.startsWith("DIFFERENZE")) return new Object[] {st, ERR, ERR_BG};
        if (st.startsWith("in corso") || st.startsWith("in background") || st.startsWith("in coda")) return new Object[] {st, INFO, INFO_BG};
        if (st.startsWith("saltato") || st.startsWith("interrotto") || st.startsWith("annullato")) return new Object[] {st, NEUTRAL, NEUTRAL_BG};
        return new Object[] {st, NEUTRAL, NEUTRAL_BG};
    }

    /** Cella di tabella con un "chip" colorato: usata per lo stato dei passi, dei lavori e per il lato SORGENTE/TARGET. */
    static final class ChipRenderer extends JComponent implements TableCellRenderer {
        private String text = ""; private Color fg = TEXT, bg = null, rowBg = SURFACE;
        private boolean mono;
        ChipRenderer(boolean mono) { this.mono = mono; }
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            String s = v == null ? "" : v.toString();
            Object[] st = statusStyle(s);
            if (t.getClientProperty("dpkit.sideChips") != null && (c == (Integer) t.getClientProperty("dpkit.sideChips"))) {
                if (s.equals("SORGENTE")) st = new Object[] {s, INFO, INFO_BG}; else if (s.equals("TARGET")) st = new Object[] {s, WARN, WARN_BG}; else st = s.isEmpty() ? null : new Object[] {s, NEUTRAL, NEUTRAL_BG};
            }
            text = st == null ? "" : String.valueOf(st[0]); fg = st == null ? TEXT : (Color) st[1]; bg = st == null ? null : (Color) st[2];
            rowBg = sel ? ACCENT_LT : (r % 2 == 1 ? ROW_ALT : SURFACE);
            return this;
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setColor(rowBg); g2.fillRect(0, 0, getWidth(), getHeight());
            if (!text.isEmpty()) {
                Font f = font(12f, Font.BOLD); g2.setFont(f);
                FontMetrics fm = g2.getFontMetrics();
                int maxw = getWidth() - 16;
                String s = text;
                while (fm.stringWidth(s) > maxw - 20 && s.length() > 4) s = s.substring(0, s.length() - 2);
                if (!s.equals(text)) s = s.substring(0, s.length() - 1) + "…";
                int w = Math.min(fm.stringWidth(s) + 20, maxw), h = 22, y = (getHeight() - h) / 2;
                g2.setColor(bg); g2.fill(new RoundRectangle2D.Float(8, y, w, h, h, h));
                g2.setColor(fg); g2.drawString(s, 18, y + (h + fm.getAscent() - fm.getDescent()) / 2);
            }
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ tabelle

    static void styleTable(JTable t, int rowHeight) {
        t.setRowHeight(rowHeight);
        t.setShowGrid(false);
        t.setIntercellSpacing(new Dimension(0, 0));
        t.setFont(font(13f, Font.PLAIN));
        t.setForeground(TEXT);
        t.setBackground(SURFACE);
        t.setSelectionBackground(ACCENT_LT);
        t.setSelectionForeground(TEXT);
        t.setFillsViewportHeight(true);
        t.setDefaultRenderer(Object.class, new ZebraRenderer());
        t.setDefaultRenderer(String.class, new ZebraRenderer());
        JTableHeader h = t.getTableHeader();
        h.setReorderingAllowed(false);
        h.setDefaultRenderer(new HeaderRenderer());
        h.setPreferredSize(new Dimension(100, 34));
    }

    static class ZebraRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
            setBackground(sel ? ACCENT_LT : (r % 2 == 1 ? ROW_ALT : SURFACE));
            setForeground(TEXT);
            setFont(font(13f, Font.PLAIN));
            return this;
        }
    }

    static final class HeaderRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            super.getTableCellRendererComponent(t, v, false, false, r, c);
            setText(v == null ? "" : v.toString().toUpperCase());
            setFont(font(11f, Font.BOLD));
            setForeground(MUTED);
            setBackground(ROW_ALT);
            setOpaque(true);
            setHorizontalAlignment(SwingConstants.LEFT);
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER), BorderFactory.createEmptyBorder(0, 10, 0, 10)));
            return this;
        }
    }


    /** Casella di spunta in tabella, con lo stesso sfondo a righe alterne. */
    static final class CheckRenderer extends JComponent implements TableCellRenderer {
        private boolean on; private Color rowBg = SURFACE;
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            on = Boolean.TRUE.equals(v);
            rowBg = sel ? ACCENT_LT : (r % 2 == 1 ? ROW_ALT : SURFACE);
            return this;
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(rowBg); g2.fillRect(0, 0, getWidth(), getHeight());
            int d = 16, x = (getWidth() - d) / 2, y = (getHeight() - d) / 2;
            if (on) {
                g2.setColor(ACCENT); g2.fill(new RoundRectangle2D.Float(x, y, d, d, 5, 5));
                g2.setColor(Color.WHITE); g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawPolyline(new int[] {x + 4, x + 7, x + 12}, new int[] {y + 8, y + 11, y + 5}, 3);
            } else {
                g2.setColor(Color.WHITE); g2.fill(new RoundRectangle2D.Float(x, y, d, d, 5, 5));
                g2.setColor(new Color(0xCBD5E1)); g2.setStroke(new BasicStroke(1.5f)); g2.draw(new RoundRectangle2D.Float(x + 0.75f, y + 0.75f, d - 1.5f, d - 1.5f, 5, 5));
            }
            g2.dispose();
        }
    }

    /** Come FlowLayout, ma va a capo quando manca la larghezza e riporta l'altezza giusta. */
    static final class WrapLayout extends java.awt.FlowLayout {
        WrapLayout(int align, int hgap, int vgap) { super(align, hgap, vgap); }
        @Override public Dimension preferredLayoutSize(Container t) { return size(t, true); }
        @Override public Dimension minimumLayoutSize(Container t) { Dimension d = size(t, false); d.width -= (getHgap() + 1); return d; }
        private Dimension size(Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                int tw = target.getSize().width;
                Container top = target;
                if (tw == 0) { while (top.getParent() != null && top.getParent().getSize().width == 0) top = top.getParent(); tw = top.getParent() == null ? Integer.MAX_VALUE : top.getParent().getSize().width; if (tw == 0) tw = Integer.MAX_VALUE; }
                Insets in = target.getInsets();
                int maxw = tw - (in.left + in.right + getHgap() * 2);
                Dimension dim = new Dimension(0, 0);
                int rowW = 0, rowH = 0;
                for (int i = 0; i < target.getComponentCount(); i++) {
                    Component m = target.getComponent(i);
                    if (!m.isVisible()) continue;
                    Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
                    if (rowW + d.width > maxw && rowW > 0) { dim.width = Math.max(dim.width, rowW); dim.height += rowH + getVgap(); rowW = 0; rowH = 0; }
                    if (rowW != 0) rowW += getHgap();
                    rowW += d.width; rowH = Math.max(rowH, d.height);
                }
                dim.width = Math.max(dim.width, rowW); dim.height += rowH;
                dim.width += in.left + in.right + getHgap() * 2; dim.height += in.top + in.bottom + getVgap() * 2;
                return dim;
            }
        }
    }

    // ------------------------------------------------------------------ barre di scorrimento

    static final class SlimScrollBarUI extends BasicScrollBarUI {
        @Override protected JButton createDecreaseButton(int o) { return zero(); }
        @Override protected JButton createIncreaseButton(int o) { return zero(); }
        private JButton zero() { JButton b = new JButton(); b.setPreferredSize(new Dimension(0, 0)); b.setMinimumSize(new Dimension(0, 0)); b.setMaximumSize(new Dimension(0, 0)); return b; }
        @Override protected void paintTrack(Graphics g, JComponent c, java.awt.Rectangle r) { }
        @Override protected void paintThumb(Graphics g, JComponent c, java.awt.Rectangle r) {
            if (r.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isThumbRollover() || isDragging ? new Color(0x94A3B8) : new Color(0xCBD5E1));
            boolean vert = scrollbar.getOrientation() == JScrollBar.VERTICAL;
            if (vert) g2.fill(new RoundRectangle2D.Float(r.x + 3, r.y + 2, r.width - 6, r.height - 4, 8, 8));
            else g2.fill(new RoundRectangle2D.Float(r.x + 2, r.y + 3, r.width - 4, r.height - 6, 8, 8));
            g2.dispose();
        }
        @Override public Dimension getPreferredSize(JComponent c) { return new Dimension(12, 12); }
    }

    static void slimScroll(JScrollPane sp) {
        sp.setUI(new javax.swing.plaf.basic.BasicScrollPaneUI());
        sp.setOpaque(false); sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUI(new SlimScrollBarUI());
        sp.getHorizontalScrollBar().setUI(new SlimScrollBarUI());
        sp.getVerticalScrollBar().setOpaque(false);
        sp.getHorizontalScrollBar().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(16);
    }

    // ------------------------------------------------------------------ voce della barra laterale

    static final class NavItem extends JComponent {
        private final String label, badge; private boolean active, hover;
        private final List<ActionListener> ls = new ArrayList<ActionListener>();
        NavItem(String badge, String label) {
            this.badge = badge; this.label = label;
            setPreferredSize(new Dimension(208, 42)); setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(MouseEvent e) { for (ActionListener l : ls) l.actionPerformed(new ActionEvent(NavItem.this, ActionEvent.ACTION_PERFORMED, label)); }
            });
        }
        void onClick(ActionListener l) { ls.add(l); }
        void setActive(boolean a) { active = a; repaint(); }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (active || hover) { g2.setColor(active ? SIDEBAR_HI : new Color(0x151F33)); g2.fill(new RoundRectangle2D.Float(0, 2, w, h - 4, 10, 10)); }
            if (active) { g2.setColor(ACCENT); g2.fill(new RoundRectangle2D.Float(0, 10, 4, h - 20, 4, 4)); }
            int d = 24, bx = 14, by = (h - d) / 2;
            g2.setColor(active ? ACCENT : new Color(0x1E293B)); g2.fillOval(bx, by, d, d);
            if (!active) { g2.setColor(new Color(0x334155)); g2.drawOval(bx, by, d - 1, d - 1); }
            g2.setFont(font(12f, Font.BOLD)); FontMetrics fm = g2.getFontMetrics();
            g2.setColor(active ? Color.WHITE : SIDEBAR_TXT);
            g2.drawString(badge, bx + (d - fm.stringWidth(badge)) / 2, by + (d + fm.getAscent() - fm.getDescent()) / 2);
            g2.setFont(font(13.5f, active ? Font.BOLD : Font.PLAIN)); fm = g2.getFontMetrics();
            g2.setColor(active ? Color.WHITE : SIDEBAR_TXT);
            g2.drawString(label, 50, (h + fm.getAscent() - fm.getDescent()) / 2);
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ scheda in alto

    /** Scheda della barra superiore: pallino numerato, testo e linea blu sotto quella attiva. */
    static final class TabItem extends JComponent {
        private final String label, badge; private boolean active, hover;
        private final List<ActionListener> ls = new ArrayList<ActionListener>();
        TabItem(String badge, String label) {
            this.badge = badge; this.label = label;
            FontMetrics fm = getFontMetrics(font(13.5f, Font.BOLD));
            setPreferredSize(new Dimension(fm.stringWidth(label) + 62, 48));
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(MouseEvent e) { for (ActionListener l : ls) l.actionPerformed(new ActionEvent(TabItem.this, ActionEvent.ACTION_PERFORMED, label)); }
            });
        }
        void onClick(ActionListener l) { ls.add(l); }
        void setActive(boolean a) { active = a; repaint(); }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (hover && !active) { g2.setColor(new Color(0xF1F5F9)); g2.fill(new RoundRectangle2D.Float(2, 6, w - 4, h - 12, 8, 8)); }
            int d = 22, bx = 14, by = (h - d) / 2 - 1;
            g2.setColor(active ? ACCENT : new Color(0xE2E8F0)); g2.fillOval(bx, by, d, d);
            g2.setFont(font(11.5f, Font.BOLD)); FontMetrics fm = g2.getFontMetrics();
            g2.setColor(active ? Color.WHITE : MUTED);
            g2.drawString(badge, bx + (d - fm.stringWidth(badge)) / 2, by + (d + fm.getAscent() - fm.getDescent()) / 2);
            g2.setFont(font(13.5f, active ? Font.BOLD : Font.PLAIN)); fm = g2.getFontMetrics();
            g2.setColor(active ? TEXT : MUTED);
            g2.drawString(label, bx + d + 8, (h + fm.getAscent() - fm.getDescent()) / 2 - 1);
            if (active) { g2.setColor(ACCENT); g2.fillRect(8, h - 3, w - 16, 3); }
            g2.dispose();
        }
    }

    /** Menu a tendina piatto: bordo come i campi di testo, freccia disegnata. */
    static void styleCombo(final JComboBox<?> cb) {
        if (cb.getClientProperty("dpkit.combo") != null) return;
        cb.putClientProperty("dpkit.combo", Boolean.TRUE);
        cb.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override protected javax.swing.JButton createArrowButton() {
                javax.swing.JButton b = new javax.swing.JButton(arrow(true, MUTED));
                b.setBorder(BorderFactory.createEmptyBorder(0, 9, 0, 9));
                b.setContentAreaFilled(false); b.setFocusPainted(false); b.setOpaque(false);
                return b;
            }
            @Override public void paintCurrentValueBackground(Graphics g, java.awt.Rectangle r, boolean hasFocus) {
                g.setColor(Color.WHITE); g.fillRect(r.x, r.y, r.width, r.height);
            }
        });
        cb.setBorder(fieldBorder());
        cb.setBackground(Color.WHITE); cb.setForeground(TEXT); cb.setOpaque(true);
        cb.setFont(font(13f, Font.PLAIN));
    }

    /** Freccia disegnata a mano (i caratteri unicode non sono in tutti i font). */
    static javax.swing.Icon arrow(final boolean down, final Color col) {
        return new javax.swing.Icon() {
            public int getIconWidth() { return 10; }
            public int getIconHeight() { return 10; }
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(col);
                int[] xs = down ? new int[] {x + 1, x + 9, x + 5} : new int[] {x + 2, x + 2, x + 8};
                int[] ys = down ? new int[] {y + 3, y + 3, y + 8} : new int[] {y + 1, y + 9, y + 5};
                g2.fillPolygon(xs, ys, 3);
                g2.dispose();
            }
        };
    }

    /** Sezione a scomparsa: intestazione cliccabile con freccia; il contenuto si apre e si chiude. */
    static final class Collapsible extends JPanel {
        private final JPanel body; private final JLabel head; private final String title; private boolean open;
        Collapsible(String title, JComponent content, boolean open) {
            super(new BorderLayout());
            this.title = title; this.body = new JPanel(new BorderLayout()); this.open = open;
            setOpaque(false);
            setBorder(new CardBorder(null, null, 12));
            head = new JLabel();
            head.putClientProperty("dpkit.raw", Boolean.TRUE);
            head.setFont(font(13.5f, Font.BOLD)); head.setForeground(TEXT);
            head.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            head.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
            head.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { setOpen(!Collapsible.this.open); } });
            body.setOpaque(false);
            body.setBorder(BorderFactory.createEmptyBorder(8, 2, 2, 2));
            body.add(content, BorderLayout.CENTER);
            add(head, BorderLayout.NORTH); add(body, BorderLayout.CENTER);
            setOpen(open);
        }
        boolean isOpen() { return open; }
        void setOpen(boolean o) {
            open = o; body.setVisible(o);
            head.setIcon(arrow(o, MUTED)); head.setIconTextGap(8); head.setText(title);
            revalidate(); repaint();
        }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    }

    // ------------------------------------------------------------------ rifinitura ricorsiva

    /** Applica lo stile ai componenti gia' creati: pannelli trasparenti, campi, scroll, bordi titolati -> card. */
    static void skin(Container c) {
        for (Component x : c.getComponents()) {
            if (x instanceof JPanel) {
                JPanel p = (JPanel) x;
                if (p.getClientProperty("dpkit.keepOpaque") == null) p.setOpaque(false);
                if (p.getBorder() instanceof TitledBorder) {
                    String t = ((TitledBorder) p.getBorder()).getTitle();
                    Color acc = "SORGENTE".equals(t) ? INFO : "TARGET".equals(t) ? WARN : null;
                    p.setBorder(card(t, acc));
                }
            } else if (x instanceof JScrollPane) {
                JScrollPane sp = (JScrollPane) x;
                slimScroll(sp);
                sp.setOpaque(false); sp.getViewport().setOpaque(sp.getViewport().getView() instanceof JTable || sp.getViewport().getView() instanceof JTextArea || sp.getViewport().getView() instanceof JTextPane);
                if (sp.getClientProperty("dpkit.raw") == null && !(sp.getBorder() instanceof CardBorder)) sp.setBorder(BorderFactory.createLineBorder(BORDER));
                if (sp.getViewport().getView() instanceof JTable) sp.getViewport().setBackground(SURFACE);
                if (sp.getViewport().getView() instanceof JPanel) ((JPanel) sp.getViewport().getView()).setOpaque(false);
            } else if (x instanceof JTextField) {
                JTextField f = (JTextField) x;
                if (f.getClientProperty("dpkit.raw") == null) { f.setBorder(fieldBorder()); f.setFont(font(13f, Font.PLAIN)); f.setBackground(Color.WHITE); f.setForeground(TEXT); }
            } else if (x instanceof JComboBox) {
                styleCombo((JComboBox<?>) x);
            } else if (x instanceof JButton && ((JButton) x).getClientProperty(KIND) == null && !(x.getParent() instanceof JComboBox)) {
                style((JButton) x, "secondary");
            } else if (x instanceof AbstractButton && !(x instanceof JButton)) {
                x.setFont(font(13f, Font.PLAIN)); ((AbstractButton) x).setOpaque(false);
            } else if (x instanceof JLabel) {
                JLabel l = (JLabel) x;
                if (l.getClientProperty("dpkit.raw") == null) l.setFont(font(l.getFont().getSize2D(), l.getFont().getStyle()));
            }
            if (x instanceof Container) skin((Container) x);
        }
    }

    /** Testo di aiuto discreto sotto il titolo di una pagina. */
    static JLabel note(String html) {
        JLabel l = new JLabel("<html><body style='width:760px'>" + html + "</body></html>");
        l.setFont(font(12.5f, Font.PLAIN));
        l.setForeground(MUTED);
        l.putClientProperty("dpkit.raw", Boolean.TRUE);
        return l;
    }
}
