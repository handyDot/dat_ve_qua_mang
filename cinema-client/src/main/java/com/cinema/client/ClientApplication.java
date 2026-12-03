package com.cinema.client;

import javax.swing.SwingUtilities;

/**
 * Điểm khởi chạy chính (Entry Point) của ứng dụng Cinema Client.
 * Thiết lập giao diện người dùng (Swing + FlatLaf) và kết nối TCP tới Server.
 */
public class ClientApplication {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            System.out.println("Cinema Client đang khởi động...");
            // TODO: Thiết lập FlatLaf LookAndFeel
            // TODO: Khởi tạo ServerConnection và mở MainFrame
        });
    }
}
