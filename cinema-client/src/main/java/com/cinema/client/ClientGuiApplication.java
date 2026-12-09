package com.cinema.client;

import com.cinema.client.config.ClientConfig;
import com.cinema.client.ui.CinemaClientFrame;
import com.cinema.client.ui.theme.CinemaTheme;
import com.cinema.shared.util.ConsoleEncoding;

import javax.swing.SwingUtilities;

/**
 * Điểm khởi chạy giao diện đồ họa Swing (FlatLaf Dark Theater) của Cinema Client (mục 3.1).
 */
public class ClientGuiApplication {

    static {
        ConsoleEncoding.ensureUtf8();
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            CinemaTheme.install();
            CinemaClientFrame frame = new CinemaClientFrame(new ClientConfig());
            frame.setVisible(true);
        });
    }
}
