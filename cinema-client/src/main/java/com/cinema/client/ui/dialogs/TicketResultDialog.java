package com.cinema.client.ui.dialogs;

import com.cinema.client.ui.components.QrCodeRenderer;
import com.cinema.client.ui.theme.CinemaTheme;
import com.cinema.client.ui.theme.ThemeTokens;
import com.cinema.client.ui.theme.VectorIcons;
import com.cinema.shared.model.Ticket;
import com.cinema.shared.protocol.dto.BookingResultResponse;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Hộp thoại hiển thị kết quả đặt vé thành công kèm mã QR điện tử cho từng ghế.
 */
public class TicketResultDialog extends JDialog {

    private static final NumberFormat VND_FORMAT = NumberFormat.getNumberInstance(Locale.of("vi", "VN"));
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    public TicketResultDialog(Window owner, BookingResultResponse result) {
        super(owner, "Vé điện tử của bạn", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(590, 520);
        setMinimumSize(new Dimension(540, 420));
        setLocationRelativeTo(owner);

        JPanel root = new JPanel(new BorderLayout(0, 16));
        root.setBackground(ThemeTokens.BG_CANVAS);
        root.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));

        // Banner thành công
        JPanel banner = new JPanel(new BorderLayout(12, 4));
        banner.setBackground(ThemeTokens.STATUS_ONLINE_BG);
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeTokens.STATUS_ONLINE, 1, true),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)
        ));

        JLabel title = new JLabel(
                "Đặt vé thành công • Mã đơn " + result.getBookingId(),
                VectorIcons.checkCircle(ThemeTokens.STATUS_ONLINE, 20),
                JLabel.LEFT
        );
        title.setFont(ThemeTokens.FONT_H2);
        title.setForeground(ThemeTokens.TEXT_PRIMARY);
        title.setIconTextGap(10);

        BigDecimal total = result.getTotalAmount() != null ? result.getTotalAmount() : BigDecimal.ZERO;
        JLabel sub = new JLabel(String.format("%s | Tổng thanh toán: %s VND",
                result.getMessage() != null ? result.getMessage() : "Vé đã được phát hành",
                VND_FORMAT.format(total)));
        sub.setFont(ThemeTokens.FONT_CAPTION);
        sub.setForeground(ThemeTokens.SEAT_AVAIL_FG);

        banner.add(title, BorderLayout.NORTH);
        banner.add(sub, BorderLayout.SOUTH);
        root.add(banner, BorderLayout.NORTH);

        // Danh sách thẻ vé
        JPanel ticketsContainer = new JPanel();
        ticketsContainer.setLayout(new BoxLayout(ticketsContainer, BoxLayout.Y_AXIS));
        ticketsContainer.setBackground(ThemeTokens.BG_CANVAS);

        List<Ticket> tickets = result.getTickets();
        if (tickets == null || tickets.isEmpty()) {
            JLabel empty = new JLabel("Đơn đã hoàn tất thanh toán.");
            empty.setForeground(ThemeTokens.TEXT_SECONDARY);
            ticketsContainer.add(empty);
        } else {
            for (Ticket ticket : tickets) {
                ticketsContainer.add(buildTicketCard(ticket));
                ticketsContainer.add(Box.createVerticalStrut(12));
            }
        }

        JScrollPane scrollPane = new JScrollPane(ticketsContainer);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        root.add(scrollPane, BorderLayout.CENTER);

        // Nút đóng
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        footer.setOpaque(false);
        JButton closeBtn = new JButton("Đóng & Tiếp tục đặt vé");
        CinemaTheme.stylePrimaryButton(closeBtn, 40);
        closeBtn.addActionListener(e -> dispose());
        footer.add(closeBtn);
        root.add(footer, BorderLayout.SOUTH);

        setContentPane(root);
        getRootPane().setDefaultButton(closeBtn);
        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );
    }

    private JPanel buildTicketCard(Ticket ticket) {
        JPanel card = new JPanel(new BorderLayout(16, 0));
        card.setBackground(ThemeTokens.BG_SURFACE);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeTokens.ACCENT_GOLD, 1, true),
                BorderFactory.createEmptyBorder(14, 14, 14, 14)
        ));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 175));

        // QR bên trái trên nền trắng
        JPanel qrWrap = new JPanel(new BorderLayout());
        qrWrap.setBackground(Color.WHITE);
        qrWrap.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        ImageIcon qrIcon = QrCodeRenderer.renderQrIcon(ticket.getQrContent(), 126);
        JLabel qrLabel = qrIcon != null ? new JLabel(qrIcon) : new JLabel("QR");
        qrWrap.add(qrLabel, BorderLayout.CENTER);
        card.add(qrWrap, BorderLayout.WEST);

        // Thông tin vé bên phải
        JPanel info = new JPanel();
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.setOpaque(false);

        JLabel codeLabel = new JLabel("MÃ VÉ: " + ticket.getTicketCode());
        codeLabel.setFont(ThemeTokens.FONT_MONO);
        codeLabel.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);

        JLabel movieLabel = new JLabel(ticket.getMovieTitle() != null ? ticket.getMovieTitle() : "Vé xem phim");
        movieLabel.setFont(ThemeTokens.FONT_H2);
        movieLabel.setForeground(ThemeTokens.TEXT_PRIMARY);

        String timeStr = ticket.getShowtimeStart() != null ? TIME_FMT.format(ticket.getShowtimeStart()) : "";
        JLabel roomLabel = new JLabel(String.format("Phòng: %s  •  Suất: %s",
                ticket.getRoomName() != null ? ticket.getRoomName() : ticket.getShowtimeId(), timeStr));
        roomLabel.setFont(ThemeTokens.FONT_BODY);
        roomLabel.setForeground(ThemeTokens.TEXT_SECONDARY);

        BigDecimal price = ticket.getFinalPrice() != null ? ticket.getFinalPrice() : BigDecimal.ZERO;
        JLabel seatLabel = new JLabel(String.format("Ghế: %s (%s)  •  Giá: %s VND",
                ticket.getSeatId(), ticket.getSeatType(), VND_FORMAT.format(price)));
        seatLabel.setFont(ThemeTokens.FONT_BODY_BOLD);
        seatLabel.setForeground(ThemeTokens.TEXT_PRIMARY);

        JLabel qrText = new JLabel("QR: " + ticket.getQrContent());
        qrText.setFont(ThemeTokens.FONT_CAPTION);
        qrText.setForeground(ThemeTokens.TEXT_MUTED);

        info.add(codeLabel);
        info.add(Box.createVerticalStrut(4));
        info.add(movieLabel);
        info.add(Box.createVerticalStrut(6));
        info.add(roomLabel);
        info.add(Box.createVerticalStrut(4));
        info.add(seatLabel);
        info.add(Box.createVerticalGlue());
        info.add(qrText);

        card.add(info, BorderLayout.CENTER);
        return card;
    }
}
