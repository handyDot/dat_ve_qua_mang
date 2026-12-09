package com.cinema.client.ui.theme;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatDarkLaf;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Insets;

/**
 * Cấu hình tập trung giao diện FlatLaf Dark Theater và các helper tạo component đồng bộ.
 */
public final class CinemaTheme {

    private static volatile boolean installed = false;

    private CinemaTheme() {
    }

    public static synchronized void install() {
        if (installed) {
            return;
        }
        FlatDarkLaf.setup();

        UIManager.put("defaultFont", ThemeTokens.FONT_BODY);
        UIManager.put("Label.font", ThemeTokens.FONT_BODY);
        UIManager.put("Button.font", ThemeTokens.FONT_BODY_BOLD);
        UIManager.put("Button.disabledText", ThemeTokens.TEXT_MUTED);
        UIManager.put("TextField.font", ThemeTokens.FONT_BODY);
        UIManager.put("PasswordField.font", ThemeTokens.FONT_BODY);
        UIManager.put("ComboBox.font", ThemeTokens.FONT_BODY);
        UIManager.put("TabbedPane.font", ThemeTokens.FONT_BODY_BOLD);

        UIManager.put("Panel.background", ThemeTokens.BG_CANVAS);
        UIManager.put("OptionPane.background", ThemeTokens.BG_SURFACE);
        UIManager.put("OptionPane.messageForeground", ThemeTokens.TEXT_PRIMARY);
        UIManager.put("Label.foreground", ThemeTokens.TEXT_PRIMARY);

        UIManager.put("TextField.background", ThemeTokens.BG_ELEVATED);
        UIManager.put("TextField.foreground", ThemeTokens.TEXT_PRIMARY);
        UIManager.put("TextField.caretForeground", ThemeTokens.ACCENT_GOLD_TEXT);
        UIManager.put("PasswordField.background", ThemeTokens.BG_ELEVATED);
        UIManager.put("PasswordField.foreground", ThemeTokens.TEXT_PRIMARY);
        UIManager.put("ComboBox.background", ThemeTokens.BG_ELEVATED);
        UIManager.put("ComboBox.foreground", ThemeTokens.TEXT_PRIMARY);

        UIManager.put("List.background", ThemeTokens.BG_SURFACE);
        UIManager.put("List.foreground", ThemeTokens.TEXT_PRIMARY);
        UIManager.put("ScrollPane.background", ThemeTokens.BG_SURFACE);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumb", ThemeTokens.BORDER_SUBTLE);
        UIManager.put("ScrollBar.track", ThemeTokens.BG_SURFACE);

        UIManager.put("Component.arc", ThemeTokens.ARC_DEFAULT);
        UIManager.put("Button.arc", ThemeTokens.ARC_DEFAULT);
        UIManager.put("TextComponent.arc", 8);
        UIManager.put("CheckBox.arc", 6);
        UIManager.put("Component.focusColor", ThemeTokens.BORDER_FOCUS);
        UIManager.put("Component.borderColor", ThemeTokens.BORDER_SUBTLE);
        UIManager.put("Component.focusWidth", 2);

        UIManager.put("TabbedPane.selectedBackground", ThemeTokens.BRAND_SECONDARY);
        UIManager.put("TabbedPane.selectedForeground", ThemeTokens.TEXT_PRIMARY);
        UIManager.put("TabbedPane.underlineColor", ThemeTokens.ACCENT_GOLD);
        UIManager.put("TabbedPane.hoverColor", ThemeTokens.BG_ELEVATED);

        installed = true;
    }

    public static void stylePrimaryButton(JButton button, int height) {
        configureButtonStyle(
                button,
                height,
                ThemeTokens.ACCENT_GOLD,
                ThemeTokens.ACCENT_ON_GOLD,
                "hoverBackground:#EAB308; pressedBackground:#CA8A04; disabledBackground:#334155; borderWidth:0"
        );
    }

    public static void styleSecondaryButton(JButton button, int height) {
        configureButtonStyle(
                button,
                height,
                ThemeTokens.BG_ELEVATED,
                ThemeTokens.TEXT_PRIMARY,
                "hoverBackground:#334155; borderColor:#334155; borderWidth:1"
        );
    }

    public static void styleDangerButton(JButton button, int height) {
        configureButtonStyle(
                button,
                height,
                ThemeTokens.STATUS_DANGER_BG,
                new Color(0xFC, 0xA5, 0xA5),
                "hoverBackground:#7F1D1D; borderColor:#991B1B; borderWidth:1"
        );
    }

    private static void configureButtonStyle(JButton button, int height, Color bg, Color fg, String flatStyle) {
        button.setFont(ThemeTokens.FONT_BODY_BOLD);
        button.setBackground(bg);
        button.setForeground(fg);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setFocusPainted(false);
        button.setMargin(new Insets(4, 16, 4, 16));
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

    public static void styleInput(JTextField field) {
        field.setFont(ThemeTokens.FONT_BODY);
        field.setPreferredSize(new Dimension(field.getPreferredSize().width, 38));
    }

    public static JPanel createCardPanel(int padding) {
        JPanel panel = new JPanel();
        panel.setBackground(ThemeTokens.BG_SURFACE);
        panel.setBorder(createCardBorder(padding));
        return panel;
    }

    public static Border createCardBorder(int padding) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeTokens.BORDER_SUBTLE, 1, true),
                BorderFactory.createEmptyBorder(padding, padding, padding, padding)
        );
    }

    public static void setPlaceholder(JComponent comp, String placeholder) {
        comp.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, placeholder);
    }
}
