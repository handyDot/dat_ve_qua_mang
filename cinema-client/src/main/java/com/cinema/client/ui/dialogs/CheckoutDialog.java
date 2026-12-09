package com.cinema.client.ui.dialogs;

import com.cinema.client.controller.BookingController;
import com.cinema.client.ui.components.QrCodeRenderer;
import com.cinema.client.ui.components.StatusBadge;
import com.cinema.client.ui.theme.CinemaTheme;
import com.cinema.client.ui.theme.ThemeTokens;
import com.cinema.client.ui.theme.VectorIcons;
import com.cinema.shared.enums.BookingStatus;
import com.cinema.shared.enums.PaymentMethod;
import com.cinema.shared.model.Seat;
import com.cinema.shared.model.Showtime;
import com.cinema.shared.model.User;
import com.cinema.shared.protocol.dto.BookingResultResponse;
import com.cinema.shared.protocol.dto.PaymentInitResponse;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.net.URI;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Hộp thoại Thanh toán 2 bước (INIT_PAYMENT -> CONFIRM_PAYMENT / VNPay / MoMo / Hủy đơn).
 * Tuân thủ đặc tả design-system/cinema-ticket-booking/pages/checkout-and-ticket.md.
 */
public class CheckoutDialog extends JDialog {

    public interface CheckoutListener {
        void onPaymentCompleted(BookingResultResponse result);

        void onBookingCancelled();
    }

    private static final NumberFormat VND_FORMAT = NumberFormat.getNumberInstance(Locale.of("vi", "VN"));

    private final BookingController controller;
    private final String showtimeId;
    private final List<String> seatIds;
    private final CheckoutListener listener;

    private final StatusBadge ttlBadge;
    private final JRadioButton mockRadio = new JRadioButton("Thanh toán giả lập (MOCK - Demo tức thì)", true);
    private final JRadioButton vnPayRadio = new JRadioButton("VNPay Sandbox");
    private final JRadioButton moMoRadio = new JRadioButton("MoMo Sandbox");

    private final JButton initButton = new JButton("Khởi tạo đơn thanh toán");
    private final JPanel pendingPanel = new JPanel();
    private final JLabel bookingIdLabel = new JLabel();
    private final JLabel qrImageLabel = new JLabel();
    private final JLabel qrCaptionLabel = new JLabel();
    private final JButton openUrlButton = new JButton("Mở cổng thanh toán");
    private final JButton checkStatusButton = new JButton("Kiểm tra trạng thái");
    private final JButton confirmMockButton = new JButton("Xác nhận thanh toán ngay");
    private final JButton cancelOrderButton = new JButton("Hủy đơn & Trả ghế");
    private final JLabel errorLabel = new JLabel();

    private PaymentInitResponse currentInit;

