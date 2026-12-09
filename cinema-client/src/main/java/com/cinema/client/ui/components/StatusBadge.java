package com.cinema.client.ui.components;

import com.cinema.client.ui.theme.ThemeTokens;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JLabel;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/**
 * Nhãn trạng thái dạng pill bo tròn kèm icon vector (dùng cho TLS, Online, Reconnect, Cảnh báo).
 */
public class StatusBadge extends JLabel {

    private Color pillBackground = ThemeTokens.STATUS_INFO_BG;
    private Color pillBorder = ThemeTokens.STATUS_INFO;

    public StatusBadge(String text, Icon icon, Color bg, Color border, Color fg) {
        super(text);
        setFont(ThemeTokens.FONT_CAPTION);
        setIconTextGap(6);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        updateState(text, icon, bg, border, fg);
    }

    public void updateState(String text, Icon icon, Color bg, Color border, Color fg) {
        setText(text);
        setIcon(icon);
        this.pillBackground = bg;
        this.pillBorder = border;
        setForeground(fg);
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = getHeight();
            g2.setColor(pillBackground);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.setColor(pillBorder);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
        } finally {
            g2.dispose();
        }
        super.paintComponent(g);
    }
}
