package com.cinema.client.controller;

import com.cinema.client.network.ServerConnection;
import com.cinema.client.network.UdpServerDiscovery;
import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.enums.MessageType;
import com.cinema.shared.enums.PaymentMethod;
import com.cinema.shared.enums.SeatStatus;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.model.Movie;
import com.cinema.shared.model.Seat;
import com.cinema.shared.model.Showtime;
import com.cinema.shared.model.User;
import com.cinema.shared.protocol.DiscoveryProtocol;
import com.cinema.shared.protocol.Message;
import com.cinema.shared.protocol.dto.AuthResponse;
import com.cinema.shared.protocol.dto.BookingResultResponse;
import com.cinema.shared.protocol.dto.ConfirmBookingRequest;
import com.cinema.shared.protocol.dto.HoldSeatRequest;
import com.cinema.shared.protocol.dto.HoldSeatResponse;
import com.cinema.shared.protocol.dto.LoginRequest;
import com.cinema.shared.protocol.dto.PaymentInitResponse;
import com.cinema.shared.protocol.dto.RegisterRequest;
import com.cinema.shared.protocol.dto.ReleaseSeatRequest;
import com.cinema.shared.protocol.dto.ResumeSessionResponse;
import com.cinema.shared.protocol.dto.SeatUpdateEvent;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Bộ điều khiển trung tâm phía Client: kết nối ServerConnection, quản lý phiên đăng nhập,
 * luồng tra cứu phim/suất chiếu/ghế, giữ ghế + đếm ngược TTL và thanh toán.
 */
public class BookingController implements AutoCloseable {

    private final ServerConnection connection;
    private final List<ClientEventListener> listeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService countdownExecutor;

    private ScheduledFuture<?> countdownTask;
    private volatile User currentUser;
    private volatile String currentShowtimeId;
    private volatile Instant holdExpiresAt;

    public BookingController() {
        this(new ServerConnection());
    }

