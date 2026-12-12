import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;

/** Bazowe okno bez dekoracji: zaokraglone rogi, tlo z gwiazdami, pasek tytulu. */
public abstract class GlassFrame extends JFrame {

    protected final UI.BackgroundPanel rootPanel = new UI.BackgroundPanel();

    protected GlassFrame(String windowTitle, String brand, int w, int h) {
        setUndecorated(true);
        setTitle(windowTitle);
        setSize(w, h);
        setMinimumSize(new Dimension(w, h));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setBackground(new Color(0, 0, 0, 0));
        setIconImages(starIcons());

        rootPanel.setLayout(new BorderLayout());
        setContentPane(rootPanel);
        rootPanel.add(buildTitleBar(brand), BorderLayout.NORTH);

        addComponentListener(new ComponentAdapter() {
            public void componentResized(ComponentEvent e) {
                setShape(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 28, 28));
            }
        });

        // Photograph the desktop while the window is still invisible: this is the picture every pane
        // frosts, and it can only be taken before the window covers it.
        LiquidGlass.prepare(this);

        // The window arrives instead of appearing: a fifth of a second of opacity, which on an already
        // translucent undecorated window costs one compositor call per frame and no layout at all.
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                fadeIn();
            }
        });

        // Moved somewhere else? The glass is now showing the wallpaper from the old spot, so it is
        // re-sampled once the window has settled. Debounced, because a drag fires this on every pixel.
        addComponentListener(new ComponentAdapter() {
            private javax.swing.Timer pending;

            @Override
            public void componentMoved(ComponentEvent e) {
                if (pending != null) pending.stop();
                pending = new javax.swing.Timer(650, ev -> {
                    pending.stop();
                    LiquidGlass.refresh(GlassFrame.this);
                });
                pending.setRepeats(false);
                pending.start();
            }
        });
    }

    protected void setBody(JComponent body) {
        rootPanel.add(body, BorderLayout.CENTER);
    }

    /**
     * Fades the window in when it is first shown.
     *
     * <p>Per-window opacity is only available on some platforms; where it is refused the catch keeps the
     * window visible and nothing else happens, which is the same result as not trying at all.
     */
    private void fadeIn() {
        try {
            setOpacity(0.02f);
        } catch (Throwable unsupported) {
            return;
        }
        long start = System.currentTimeMillis();
        javax.swing.Timer t = new javax.swing.Timer(16, null);
        t.addActionListener(e -> {
            float k = Math.min(1f, (System.currentTimeMillis() - start) / 220f);
            float eased = 1f - (1f - k) * (1f - k) * (1f - k);
            try {
                setOpacity(0.02f + 0.98f * eased);
            } catch (Throwable ignored) {
                t.stop();
            }
            if (k >= 1f) t.stop();
        });
        t.start();
    }

    /**
     * Ikona aplikacji (pasek zadań / Alt+Tab): logo GlobalDLC (app_icon.png wbudowane przez Build.bat) na
     * zaokrąglonym kafelku, kilka rozmiarów. Gdy go nie ma - zapasowa fioletowa gwiazda.
     */
    static List<Image> starIcons() {
        List<Image> logo = logoIcons();
        if (logo != null) return logo;
        java.util.ArrayList<Image> imgs = new java.util.ArrayList<>();
        for (int size : new int[]{16, 24, 32, 48, 64, 128, 256}) {
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double cx = size / 2.0, cy = size / 2.0, rO = size * 0.44, rI = rO * 0.42;
            Shape star = UI.StarSpinner.star(cx, cy, rO, rI, 5, 0);
            // miekka poswiata
            g2.setColor(new Color(168, 85, 247, 70));
            g2.setStroke(new BasicStroke(Math.max(1f, size * 0.12f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(star);
            // wypelnienie gradientem
            g2.setPaint(new GradientPaint((float) (cx - rO), (float) (cy - rO), UI.ACCENT,
                    (float) (cx + rO), (float) (cy + rO), UI.ACCENT2));
            g2.fill(star);
            // jasny obrys
            g2.setColor(new Color(255, 255, 255, 200));
            g2.setStroke(new BasicStroke(Math.max(1f, size * 0.03f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(star);
            g2.dispose();
            imgs.add(img);
        }
        return imgs;
    }

    /** The GlobalDLC logo from the jar (or ../src/main/resources/icon.png when run from the source tree), rounded. */
    private static List<Image> logoIcons() {
        BufferedImage src = null;
        try (java.io.InputStream in = GlassFrame.class.getResourceAsStream("/app_icon.png")) {
            if (in != null) src = javax.imageio.ImageIO.read(in);
        } catch (Exception ignored) {
        }
        if (src == null) {
            try {
                java.io.File f = new java.io.File("../src/main/resources/icon.png");
                if (f.isFile()) src = javax.imageio.ImageIO.read(f);
            } catch (Exception ignored) {
            }
        }
        if (src == null) return null;
        java.util.ArrayList<Image> imgs = new java.util.ArrayList<>();
        for (int size : new int[]{16, 24, 32, 48, 64, 128, 256}) {
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            // rounded tile: the logo's own black square with soft corners (very small sizes keep it nearly square)
            double arc = size * 0.42;
            g2.setClip(new RoundRectangle2D.Double(0, 0, size, size, arc, arc));
            g2.drawImage(src, 0, 0, size, size, null);
            g2.dispose();
            imgs.add(img);
        }
        return imgs;
    }

    private JComponent buildTitleBar(String brand) {
        JPanel bar = new JPanel(new BorderLayout()) {
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(new Color(255, 255, 255, 8));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(new Color(255, 255, 255, 14));
                g2.fillRect(0, getHeight() - 1, getWidth(), 1);
                g2.dispose();
            }
        };
        bar.setOpaque(false);
        bar.setPreferredSize(new Dimension(10, 44));

        JPanel west = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 9));
        west.setOpaque(false);
        JLabel b = new JLabel(brand == null ? "" : brand);
        if (brand != null && !brand.isBlank()) {   // blank brand => header lives in the body
            List<Image> logo = logoIcons();
            if (logo != null) {
                // the 48 px tile drawn at 22 px - sharper than the 24 px one on scaled screens
                Image big = logo.get(3);
                west.add(new JComponent() {
                    { setPreferredSize(new Dimension(22, 22)); setOpaque(false); }

                    @Override
                    protected void paintComponent(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                        g2.drawImage(big, 0, (getHeight() - 22) / 2, 22, 22, null);
                        g2.dispose();
                    }
                });
            } else {
                west.add(new UI.LogoStar(22));
            }
            b.setForeground(UI.TEXT);
            b.setFont(new Font("Segoe UI", Font.BOLD, 14));
            west.add(b);
        }
        bar.add(west, BorderLayout.WEST);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 8));
        btns.setOpaque(false);
        btns.add(new UI.WinButton("min", false, () -> setState(Frame.ICONIFIED)));
        btns.add(new UI.WinButton("close", true, this::closeRequested));
        bar.add(btns, BorderLayout.EAST);

        MouseAdapter drag = new MouseAdapter() {
            Point start, winLoc;
            public void mousePressed(MouseEvent e) { start = e.getLocationOnScreen(); winLoc = getLocation(); }
            public void mouseDragged(MouseEvent e) {
                Point now = e.getLocationOnScreen();
                setLocation(winLoc.x + now.x - start.x, winLoc.y + now.y - start.y);
            }
        };
        for (JComponent c : new JComponent[]{bar, west, b}) {
            c.addMouseListener(drag); c.addMouseMotionListener(drag);
        }
        return bar;
    }
    /** The close button. Windows that run a server (GlobalDLC App) override it to hide instead of quitting. */
    protected void closeRequested() {
        System.exit(0);
    }
}