    public CheckoutDialog(Window owner,
                          BookingController controller,
                          String movieTitle,
                          Showtime showtime,
                          List<Seat> heldSeats,
                          long initialRemainingSeconds,
                          CheckoutListener listener) {
        super(owner, "Xác nhận & Thanh toán", ModalityType.APPLICATION_MODAL);
        this.controller = controller;
        this.showtimeId = showtime.getId();
        this.seatIds = heldSeats.stream().map(Seat::getSeatId).toList();
        this.listener = listener;

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(560, 620);
        setMinimumSize(new Dimension(520, 560));
        setLocationRelativeTo(owner);

        this.ttlBadge = new StatusBadge(
                "TTL: " + formatMmSs(initialRemainingSeconds),
                VectorIcons.dot(ThemeTokens.ACCENT_GOLD_TEXT, 10),
                ThemeTokens.BRAND_PRIMARY,
                ThemeTokens.ACCENT_GOLD,
                ThemeTokens.ACCENT_GOLD_TEXT
        );

        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(ThemeTokens.BG_CANVAS);
        root.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));

        // 1. Header
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        JLabel title = new JLabel("Xác nhận & Thanh toán");
        title.setFont(ThemeTokens.FONT_H2);
        title.setForeground(ThemeTokens.TEXT_PRIMARY);
        header.add(title, BorderLayout.WEST);
        header.add(ttlBadge, BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);

        // 2. Center content
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);

        body.add(buildSummaryCard(movieTitle, showtime, heldSeats));
        body.add(Box.createVerticalStrut(14));
        body.add(buildMethodSelection());
        body.add(Box.createVerticalStrut(12));

        CinemaTheme.stylePrimaryButton(initButton, 42);
        initButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        initButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        body.add(initButton);
        body.add(Box.createVerticalStrut(10));

        errorLabel.setFont(ThemeTokens.FONT_CAPTION);
        errorLabel.setForeground(ThemeTokens.STATUS_DANGER);
        errorLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        errorLabel.setVisible(false);
        body.add(errorLabel);

        buildPendingSection();
        pendingPanel.setVisible(false);
        body.add(pendingPanel);

        root.add(body, BorderLayout.CENTER);
        setContentPane(root);

        wireActions();
        updateCountdown(initialRemainingSeconds);

        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );
    }

    private JPanel buildSummaryCard(String movieTitle, Showtime showtime, List<Seat> heldSeats) {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(ThemeTokens.BG_SURFACE);
        card.setBorder(CinemaTheme.createCardBorder(14));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 125));

        JLabel movieLbl = new JLabel(movieTitle != null ? movieTitle : "Suất chiếu " + showtime.getId());
        movieLbl.setFont(ThemeTokens.FONT_H3);
        movieLbl.setForeground(ThemeTokens.TEXT_PRIMARY);

        JLabel showLbl = new JLabel(String.format("Phòng: %s  •  Ghế: %s",
                showtime.getRoomName(), String.join(", ", seatIds)));
        showLbl.setFont(ThemeTokens.FONT_BODY);
        showLbl.setForeground(ThemeTokens.TEXT_SECONDARY);

        BigDecimal total = heldSeats.stream()
                .map(s -> s.getPrice() != null ? s.getPrice() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        JLabel totalLbl = new JLabel("Tổng thanh toán: " + VND_FORMAT.format(total) + " VND");
        totalLbl.setFont(ThemeTokens.FONT_MONO);
        totalLbl.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);

        card.add(movieLbl);
        card.add(Box.createVerticalStrut(4));
        card.add(showLbl);
        card.add(Box.createVerticalStrut(8));
        card.add(totalLbl);
        return card;
    }

    private JPanel buildMethodSelection() {
        JPanel wrap = new JPanel();
        wrap.setLayout(new BoxLayout(wrap, BoxLayout.Y_AXIS));
        wrap.setOpaque(false);
        wrap.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel label = new JLabel("Chọn phương thức thanh toán");
        label.setFont(ThemeTokens.FONT_CAPTION);
        label.setForeground(ThemeTokens.TEXT_SECONDARY);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        wrap.add(label);
        wrap.add(Box.createVerticalStrut(6));

        ButtonGroup group = new ButtonGroup();
        group.add(mockRadio);
        group.add(vnPayRadio);
        group.add(moMoRadio);

        JPanel radios = new JPanel(new GridLayout(3, 1, 0, 6));
        radios.setOpaque(false);
        radios.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (JRadioButton rb : List.of(mockRadio, vnPayRadio, moMoRadio)) {
            rb.setBackground(ThemeTokens.BG_ELEVATED);
            rb.setForeground(ThemeTokens.TEXT_PRIMARY);
            rb.setFont(ThemeTokens.FONT_BODY);
            rb.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
            radios.add(rb);
        }
        wrap.add(radios);
        return wrap;
    }

    private void buildPendingSection() {
        pendingPanel.setLayout(new BoxLayout(pendingPanel, BoxLayout.Y_AXIS));
        pendingPanel.setBackground(ThemeTokens.BG_SURFACE);
        pendingPanel.setBorder(CinemaTheme.createCardBorder(14));
        pendingPanel.setAlignmentX(Component.LEFT_ALIGNMENT);

        bookingIdLabel.setFont(ThemeTokens.FONT_MONO);
        bookingIdLabel.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);
        bookingIdLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        JPanel qrWrap = new JPanel(new BorderLayout());
        qrWrap.setBackground(Color.WHITE);
        qrWrap.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        qrWrap.setMaximumSize(new Dimension(162, 162));
        qrWrap.setAlignmentX(Component.CENTER_ALIGNMENT);
        qrWrap.add(qrImageLabel, BorderLayout.CENTER);

        qrCaptionLabel.setFont(ThemeTokens.FONT_CAPTION);
        qrCaptionLabel.setForeground(ThemeTokens.TEXT_MUTED);
        qrCaptionLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 6));
        actions.setOpaque(false);
        CinemaTheme.stylePrimaryButton(confirmMockButton, 38);
        CinemaTheme.styleSecondaryButton(openUrlButton, 36);
        CinemaTheme.styleSecondaryButton(checkStatusButton, 36);
        CinemaTheme.styleDangerButton(cancelOrderButton, 36);

        actions.add(confirmMockButton);
        actions.add(openUrlButton);
        actions.add(checkStatusButton);
        actions.add(cancelOrderButton);

        pendingPanel.add(bookingIdLabel);
        pendingPanel.add(Box.createVerticalStrut(10));
        pendingPanel.add(qrWrap);
        pendingPanel.add(Box.createVerticalStrut(6));
        pendingPanel.add(qrCaptionLabel);
        pendingPanel.add(Box.createVerticalStrut(10));
        pendingPanel.add(actions);
    }

    private void wireActions() {
        initButton.addActionListener(e -> performInitPayment());
        confirmMockButton.addActionListener(e -> performConfirmMock());
        checkStatusButton.addActionListener(e -> performCheckStatus());
        cancelOrderButton.addActionListener(e -> performCancelBooking());
        openUrlButton.addActionListener(e -> openPaymentUrlInBrowser());
    }

    private void performInitPayment() {
        hideError();
        PaymentMethod method = mockRadio.isSelected() ? PaymentMethod.MOCK
                : (vnPayRadio.isSelected() ? PaymentMethod.VNPAY : PaymentMethod.MOMO);
        User customer = controller.getCurrentUser();

        initButton.setEnabled(false);
        initButton.setText("Đang khởi tạo đơn...");

        new SwingWorker<PaymentInitResponse, Void>() {
            @Override
            protected PaymentInitResponse doInBackground() throws Exception {
                return controller.initPayment(showtimeId, seatIds, customer, method);
            }

            @Override
            protected void done() {
                initButton.setEnabled(true);
                initButton.setText("Khởi tạo đơn thanh toán");
                try {
                    currentInit = get();
                    showPendingState(currentInit);
                } catch (Exception ex) {
                    showError(unwrapMessage(ex));
                }
            }
        }.execute();
    }

    private void showPendingState(PaymentInitResponse initRes) {
        initButton.setVisible(false);
        mockRadio.setEnabled(false);
        vnPayRadio.setEnabled(false);
        moMoRadio.setEnabled(false);

        bookingIdLabel.setText("MÃ ĐƠN: " + initRes.getBookingId() + " (" + initRes.getPaymentMethod() + ")");
        ImageIcon icon = QrCodeRenderer.renderQrIcon(initRes.getQrData(), 144);
        if (icon != null) {
            qrImageLabel.setIcon(icon);
            qrImageLabel.setText("");
        } else {
            qrImageLabel.setText("QR");
        }
        qrCaptionLabel.setText(initRes.getPaymentMethod() == PaymentMethod.MOCK
                ? "Chế độ DEMO: Bấm 'Xác nhận thanh toán ngay' để chốt vé & xuất QR"
                : "Hoàn tất thanh toán trên trang VNPay/MoMo — vé sẽ tự cập nhật khi có IPN");

        confirmMockButton.setVisible(initRes.getPaymentMethod() == PaymentMethod.MOCK);
        openUrlButton.setVisible(initRes.getPaymentUrl() != null && !initRes.getPaymentUrl().isBlank());
        pendingPanel.setVisible(true);
        revalidate();
        repaint();
    }

    private void performConfirmMock() {
        if (currentInit == null) {
            return;
        }
        hideError();
        confirmMockButton.setEnabled(false);
        confirmMockButton.setText("Đang chốt vé...");

        new SwingWorker<BookingResultResponse, Void>() {
            @Override
            protected BookingResultResponse doInBackground() throws Exception {
                return controller.confirmMockPayment(currentInit.getBookingId());
            }

            @Override
            protected void done() {
                confirmMockButton.setEnabled(true);
                confirmMockButton.setText("Xác nhận thanh toán ngay");
                try {
                    BookingResultResponse result = get();
                    dispose();
                    if (listener != null) {
                        listener.onPaymentCompleted(result);
                    }
                } catch (Exception ex) {
                    showError(unwrapMessage(ex));
                }
            }
        }.execute();
    }

    private void performCheckStatus() {
        if (currentInit == null) {
            return;
        }
        hideError();
        checkStatusButton.setEnabled(false);

        new SwingWorker<BookingResultResponse, Void>() {
            @Override
            protected BookingResultResponse doInBackground() throws Exception {
                return controller.checkPaymentStatus(currentInit.getBookingId());
            }

            @Override
            protected void done() {
                checkStatusButton.setEnabled(true);
                try {
                    BookingResultResponse status = get();
                    if (status.getStatus() == BookingStatus.PAID) {
                        dispose();
                        if (listener != null) {
                            listener.onPaymentCompleted(status);
                        }
                    } else {
                        qrCaptionLabel.setText("Trạng thái hiện tại: " + status.getStatus() + " — " + status.getMessage());
                    }
                } catch (Exception ex) {
                    showError(unwrapMessage(ex));
                }
            }
        }.execute();
    }

    private void performCancelBooking() {
        if (currentInit == null) {
            dispose();
            return;
        }
        hideError();
        cancelOrderButton.setEnabled(false);

        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                return controller.cancelBooking(currentInit.getBookingId());
            }

            @Override
            protected void done() {
                cancelOrderButton.setEnabled(true);
                try {
                    get();
                    dispose();
                    if (listener != null) {
                        listener.onBookingCancelled();
                    }
                } catch (Exception ex) {
                    showError(unwrapMessage(ex));
                }
            }
        }.execute();
    }

    private void openPaymentUrlInBrowser() {
        if (currentInit == null || currentInit.getPaymentUrl() == null) {
            return;
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(currentInit.getPaymentUrl()));
            } else {
                showError("Không mở được trình duyệt tự động. URL: " + currentInit.getPaymentUrl());
            }
        } catch (Exception ex) {
            showError("Lỗi mở URL thanh toán: " + ex.getMessage());
        }
    }

    public void updateCountdown(long remainingSeconds) {
        if (remainingSeconds <= 0) {
            ttlBadge.updateState(
                    "HẾT HẠN",
                    VectorIcons.alert(ThemeTokens.STATUS_DANGER, 12),
                    ThemeTokens.STATUS_DANGER_BG,
                    ThemeTokens.STATUS_DANGER,
                    ThemeTokens.SEAT_BOOKED_FG
            );
            return;
        }
        boolean urgent = remainingSeconds < 30;
        ttlBadge.updateState(
                "TTL: " + formatMmSs(remainingSeconds),
                VectorIcons.dot(urgent ? ThemeTokens.STATUS_DANGER : ThemeTokens.ACCENT_GOLD_TEXT, 10),
                urgent ? ThemeTokens.STATUS_DANGER_BG : ThemeTokens.BRAND_PRIMARY,
                urgent ? ThemeTokens.STATUS_DANGER : ThemeTokens.ACCENT_GOLD,
                urgent ? ThemeTokens.SEAT_BOOKED_FG : ThemeTokens.ACCENT_GOLD_TEXT
        );
    }

    public void onExternalBookingCompleted(BookingResultResponse result) {
        if (currentInit != null && currentInit.getBookingId().equals(result.getBookingId())) {
            dispose();
            if (listener != null) {
                listener.onPaymentCompleted(result);
            }
        }
    }

    private void showError(String msg) {
        errorLabel.setText(msg);
        errorLabel.setVisible(true);
    }

    private void hideError() {
        errorLabel.setVisible(false);
    }

    private static String formatMmSs(long seconds) {
        long safe = Math.max(0L, seconds);
        return String.format("%02d:%02d", safe / 60, safe % 60);
    }

    private static String unwrapMessage(Throwable ex) {
        Throwable cur = ex;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getMessage() != null ? cur.getMessage() : cur.getClass().getSimpleName();
    }
}