    public BookingController(ServerConnection connection) {
        this.connection = connection;
        this.countdownExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "client-hold-countdown");
            t.setDaemon(true);
            return t;
        });

        this.connection.setPushHandler(new ServerConnection.PushHandler() {
            @Override
            public void onSeatsUpdated(SeatUpdateEvent event) {
                for (ClientEventListener listener : listeners) {
                    listener.onSeatsUpdated(event);
                }
            }

            @Override
            public void onBookingCompleted(BookingResultResponse result) {
                stopCountdown();
                for (ClientEventListener listener : listeners) {
                    listener.onBookingCompleted(result);
                }
            }

            @Override
            public void onDisconnected(String reason) {
                if (!connection.isAutoReconnectEnabled()) {
                    stopCountdown();
                    currentUser = null;
                }
                for (ClientEventListener listener : listeners) {
                    listener.onDisconnected(reason);
                }
            }

            @Override
            public void onReconnecting(int attempt, int maxAttempts, long delayMillis) {
                for (ClientEventListener listener : listeners) {
                    listener.onReconnecting(attempt, maxAttempts, delayMillis);
                }
            }

            @Override
            public void onReconnected(ResumeSessionResponse resumedSession) {
                if (resumedSession != null) {
                    currentUser = resumedSession.getUser();
                } else {
                    stopCountdown();
                    currentUser = null;
                }
                for (ClientEventListener listener : listeners) {
                    listener.onReconnected(connection.getClientId(), currentUser);
                }
            }

            @Override
            public void onSessionExpired(String reason) {
                stopCountdown();
                currentUser = null;
                for (ClientEventListener listener : listeners) {
                    listener.onSessionExpired(reason);
                }
            }

            @Override
            public void onReconnectFailed(String reason) {
                stopCountdown();
                currentUser = null;
                for (ClientEventListener listener : listeners) {
                    listener.onReconnectFailed(reason);
                }
            }
        });
    }

    public void addListener(ClientEventListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(ClientEventListener listener) {
        listeners.remove(listener);
    }

    public void connect(String host, int port) throws CinemaException {
        connection.connect(host, port);
        for (ClientEventListener listener : listeners) {
            listener.onConnected(connection.getClientId(), connection.getHoldDurationSeconds());
        }
    }

    public static List<DiscoveryProtocol.DiscoveredServer> discoverLanServers(
            int udpPort, long timeoutMillis, boolean includeLoopback) throws CinemaException {
        try {
            return new UdpServerDiscovery().discoverServers(udpPort, timeoutMillis, includeLoopback);
        } catch (IOException e) {
            throw new CinemaException(ErrorCode.NETWORK_TIMEOUT,
                    "Lỗi khi quét UDP LAN tìm Server: " + e.getMessage(), e);
        }
    }

    public static Optional<DiscoveryProtocol.DiscoveredServer> discoverFirstLanServer(
            int udpPort, long timeoutMillis, boolean includeLoopback) throws CinemaException {
        try {
            return new UdpServerDiscovery().discoverFirst(udpPort, timeoutMillis, includeLoopback);
        } catch (IOException e) {
            throw new CinemaException(ErrorCode.NETWORK_TIMEOUT,
                    "Lỗi khi quét UDP LAN tìm Server: " + e.getMessage(), e);
        }
    }

    public boolean isConnected() {
        return connection.isConnected();
    }

    public String getSessionToken() {
        return connection.getSessionToken();
    }

    public boolean isTlsEnabled() {
        return connection.isTlsEnabled();
    }

    public String getClientId() {
        return connection.getClientId();
    }

    public boolean ping() throws CinemaException {
        Message res = connection.sendRequest(MessageType.PING, null);
        return res.isSuccess();
    }

    public User getCurrentUser() {
        return currentUser;
    }

    public String getCurrentShowtimeId() {
        return currentShowtimeId;
    }

    public Instant getHoldExpiresAt() {
        return holdExpiresAt;
    }

    public boolean isMyHeldSeat(Seat seat) {
        String myId = connection.getClientId();
        if (seat == null
                || seat.getStatus() != SeatStatus.HOLDING
                || myId == null
                || seat.getHeldByClientId() == null) {
            return false;
        }
        if (!myId.trim().equals(seat.getHeldByClientId().trim())) {
            return false;
        }
        Instant expiry = seat.getHoldExpiresAt();
        return expiry == null || expiry.isAfter(Instant.now());
    }

    // --- Xác thực tài khoản ---

    public User register(String fullName, String email, String phone, String password) throws CinemaException {
        Message res = connection.sendRequest(
                MessageType.REGISTER,
                new RegisterRequest(fullName, email, phone, password)
        );
        AuthResponse auth = res.getPayloadAs(AuthResponse.class);
        this.currentUser = auth.getUser();
        return this.currentUser;
    }

    public User login(String email, String password) throws CinemaException {
        Message res = connection.sendRequest(
                MessageType.LOGIN,
                new LoginRequest(email, password)
        );
        AuthResponse auth = res.getPayloadAs(AuthResponse.class);
        this.currentUser = auth.getUser();
        return this.currentUser;
    }

    public void logout() throws CinemaException {
        connection.sendRequest(MessageType.LOGOUT, null);
        this.currentUser = null;
    }

    // --- Tra cứu ---

    @SuppressWarnings("unchecked")
    public List<Movie> getMovies() throws CinemaException {
        Message res = connection.sendRequest(MessageType.GET_MOVIES, null);
        return (List<Movie>) res.getPayload();
    }

    @SuppressWarnings("unchecked")
    public List<Showtime> getShowtimes(String movieId) throws CinemaException {
        Message res = connection.sendRequest(MessageType.GET_SHOWTIMES, movieId);
        return (List<Showtime>) res.getPayload();
    }

    @SuppressWarnings("unchecked")
    public List<Seat> getSeats(String showtimeId) throws CinemaException {
        this.currentShowtimeId = showtimeId;
        Message res = connection.sendRequest(MessageType.GET_SEATS, showtimeId);
        return (List<Seat>) res.getPayload();
    }

    // --- Đặt vé 2 bước ---

    public HoldSeatResponse holdSeats(String showtimeId, List<String> seatIds) throws CinemaException {
        Message res = connection.sendRequest(MessageType.HOLD_SEATS, new HoldSeatRequest(showtimeId, seatIds));
        HoldSeatResponse holdResponse = res.getPayloadAs(HoldSeatResponse.class);
        startCountdown(holdResponse.getHoldExpiresAt());
        return holdResponse;
    }

    public boolean releaseSeats(String showtimeId, List<String> seatIds) throws CinemaException {
        Message res = connection.sendRequest(MessageType.RELEASE_SEATS, new ReleaseSeatRequest(showtimeId, seatIds));
        boolean released = Boolean.TRUE.equals(res.getPayloadAs(Boolean.class));
        if (released) {
            stopCountdown();
        }
        return released;
    }

    public PaymentInitResponse initPayment(String showtimeId, List<String> seatIds,
                                           User customer, PaymentMethod paymentMethod) throws CinemaException {
        User effectiveCustomer = customer != null ? customer : currentUser;
        Message res = connection.sendRequest(
                MessageType.INIT_PAYMENT,
                new ConfirmBookingRequest(showtimeId, seatIds, effectiveCustomer, paymentMethod)
        );
        return res.getPayloadAs(PaymentInitResponse.class);
    }

    public BookingResultResponse confirmMockPayment(String bookingId) throws CinemaException {
        Message res = connection.sendRequest(MessageType.CONFIRM_PAYMENT, bookingId);
        stopCountdown();
        return res.getPayloadAs(BookingResultResponse.class);
    }

    public BookingResultResponse checkPaymentStatus(String bookingId) throws CinemaException {
        Message res = connection.sendRequest(MessageType.CHECK_PAYMENT_STATUS, bookingId);
        return res.getPayloadAs(BookingResultResponse.class);
    }

    public boolean cancelBooking(String bookingId) throws CinemaException {
        Message res = connection.sendRequest(MessageType.CANCEL_BOOKING, bookingId);
        boolean cancelled = Boolean.TRUE.equals(res.getPayloadAs(Boolean.class));
        if (cancelled) {
            stopCountdown();
        }
        return cancelled;
    }

    private synchronized void startCountdown(Instant expiresAt) {
        stopCountdown();
        this.holdExpiresAt = expiresAt;
        if (expiresAt == null) {
            return;
        }
        this.countdownTask = countdownExecutor.scheduleAtFixedRate(() -> {
            long remainingMillis = Duration.between(Instant.now(), expiresAt).toMillis();
            if (remainingMillis <= 0) {
                stopCountdown();
                for (ClientEventListener listener : listeners) {
                    listener.onHoldCountdownTick(0);
                    listener.onHoldExpired();
                }
            } else {
                long remainingSeconds = (remainingMillis + 999L) / 1000L;
                for (ClientEventListener listener : listeners) {
                    listener.onHoldCountdownTick(remainingSeconds);
                }
            }
        }, 0, 1, TimeUnit.SECONDS);
    }

    private synchronized void stopCountdown() {
        this.holdExpiresAt = null;
        if (countdownTask != null) {
            countdownTask.cancel(false);
            countdownTask = null;
        }
    }

    @Override
    public void close() {
        stopCountdown();
        connection.close();
        countdownExecutor.shutdownNow();
    }
}
