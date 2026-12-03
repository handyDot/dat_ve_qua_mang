package com.cinema.server.network;

import com.cinema.server.service.AuthService;
import com.cinema.server.service.TicketManager;
import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.enums.MessageType;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.exception.InvalidBookingException;
import com.cinema.shared.model.User;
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
import com.cinema.shared.protocol.dto.WelcomeEvent;

import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.util.UUID;

/**
 * Luồng xử lý riêng cho từng kết nối Client qua TCP Socket.
 * Đảm bảo khởi tạo ObjectOutputStream trước ObjectInputStream và gọi reset() khi gửi.
 */
public class ClientHandler implements Runnable {

    /**
     * Hook điều phối các lệnh đặt vé & thanh toán sang BookingService.
     */
    public interface BookingCommandDelegate {
        PaymentInitResponse initPayment(ConfirmBookingRequest request, String clientId) throws CinemaException;
        BookingResultResponse confirmPayment(String bookingId, String clientId) throws CinemaException;
        BookingResultResponse checkPaymentStatus(String bookingId, String clientId) throws CinemaException;
        boolean cancelBooking(String bookingId, String clientId) throws CinemaException;
    }

    private final String clientId;
    private final Socket socket;
    private final TicketManager ticketManager;
    private final ClientSessionRegistry sessionRegistry;
    private final BookingCommandDelegate bookingDelegate;
    private final AuthService authService;
    private final Object sendLock = new Object();

    private ObjectOutputStream oos;
    private ObjectInputStream ois;
    private volatile User authenticatedUser;
    private volatile boolean active = true;

    public ClientHandler(Socket socket,
                         TicketManager ticketManager,
                         ClientSessionRegistry sessionRegistry,
                         BookingCommandDelegate bookingDelegate,
                         AuthService authService) {
        this.clientId = "CLI-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        this.socket = socket;
        this.ticketManager = ticketManager;
        this.sessionRegistry = sessionRegistry;
        this.bookingDelegate = bookingDelegate;
        this.authService = authService;
    }

    public String getClientId() {
        return clientId;
    }

    public String getRemoteAddress() {
        return socket.getRemoteSocketAddress() != null
                ? socket.getRemoteSocketAddress().toString()
                : "unknown";
    }

    @Override
    public void run() {
        try {
            // BẮT BUỘC: tạo ObjectOutputStream và flush() TRƯỚC ObjectInputStream để tránh deadlock
            this.oos = new ObjectOutputStream(socket.getOutputStream());
            this.oos.flush();
            this.ois = new ObjectInputStream(socket.getInputStream());

            sessionRegistry.register(this);

            // Gửi gói WELCOME kèm clientId để Client phân biệt ghế do chính mình giữ
            sendMessageSafely(Message.push(
                    MessageType.WELCOME,
                    new WelcomeEvent(clientId, ticketManager.getHoldDurationSeconds())
            ));

            while (active && !socket.isClosed()) {
                Object obj = ois.readObject();
                if (!(obj instanceof Message request)) {
                    continue;
                }
                if (request.getType() == MessageType.DISCONNECT) {
                    break;
                }
                Message response = processRequest(request);
                if (response != null) {
                    sendMessageSafely(response);
                }
            }
        } catch (EOFException | SocketException ignored) {
            // Client đóng kết nối bình thường hoặc mất mạng đột ngột
        } catch (IOException | ClassNotFoundException e) {
            System.err.println("[ClientHandler:" + clientId + "] Lỗi đọc gói tin: " + e.getMessage());
        } finally {
            cleanup();
        }
    }

