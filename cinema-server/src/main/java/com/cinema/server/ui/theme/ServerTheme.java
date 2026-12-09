package com.cinema.server.ui.theme;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatDarkLaf;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.table.JTableHeader;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Insets;

/**
 * Cấu hình FlatLaf Dark Theater và các helper UI dùng chung cho Server Dashboard.
 */
public final class ServerTheme {

    private static volatile boolean installed = false;

    private ServerTheme() {
    }

    public static synchronized void install() {
        if (installed) {
            return;
        }
        FlatDarkLaf.setup();
        UIManager.put("defaultFont", ServerThemeTokens.FONT_BODY);
        UIManager.put("Panel.background", ServerThemeTokens.BG_CANVAS);
        UIManager.put("ScrollPane.background", ServerThemeTokens.BG_SURFACE);
        UIManager.put("Table.background", ServerThemeTokens.BG_SURFACE);
        UIManager.put("Table.alternateRowColor", ServerThemeTokens.BG_ALT_ROW);
        UIManager.put("Table.foreground", ServerThemeTokens.TEXT_PRIMARY);
        UIManager.put("Table.selectionBackground", ServerThemeTokens.BRAND_SECONDARY);
        UIManager.put("Table.selectionForeground", ServerThemeTokens.TEXT_PRIMARY);
        UIManager.put("Table.gridColor", ServerThemeTokens.BORDER_SUBTLE);
        UIManager.put("TableHeader.background", ServerThemeTokens.BG_TOPBAR);
        UIManager.put("TableHeader.foreground", ServerThemeTokens.TEXT_SECONDARY);
        UIManager.put("SplitPane.background", ServerThemeTokens.BG_CANVAS);
        UIManager.put("SplitPaneDivider.draggingColor", ServerThemeTokens.ACCENT_GOLD);
        UIManager.put("Component.arc", ServerThemeTokens.ARC_DEFAULT);
        UIManager.put("Button.arc", ServerThemeTokens.ARC_DEFAULT);
        UIManager.put("Button.disabledText", ServerThemeTokens.TEXT_MUTED);
        UIManager.put("ScrollBar.thumb", ServerThemeTokens.BORDER_SUBTLE);
        UIManager.put("ScrollBar.track", ServerThemeTokens.BG_CANVAS);
        installed = true;
    }

    public static void stylePrimaryButton(JButton button, int height) {
        configureButtonStyle(
                button,
                height,
                ServerThemeTokens.ACCENT_GOLD,
                ServerThemeTokens.ACCENT_ON_GOLD,
                "hoverBackground:#EAB308; pressedBackground:#CA8A04; disabledBackground:#334155; borderWidth:0"
        );
    }

    public static void styleSecondaryButton(JButton button, int height) {
        configureButtonStyle(
                button,
                height,
                ServerThemeTokens.BG_ELEVATED,
                ServerThemeTokens.TEXT_PRIMARY,
                "hoverBackground:#334155; borderColor:#334155; borderWidth:1"
        );
    }

    public static void styleWarnButton(JButton button, int height) {
        configureButtonStyle(
                button,
                height,
                ServerThemeTokens.STATUS_WARN_BG,
                ServerThemeTokens.STATUS_WARN_FG,
                "hoverBackground:#78350F; borderColor:#F59E0B; borderWidth:1"
        );
    }

    public static Border createCardBorder(int padding) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ServerThemeTokens.BORDER_SUBTLE, 1, true),
                BorderFactory.createEmptyBorder(padding, padding, padding, padding)
        );
    }

    public static void configureDenseTable(JTable table) {
        table.setRowHeight(36);
        table.setShowGrid(true);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setFillsViewportHeight(true);
        table.setBackground(ServerThemeTokens.BG_SURFACE);
        table.setForeground(ServerThemeTokens.TEXT_PRIMARY);
        table.setGridColor(ServerThemeTokens.BORDER_SUBTLE);
        table.setSelectionBackground(ServerThemeTokens.BRAND_SECONDARY);
        table.setSelectionForeground(ServerThemeTokens.TEXT_PRIMARY);
        table.setFont(ServerThemeTokens.FONT_BODY);
        table.setFocusable(false);

        JTableHeader header = table.getTableHeader();
        header.setReorderingAllowed(false);
        header.setBackground(ServerThemeTokens.BG_TOPBAR);
        header.setForeground(ServerThemeTokens.TEXT_SECONDARY);
        header.setFont(ServerThemeTokens.FONT_CAPTION_BOLD);
        header.setPreferredSize(new Dimension(0, 34));
    }

    public static JPanel createSurfaceCard(int padding) {
        JPanel panel = new JPanel();
        panel.setBackground(ServerThemeTokens.BG_SURFACE);
        panel.setBorder(createCardBorder(padding));
        return panel;
    }

    private static void configureButtonStyle(JButton button, int height, Color bg, Color fg, String flatStyle) {
        button.setFont(ServerThemeTokens.FONT_BODY_BOLD);
        button.setBackground(bg);
        button.setForeground(fg);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setFocusPainted(false);
        button.setMargin(new Insets(4, 14, 4, 14));
        button.putClientProperty(FlatClientProperties.STYLE, flatStyle);
        updateButtonPreferredSize(button, height);
        button.addPropertyChangeListener(evt -> {
            String prop = evt.getPropertyName();
            if ("text".equals(prop) || "font".equals(prop) || "icon".equals(prop) || "margin".equals(prop)) {
                updateButtonPreferredSize(button, height);
            }
        });
    }

    private static void updateButtonPreferredSize(JButton button, int height) {
        button.setPreferredSize(null);
        Dimension natural = button.getPreferredSize();
        int width = natural.width + 6;
        button.setPreferredSize(new Dimension(width, height));
        button.setMinimumSize(new Dimension(width, height));
    }
}
