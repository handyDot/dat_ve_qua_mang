package com.cinema.client.network;

import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.enums.MessageType;
import com.cinema.shared.exception.AuthException;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.exception.InvalidBookingException;
import com.cinema.shared.exception.NetworkTimeoutException;
import com.cinema.shared.exception.SeatHoldExpiredException;
import com.cinema.shared.exception.TicketSoldOutException;
import com.cinema.shared.protocol.Message;
import com.cinema.shared.protocol.SerializationFilter;
import com.cinema.shared.protocol.dto.BookingResultResponse;
import com.cinema.shared.protocol.dto.SeatUpdateEvent;
import com.cinema.shared.protocol.dto.WelcomeEvent;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Quản lý kết nối TCP Socket từ Client lên Cinema Server.
 */
public class ServerConnection implements AutoCloseable {

    public interface PushHandler {
        default void onSeatsUpdated(SeatUpdateEvent event) {
        }

        default void onBookingCompleted(BookingResultResponse result) {
        }

        default void onDisconnected(String reason) {
        }
    }

    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final long DEFAULT_REQUEST_TIMEOUT_MS = 10_000;
    private static final long HEARTBEAT_INTERVAL_MS = 20_000;

    private final RequestCallbackRegistry callbackRegistry = new RequestCallbackRegistry();
    private final Object sendLock = new Object();

    private Socket socket;
    private ObjectOutputStream oos;
    private ObjectInputStream ois;
    private ServerListenerThread listenerThread;
    private ScheduledExecutorService heartbeatExecutor;
    private volatile PushHandler pushHandler;

    private volatile String clientId;
    private volatile int holdDurationSeconds = 300;
    private volatile boolean connected = false;

    public void setPushHandler(PushHandler pushHandler) {
        this.pushHandler = pushHandler;
    }

