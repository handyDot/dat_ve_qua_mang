package com.cinema.client.ui.theme;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Icon vector vẽ bằng Java2D (Graphics2D) sắc nét ở mọi mức DPI,
 * thay thế hoàn toàn emoji để tránh lệch font trên Windows Swing.
 */
public final class VectorIcons {

    private VectorIcons() {
    }

    public static Icon dot(Color color, int size) {
        return new PaintedIcon(size, size, (g2, w, h) -> {
            g2.setColor(color);
            int pad = Math.max(1, size / 6);
            g2.fill(new Ellipse2D.Float(pad, pad, w - pad * 2f, h - pad * 2f));
        });
    }

    public static Icon lock(Color color, int size) {
        return new PaintedIcon(size, size, (g2, w, h) -> {
            g2.setColor(color);
            g2.setStroke(new BasicStroke(Math.max(1.5f, size / 9f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            float bw = w * 0.64f;
            float bh = h * 0.46f;
            float bx = (w - bw) / 2f;
            float by = h * 0.44f;
            g2.draw(new RoundRectangle2D.Float(bx, by, bw, bh, 3f, 3f));
            float sw = w * 0.40f;
            float sx = (w - sw) / 2f;
            g2.draw(new Arc2D.Float(sx, h * 0.14f, sw, h * 0.56f, 0, 180, Arc2D.OPEN));
        });
    }

    public static Icon wifi(Color color, int size) {
        return new PaintedIcon(size, size, (g2, w, h) -> {
            g2.setColor(color);
            g2.setStroke(new BasicStroke(Math.max(1.5f, size / 9f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            float cx = w / 2f;
            float cy = h * 0.78f;
            g2.draw(new Arc2D.Float(cx - w * 0.42f, cy - h * 0.56f, w * 0.84f, h * 0.84f, 45, 90, Arc2D.OPEN));
            g2.draw(new Arc2D.Float(cx - w * 0.25f, cy - h * 0.34f, w * 0.50f, h * 0.50f, 45, 90, Arc2D.OPEN));
            g2.fill(new Ellipse2D.Float(cx - 1.8f, cy - 1.8f, 3.6f, 3.6f));
        });
    }

    public static Icon filmTicket(Color color, int size) {
        return new PaintedIcon(size, size, (g2, w, h) -> {
            g2.setColor(color);
            g2.setStroke(new BasicStroke(Math.max(1.6f, size / 10f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            float pad = w * 0.12f;
            g2.draw(new RoundRectangle2D.Float(pad, h * 0.18f, w - 2 * pad, h * 0.64f, 4f, 4f));
            float splitX = w * 0.34f;
            g2.draw(new Line2D.Float(splitX, h * 0.22f, splitX, h * 0.78f));
            g2.draw(new Line2D.Float(w * 0.46f, h * 0.42f, w * 0.76f, h * 0.42f));
            g2.draw(new Line2D.Float(w * 0.46f, h * 0.58f, w * 0.68f, h * 0.58f));
        });
    }

    public static Icon checkCircle(Color color, int size) {
        return new PaintedIcon(size, size, (g2, w, h) -> {
            g2.setColor(color);
            g2.setStroke(new BasicStroke(Math.max(1.6f, size / 9f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            float pad = w * 0.12f;
            g2.draw(new Ellipse2D.Float(pad, pad, w - 2 * pad, h - 2 * pad));
            g2.draw(new Line2D.Float(w * 0.30f, h * 0.52f, w * 0.45f, h * 0.67f));
            g2.draw(new Line2D.Float(w * 0.45f, h * 0.67f, w * 0.72f, h * 0.36f));
        });
    }

    public static Icon alert(Color color, int size) {
        return new PaintedIcon(size, size, (g2, w, h) -> {
            g2.setColor(color);
            g2.setStroke(new BasicStroke(Math.max(1.6f, size / 9f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            float pad = w * 0.12f;
            g2.draw(new Ellipse2D.Float(pad, pad, w - 2 * pad, h - 2 * pad));
            g2.draw(new Line2D.Float(w * 0.5f, h * 0.30f, w * 0.5f, h * 0.54f));
            g2.fill(new Ellipse2D.Float(w * 0.5f - 1.4f, h * 0.67f - 1.4f, 2.8f, 2.8f));
        });
    }

    public static Icon eye(Color color, int size, boolean slash) {
        return new PaintedIcon(size, size, (g2, w, h) -> {
            g2.setColor(color);
            g2.setStroke(new BasicStroke(Math.max(1.4f, size / 10f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(new Arc2D.Float(w * 0.12f, h * 0.25f, w * 0.76f, h * 0.50f, 0, 180, Arc2D.OPEN));
            g2.draw(new Arc2D.Float(w * 0.12f, h * 0.25f, w * 0.76f, h * 0.50f, 180, 180, Arc2D.OPEN));
            g2.fill(new Ellipse2D.Float(w * 0.5f - 2.2f, h * 0.5f - 2.2f, 4.4f, 4.4f));
            if (slash) {
                g2.draw(new Line2D.Float(w * 0.18f, h * 0.80f, w * 0.82f, h * 0.20f));
            }
        });
    }

    @FunctionalInterface
    private interface Painter {
        void paint(Graphics2D g2, int width, int height);
    }

    private static final class PaintedIcon implements Icon {
        private final int width;
        private final int height;
        private final Painter painter;

        PaintedIcon(int width, int height, Painter painter) {
            this.width = width;
            this.height = height;
            this.painter = painter;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.translate(x, y);
                painter.paint(g2, width, height);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return width;
        }

        @Override
        public int getIconHeight() {
            return height;
        }
    }
}
