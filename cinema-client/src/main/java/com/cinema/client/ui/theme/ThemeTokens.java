package com.cinema.client.ui.theme;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Bảng token màu sắc, typography và kích thước chuẩn cho Cinema Client Swing UI
 * (tuân thủ design-system/cinema-ticket-booking/MASTER.md).
 */
public final class ThemeTokens {

    private ThemeTokens() {
    }

    // --- Core Surfaces ---
    public static final Color BG_CANVAS = new Color(0x0F, 0x0F, 0x23);
    public static final Color BG_SURFACE = new Color(0x1B, 0x1B, 0x30);
    public static final Color BG_ELEVATED = new Color(0x27, 0x27, 0x3B);
    public static final Color BG_TOPBAR = new Color(0x14, 0x14, 0x2B);

    // --- Borders ---
    public static final Color BORDER_SUBTLE = new Color(0x33, 0x41, 0x55);
    public static final Color BORDER_FOCUS = new Color(0x43, 0x38, 0xCA);

    // --- Text Hierarchy ---
    public static final Color TEXT_PRIMARY = new Color(0xF8, 0xFA, 0xFC);
    public static final Color TEXT_SECONDARY = new Color(0xCB, 0xD5, 0xE1);
    public static final Color TEXT_MUTED = new Color(0x94, 0xA3, 0xB8);

    // --- Brand & CTA ---
    public static final Color BRAND_PRIMARY = new Color(0x1E, 0x1B, 0x4B);
    public static final Color BRAND_SECONDARY = new Color(0x31, 0x2E, 0x81);
    public static final Color ACCENT_GOLD = new Color(0xCA, 0x8A, 0x04);
    public static final Color ACCENT_GOLD_HOVER = new Color(0xEA, 0xB3, 0x08);
    public static final Color ACCENT_GOLD_TEXT = new Color(0xFD, 0xE0, 0x47);
    public static final Color ACCENT_ON_GOLD = new Color(0x0F, 0x17, 0x2A);

    // --- Network & System Feedback ---
    public static final Color STATUS_ONLINE = new Color(0x22, 0xC5, 0x5E);
    public static final Color STATUS_ONLINE_BG = new Color(0x14, 0x53, 0x2D);
    public static final Color STATUS_WARN = new Color(0xF5, 0x9E, 0x0B);
    public static final Color STATUS_WARN_BG = new Color(0x45, 0x1A, 0x03);
    public static final Color STATUS_DANGER = new Color(0xEF, 0x44, 0x44);
    public static final Color STATUS_DANGER_BG = new Color(0x45, 0x0A, 0x0A);
    public static final Color STATUS_INFO = new Color(0x38, 0xBD, 0xF8);
    public static final Color STATUS_INFO_BG = new Color(0x0C, 0x4A, 0x6E);

    // --- Seat Semantic States ---
    public static final Color SEAT_AVAIL_BG = new Color(0x14, 0x53, 0x2D);
    public static final Color SEAT_AVAIL_HOVER = new Color(0x16, 0x65, 0x34);
    public static final Color SEAT_AVAIL_BORDER = new Color(0x22, 0xC5, 0x5E);
    public static final Color SEAT_AVAIL_FG = new Color(0xDC, 0xFC, 0xE7);

    public static final Color SEAT_SELECTED_BG = new Color(0x1D, 0x4E, 0xD8);
    public static final Color SEAT_SELECTED_BORDER = new Color(0x60, 0xA5, 0xFA);
    public static final Color SEAT_SELECTED_FG = Color.WHITE;

    public static final Color SEAT_VIP_BG = new Color(0x1E, 0x1B, 0x4B);
    public static final Color SEAT_VIP_BORDER = new Color(0xEA, 0xB3, 0x08);
    public static final Color SEAT_VIP_FG = new Color(0xFE, 0xF0, 0x8A);

    public static final Color SEAT_COUPLE_BG = new Color(0x3B, 0x07, 0x64);
    public static final Color SEAT_COUPLE_BORDER = new Color(0xC0, 0x84, 0xFC);
    public static final Color SEAT_COUPLE_FG = new Color(0xF3, 0xE8, 0xFF);

    public static final Color SEAT_MY_HOLD_BG = ACCENT_GOLD;
    public static final Color SEAT_MY_HOLD_BORDER = ACCENT_GOLD_TEXT;
    public static final Color SEAT_MY_HOLD_FG = ACCENT_ON_GOLD;

    public static final Color SEAT_OTHER_HOLD_BG = new Color(0x33, 0x41, 0x55);
    public static final Color SEAT_OTHER_HOLD_BORDER = new Color(0x64, 0x74, 0x8B);
    public static final Color SEAT_OTHER_HOLD_FG = new Color(0xCB, 0xD5, 0xE1);

    public static final Color SEAT_BOOKED_BG = new Color(0x45, 0x0A, 0x0A);
    public static final Color SEAT_BOOKED_BORDER = new Color(0x99, 0x1B, 0x1B);
    public static final Color SEAT_BOOKED_FG = new Color(0xFC, 0xA5, 0xA5);

    // --- Spacing & Radius ---
    public static final int SPACE_XS = 4;
    public static final int SPACE_SM = 8;
    public static final int SPACE_MD = 12;
    public static final int SPACE_LG = 16;
    public static final int SPACE_XL = 24;
    public static final int SPACE_2XL = 32;
    public static final int ARC_DEFAULT = 10;

    // --- Typography ---
    private static final Set<String> AVAILABLE_FONTS = new HashSet<>(
            Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));

    private static final String UI_FAMILY = pickFontFamily("Inter", "Segoe UI", Font.SANS_SERIF);
    private static final String MONO_FAMILY = pickFontFamily("Fira Code", "Consolas", Font.MONOSPACED);

    public static final Font FONT_DISPLAY = new Font(UI_FAMILY, Font.BOLD, 22);
    public static final Font FONT_H2 = new Font(UI_FAMILY, Font.BOLD, 17);
    public static final Font FONT_H3 = new Font(UI_FAMILY, Font.BOLD, 14);
    public static final Font FONT_BODY = new Font(UI_FAMILY, Font.PLAIN, 13);
    public static final Font FONT_BODY_BOLD = new Font(UI_FAMILY, Font.BOLD, 13);
    public static final Font FONT_CAPTION = new Font(UI_FAMILY, Font.PLAIN, 12);
    public static final Font FONT_MONO = new Font(MONO_FAMILY, Font.BOLD, 13);
    public static final Font FONT_MONO_LG = new Font(MONO_FAMILY, Font.BOLD, 24);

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