    public synchronized void connect(String host, int port) throws CinemaException {
        if (connected) {
            return;
        }
        CompletableFuture<WelcomeEvent> welcomeFuture = new CompletableFuture<>();
        try {
            this.socket = new Socket();
            this.socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            this.socket.setTcpNoDelay(true);

            // Tạo ObjectOutputStream và flush() trước ObjectInputStream
            this.oos = new ObjectOutputStream(socket.getOutputStream());
            this.oos.flush();
            this.ois = new ObjectInputStream(socket.getInputStream());
            this.ois.setObjectInputFilter(SerializationFilter.createProtocolFilter());

            this.listenerThread = new ServerListenerThread(
                    ois,
                    callbackRegistry,
                    welcome -> {
                        this.clientId = welcome.getClientId();
                        this.holdDurationSeconds = welcome.getHoldDurationSeconds();
                        welcomeFuture.complete(welcome);
                    },
                    event -> {
                        if (pushHandler != null) {
                            pushHandler.onSeatsUpdated(event);
                        }
                    },
                    result -> {
                        if (pushHandler != null) {
                            pushHandler.onBookingCompleted(result);
                        }
                    },
                    reason -> {
                        this.connected = false;
                        welcomeFuture.completeExceptionally(new NetworkTimeoutException(reason));
                        if (pushHandler != null) {
                            pushHandler.onDisconnected(reason);
                        }
                    });
            this.connected = true;
            this.listenerThread.start();

            welcomeFuture.get(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            startHeartbeat();
        } catch (TimeoutException e) {
            close();
            throw new NetworkTimeoutException("Server không phản hồi gói chào WELCOME kịp thời", e);
        } catch (IOException e) {
            close();
            throw new NetworkTimeoutException(
                    "Không thể kết nối tới Server " + host + ":" + port + " - " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            close();
            throw new NetworkTimeoutException("Bị gián đoạn khi kết nối tới Server", e);
        } catch (ExecutionException e) {
            close();
            throw new NetworkTimeoutException("Kết nối thất bại: " + e.getCause().getMessage(), e.getCause());
        }
    }

    public Message sendRequest(MessageType type, Object payload) throws CinemaException {
        return sendRequest(type, payload, DEFAULT_REQUEST_TIMEOUT_MS);
    }

    public Message sendRequest(MessageType type, Object payload, long timeoutMillis) throws CinemaException {
        if (!connected || socket == null || socket.isClosed()) {
            throw new NetworkTimeoutException("Chưa kết nối tới Server");
        }

        Message request = Message.request(type, clientId, payload);
        CompletableFuture<Message> responseFuture = callbackRegistry.register(request.getRequestId());

        try {
            synchronized (sendLock) {
                oos.reset();
                oos.writeObject(request);
                oos.flush();
            }
            Message response = responseFuture.get(timeoutMillis, TimeUnit.MILLISECONDS);
            if (!response.isSuccess()) {
                throw translateException(response);
            }
            return response;
        } catch (TimeoutException e) {
            callbackRegistry.remove(request.getRequestId());
            throw new NetworkTimeoutException("Quá thời gian chờ phản hồi cho lệnh " + type, e);
        } catch (IOException e) {
            callbackRegistry.remove(request.getRequestId());
            throw new NetworkTimeoutException("Lỗi gửi yêu cầu qua mạng: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            callbackRegistry.remove(request.getRequestId());
            throw new NetworkTimeoutException("Luồng yêu cầu bị gián đoạn", e);
        } catch (ExecutionException e) {
            callbackRegistry.remove(request.getRequestId());
            if (e.getCause() instanceof CinemaException ce) {
                throw ce;
            }
            throw new NetworkTimeoutException("Lỗi mạng khi chờ phản hồi: " + e.getCause().getMessage(), e.getCause());
        }
    }

    private CinemaException translateException(Message response) {
        ErrorCode code = response.getErrorCode() != null ? response.getErrorCode() : ErrorCode.UNKNOWN_ERROR;
        String msg = response.getErrorMessage() != null ? response.getErrorMessage() : "Lỗi không xác định từ Server";
        return switch (code) {
            case TICKET_SOLD_OUT, SEAT_ALREADY_HELD -> new TicketSoldOutException(msg, response.getErrorSeatIds());
            case SEAT_HOLD_EXPIRED -> new SeatHoldExpiredException(msg, response.getErrorSeatIds());
            case AUTH_FAILED, EMAIL_ALREADY_EXISTS, UNAUTHORIZED -> new AuthException(code, msg);
            case NETWORK_TIMEOUT -> new NetworkTimeoutException(msg);
            case INVALID_REQUEST, RESOURCE_NOT_FOUND, BOOKING_INVALID_STATE -> new InvalidBookingException(code, msg);
            default -> new CinemaException(code, msg, response.getErrorSeatIds());
        };
    }

    public String getClientId() {
        return clientId;
    }

    public int getHoldDurationSeconds() {
        return holdDurationSeconds;
    }

    public boolean isConnected() {
        return connected && socket != null && !socket.isClosed();
    }

    @Override
    public synchronized void close() {
        boolean wasConnected = connected;
        connected = false;
        stopHeartbeat();
        if (wasConnected && oos != null && socket != null && !socket.isClosed()) {
            try {
                synchronized (sendLock) {
                    oos.reset();
                    oos.writeObject(Message.request(MessageType.DISCONNECT, clientId, null));
                    oos.flush();
                }
            } catch (IOException ignored) {
            }
        }
        if (listenerThread != null) {
            listenerThread.stopListening();
        }
        callbackRegistry.failAll(new NetworkTimeoutException("Kết nối đã đóng"));
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }

    private void startHeartbeat() {
        stopHeartbeat();
        this.heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "client-ping-heartbeat");
            t.setDaemon(true);
            return t;
        });
        this.heartbeatExecutor.scheduleAtFixedRate(() -> {
            if (!isConnected()) {
                return;
            }
            try {
                sendRequest(MessageType.PING, null, 5_000);
            } catch (CinemaException ignored) {
            }
        }, HEARTBEAT_INTERVAL_MS, HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void stopHeartbeat() {
        if (heartbeatExecutor != null) {
            heartbeatExecutor.shutdownNow();
            heartbeatExecutor = null;
        }
    }
}