    private Message processRequest(Message request) {
        String requestId = request.getRequestId();
        MessageType type = request.getType();
        if (type == null) {
            return Message.error(requestId, MessageType.PONG, ErrorCode.INVALID_REQUEST, "Thiếu MessageType");
        }

        try {
            return switch (type) {
                case PING -> Message.ok(requestId, MessageType.PONG, "PONG");

                case REGISTER -> {
                    ensureAuthService();
                    RegisterRequest regReq = requirePayload(request, RegisterRequest.class);
                    User registered = authService.register(regReq);
                    this.authenticatedUser = registered;
                    sessionRegistry.setAuthenticatedUser(clientId, registered);
                    yield Message.ok(requestId, type, new AuthResponse(registered, clientId));
                }

                case LOGIN -> {
                    ensureAuthService();
                    LoginRequest loginReq = requirePayload(request, LoginRequest.class);
                    User loggedIn = authService.login(loginReq);
                    this.authenticatedUser = loggedIn;
                    sessionRegistry.setAuthenticatedUser(clientId, loggedIn);
                    yield Message.ok(requestId, type, new AuthResponse(loggedIn, clientId));
                }

                case LOGOUT -> {
                    this.authenticatedUser = null;
                    sessionRegistry.setAuthenticatedUser(clientId, null);
                    yield Message.ok(requestId, type, true);
                }

                case GET_MOVIES -> Message.ok(requestId, type, ticketManager.getMovies());

                case GET_SHOWTIMES -> {
                    String movieId = request.getPayloadAs(String.class);
                    yield Message.ok(requestId, type, ticketManager.getShowtimes(movieId));
                }

                case GET_SEATS -> {
                    String showtimeId = request.getPayloadAs(String.class);
                    sessionRegistry.setViewingShowtime(clientId, showtimeId);
                    yield Message.ok(requestId, type, ticketManager.getSeats(showtimeId));
                }

                case HOLD_SEATS -> {
                    HoldSeatRequest holdReq = requirePayload(request, HoldSeatRequest.class);
                    HoldSeatResponse holdRes = ticketManager.holdSeats(
                            holdReq.getShowtimeId(), holdReq.getSeatIds(), clientId);
                    yield Message.ok(requestId, type, holdRes);
                }

                case RELEASE_SEATS -> {
                    ReleaseSeatRequest releaseReq = requirePayload(request, ReleaseSeatRequest.class);
                    boolean released = ticketManager.releaseSeats(
                            releaseReq.getShowtimeId(), releaseReq.getSeatIds(), clientId);
                    yield Message.ok(requestId, type, released);
                }

                case INIT_PAYMENT -> {
                    ensureBookingDelegate();
                    ConfirmBookingRequest confirmReq = requirePayload(request, ConfirmBookingRequest.class);
                    if (confirmReq.getCustomer() == null && authenticatedUser != null) {
                        confirmReq.setCustomer(authenticatedUser);
                    }
                    yield Message.ok(requestId, type, bookingDelegate.initPayment(confirmReq, clientId));
                }

                case CONFIRM_PAYMENT -> {
                    ensureBookingDelegate();
                    String bookingId = requirePayload(request, String.class);
                    yield Message.ok(requestId, type, bookingDelegate.confirmPayment(bookingId, clientId));
                }

                case CHECK_PAYMENT_STATUS -> {
                    ensureBookingDelegate();
                    String bookingId = requirePayload(request, String.class);
                    yield Message.ok(requestId, type, bookingDelegate.checkPaymentStatus(bookingId, clientId));
                }

                case CANCEL_BOOKING -> {
                    ensureBookingDelegate();
                    String bookingId = requirePayload(request, String.class);
                    yield Message.ok(requestId, type, bookingDelegate.cancelBooking(bookingId, clientId));
                }

                default -> Message.error(requestId, type, ErrorCode.INVALID_REQUEST,
                        "Loại lệnh không được hỗ trợ từ Client: " + type);
            };
        } catch (CinemaException ex) {
            return Message.error(requestId, type, ex.getErrorCode(), ex.getMessage(), ex.getAffectedSeatIds());
        } catch (ClassCastException ex) {
            return Message.error(requestId, type, ErrorCode.INVALID_REQUEST, "Sai kiểu dữ liệu payload cho lệnh " + type);
        } catch (Exception ex) {
            return Message.error(requestId, type, ErrorCode.SERVER_ERROR, "Lỗi xử lý máy chủ: " + ex.getMessage());
        }
    }

    private <T> T requirePayload(Message request, Class<T> clazz) throws InvalidBookingException {
        T payload = request.getPayloadAs(clazz);
        if (payload == null) {
            throw new InvalidBookingException("Thiếu dữ liệu payload cho lệnh " + request.getType());
        }
        return payload;
    }

    private void ensureBookingDelegate() throws CinemaException {
        if (bookingDelegate == null) {
            throw new CinemaException(ErrorCode.SERVER_ERROR, "Dịch vụ đặt vé chưa được khởi tạo trên Server");
        }
    }

    private void ensureAuthService() throws CinemaException {
        if (authService == null) {
            throw new CinemaException(ErrorCode.SERVER_ERROR, "Dịch vụ xác thực chưa được khởi tạo trên Server");
        }
    }

    /**
     * Gửi gói tin xuống Client an toàn đa luồng.
     * Gọi oos.reset() để tránh lỗi ObjectOutputStream gửi lại bản cache cũ của Seat.
     */
    public boolean sendMessageSafely(Message message) {
        if (!active || socket.isClosed() || oos == null) {
            return false;
        }
        synchronized (sendLock) {
            try {
                oos.reset();
                oos.writeObject(message);
                oos.flush();
                return true;
            } catch (IOException e) {
                active = false;
                return false;
            }
        }
    }

    public void closeQuietly() {
        active = false;
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }

    private void cleanup() {
        active = false;
        authenticatedUser = null;
        sessionRegistry.unregister(clientId);
        ticketManager.releaseAllSeatsForClient(clientId);
        try {
            if (ois != null) {
                ois.close();
            }
        } catch (IOException ignored) {
        }
        try {
            if (oos != null) {
                oos.close();
            }
        } catch (IOException ignored) {
        }
        closeQuietly();
    }
}
