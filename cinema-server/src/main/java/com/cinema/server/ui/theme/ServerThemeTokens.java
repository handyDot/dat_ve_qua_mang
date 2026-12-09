package com.cinema.server.ui.theme;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Bảng màu sắc và Typography cho Cinema Server Monitor
 * (tuân thủ design-system/cinema-ticket-booking/MASTER.md và pages/server-dashboard.md).
 */
public final class ServerThemeTokens {

    private ServerThemeTokens() {
    }

    // --- Core Surfaces ---
    public static final Color BG_CANVAS = new Color(0x0F, 0x0F, 0x23);
    public static final Color BG_SURFACE = new Color(0x1B, 0x1B, 0x30);
    public static final Color BG_ALT_ROW = new Color(0x21, 0x21, 0x3A);
    public static final Color BG_ELEVATED = new Color(0x27, 0x27, 0x3B);
    public static final Color BG_TOPBAR = new Color(0x14, 0x14, 0x2B);
    public static final Color BG_CONSOLE = new Color(0x0A, 0x0A, 0x18);

    // --- Borders ---
    public static final Color BORDER_SUBTLE = new Color(0x33, 0x41, 0x55);
    public static final Color BORDER_FOCUS = new Color(0x43, 0x38, 0xCA);

    // --- Text Hierarchy ---
    public static final Color TEXT_PRIMARY = new Color(0xF8, 0xFA, 0xFC);
    public static final Color TEXT_SECONDARY = new Color(0xCB, 0xD5, 0xE1);
    public static final Color TEXT_MUTED = new Color(0x94, 0xA3, 0xB8);

    // --- Brand & Accent ---
    public static final Color BRAND_SECONDARY = new Color(0x31, 0x2E, 0x81);
    public static final Color ACCENT_GOLD = new Color(0xCA, 0x8A, 0x04);
    public static final Color ACCENT_GOLD_TEXT = new Color(0xFD, 0xE0, 0x47);
    public static final Color ACCENT_ON_GOLD = new Color(0x0F, 0x17, 0x2A);

    // --- Semantic Status ---
    public static final Color STATUS_ONLINE = new Color(0x22, 0xC5, 0x5E);
    public static final Color STATUS_ONLINE_BG = new Color(0x14, 0x53, 0x2D);
    public static final Color STATUS_ONLINE_FG = new Color(0xDC, 0xFC, 0xE7);

    public static final Color STATUS_WARN = new Color(0xF5, 0x9E, 0x0B);
    public static final Color STATUS_WARN_BG = new Color(0x45, 0x1A, 0x03);
    public static final Color STATUS_WARN_FG = new Color(0xFE, 0xF3, 0xC7);

    public static final Color STATUS_DANGER = new Color(0xEF, 0x44, 0x44);
    public static final Color STATUS_DANGER_BG = new Color(0x45, 0x0A, 0x0A);
    public static final Color STATUS_DANGER_FG = new Color(0xFC, 0xA5, 0xA5);

    public static final Color STATUS_INFO = new Color(0x38, 0xBD, 0xF8);
    public static final Color STATUS_INFO_BG = new Color(0x0C, 0x4A, 0x6E);

    // --- Typography ---
    public static final int ARC_DEFAULT = 10;

    private static final Set<String> AVAILABLE_FONTS = new HashSet<>(
            Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));

    private static final String UI_FAMILY = pickFontFamily("Inter", "Segoe UI", Font.SANS_SERIF);
    private static final String MONO_FAMILY = pickFontFamily("Fira Code", "Consolas", Font.MONOSPACED);

    public static final Font FONT_H2 = new Font(UI_FAMILY, Font.BOLD, 17);
    public static final Font FONT_H3 = new Font(UI_FAMILY, Font.BOLD, 14);
    public static final Font FONT_BODY = new Font(UI_FAMILY, Font.PLAIN, 13);
    public static final Font FONT_BODY_BOLD = new Font(UI_FAMILY, Font.BOLD, 13);
    public static final Font FONT_CAPTION = new Font(UI_FAMILY, Font.PLAIN, 12);
    public static final Font FONT_CAPTION_BOLD = new Font(UI_FAMILY, Font.BOLD, 12);
    public static final Font FONT_MONO = new Font(MONO_FAMILY, Font.BOLD, 13);
    public static final Font FONT_MONO_LOG = new Font(
            AVAILABLE_FONTS.contains("Consolas") ? "Consolas" : MONO_FAMILY, Font.PLAIN, 12);
    public static final Font FONT_KPI = new Font(MONO_FAMILY, Font.BOLD, 24);

    private static String pickFontFamily(String preferred, String windowsFallback, String jdkFallback) {
        if (AVAILABLE_FONTS.contains(preferred)) {
            return preferred;
        }
        if (AVAILABLE_FONTS.contains(windowsFallback)) {
            return windowsFallback;
        }
        return jdkFallback;
    }
}
