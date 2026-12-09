package com.cinema.client.ui;

import com.cinema.client.config.ClientConfig;
import com.cinema.client.controller.BookingController;
import com.cinema.client.controller.ClientEventListener;
import com.cinema.client.ui.panels.ConnectAndAuthPanel;
import com.cinema.client.ui.panels.SeatBookingPanel;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.model.User;
import com.cinema.shared.protocol.dto.BookingResultResponse;
import com.cinema.shared.protocol.dto.SeatUpdateEvent;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * Cửa sổ chính của Cinema Client (Java Swing + FlatLaf), điều phối chuyển cảnh
 * giữa màn hình Kết nối/Đăng nhập và màn hình Sơ đồ ghế Realtime.
 * Mọi sự kiện push từ mạng đều được đẩy về Event Dispatch Thread qua {@link SwingUtilities#invokeLater}.
 */
public class CinemaClientFrame extends JFrame {

    private static final String CARD_AUTH = "AUTH";
    private static final String CARD_BOOKING = "BOOKING";

    private final ClientConfig clientConfig;
    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cardsPanel = new JPanel(cardLayout);

    private final ConnectAndAuthPanel connectAndAuthPanel;
    private final SeatBookingPanel seatBookingPanel;

    private volatile BookingController activeController;
    private volatile String activeCard = CARD_AUTH;

    public CinemaClientFrame(ClientConfig clientConfig) {
        super("Cinema Ticket Booking — Đặt vé xem phim qua mạng");
        this.clientConfig = clientConfig;

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1340, 820);
        setMinimumSize(new Dimension(1160, 720));
        setLocationRelativeTo(null);

        this.connectAndAuthPanel = new ConnectAndAuthPanel(clientConfig, new ConnectAndAuthPanel.AuthCallbacks() {
            @Override
            public BookingController connect(String host, int port, boolean useTls) throws CinemaException {
                return openConnection(host, port, useTls);
            }

            @Override
            public BookingController getCurrentController() {
                return activeController;
            }

            @Override
            public void onAuthenticated(User user) {
                activeCard = CARD_BOOKING;
                seatBookingPanel.bindSession(activeController, user);
                cardLayout.show(cardsPanel, CARD_BOOKING);
            }
        });

        this.seatBookingPanel = new SeatBookingPanel(bannerMessage -> {
            activeCard = CARD_AUTH;
            BookingController ctrl = activeController;
            if (ctrl != null && ctrl.isConnected()) {
                connectAndAuthPanel.markConnected(ctrl);
            } else {
                connectAndAuthPanel.resetToDisconnected(bannerMessage);
            }
            cardLayout.show(cardsPanel, CARD_AUTH);
        });

        cardsPanel.add(connectAndAuthPanel, CARD_AUTH);
        cardsPanel.add(seatBookingPanel, CARD_BOOKING);
        setContentPane(cardsPanel);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                closeActiveControllerQuietly();
            }
        });

        SwingUtilities.invokeLater(connectAndAuthPanel::triggerLanScan);
    }

    private BookingController openConnection(String host, int port, boolean useTls) throws CinemaException {
        closeActiveControllerQuietly();
        BookingController controller = new BookingController(clientConfig.createServerConnection(useTls));
        controller.addListener(createEdtBridgeListener(controller));
        controller.connect(host, port);
        this.activeController = controller;
        return controller;
    }

    private ClientEventListener createEdtBridgeListener(BookingController ownerController) {
        return new ClientEventListener() {
            @Override
            public void onSeatsUpdated(SeatUpdateEvent event) {
                SwingUtilities.invokeLater(() -> {
                    if (activeController == ownerController && CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleSeatsUpdated(event);
                    }
                });
            }

            @Override
            public void onBookingCompleted(BookingResultResponse result) {
                SwingUtilities.invokeLater(() -> {
                    if (activeController == ownerController && CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleBookingCompleted(result);
                    }
                });
            }

            @Override
            public void onHoldCountdownTick(long remainingSeconds) {
                SwingUtilities.invokeLater(() -> {
                    if (activeController == ownerController && CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleCountdownTick(remainingSeconds);
                    }
                });
            }

            @Override
            public void onHoldExpired() {
                SwingUtilities.invokeLater(() -> {
                    if (activeController == ownerController && CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleHoldExpired();
                    }
                });
            }

            @Override
            public void onDisconnected(String reason) {
                SwingUtilities.invokeLater(() -> {
                    if (activeController != ownerController) {
                        return;
                    }
                    if (CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleDisconnected(reason);
                    } else {
                        connectAndAuthPanel.resetToDisconnected("Mất kết nối tới Server: " + reason);
                    }
                });
            }

            @Override
            public void onReconnecting(int attempt, int maxAttempts, long delayMillis) {
                SwingUtilities.invokeLater(() -> {
                    if (activeController == ownerController && CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleReconnecting(attempt, maxAttempts, delayMillis);
                    }
                });
            }

            @Override
            public void onReconnected(String clientId, User restoredUser) {
                SwingUtilities.invokeLater(() -> {
                    if (activeController == ownerController && CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleReconnected(ownerController, restoredUser);
                    }
                });
            }

            @Override
            public void onSessionExpired(String reason) {
                SwingUtilities.invokeLater(() -> {
                    if (activeController == ownerController && CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleSessionExpired(reason);
                    }
                });
            }

            @Override
            public void onReconnectFailed(String reason) {
                SwingUtilities.invokeLater(() -> {
                    if (activeController == ownerController && CARD_BOOKING.equals(activeCard)) {
                        seatBookingPanel.handleReconnectFailed(reason);
                    }
                });
            }
        };
    }

    private void closeActiveControllerQuietly() {
        BookingController ctrl = this.activeController;
        this.activeController = null;
        if (ctrl != null) {
            Thread.ofVirtual().name("client-ui-close").start(() -> {
                try {
                    ctrl.close();
                } catch (Exception ignored) {
                }
            });
        }
    }
}
