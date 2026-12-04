package com.cinema.server.network;

import com.cinema.server.service.AuthService;
import com.cinema.server.service.TicketManager;
import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.enums.MessageType;
import com.cinema.shared.protocol.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Máy chủ TCP Socket đa luồng giới hạn kết nối tối đa theo thread pool và timeout đọc (TB-02).
 */
public class SocketServer implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(SocketServer.class);
    private static final int DEFAULT_TEST_MAX_CONNECTIONS = 200;
    private static final int DEFAULT_READ_TIMEOUT_MS = 60_000;

    private final String host;
    private final int port;
    private final TicketManager ticketManager;
    private final ClientSessionRegistry sessionRegistry;
    private final ClientHandler.BookingCommandDelegate bookingDelegate;
    private final AuthService authService;
    private final boolean requireAuthForBooking;
    private final int maxConnections;
    private final int clientReadTimeoutMillis;
    private final Semaphore connectionPermits;
    private final ExecutorService clientExecutor;

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running = false;

    public SocketServer(int port,
                        TicketManager ticketManager,
                        ClientSessionRegistry sessionRegistry,
                        ClientHandler.BookingCommandDelegate bookingDelegate) {
        this("0.0.0.0", port, ticketManager, sessionRegistry, bookingDelegate, null);
    }

    public SocketServer(String host,
                        int port,
                        TicketManager ticketManager,
                        ClientSessionRegistry sessionRegistry,
                        ClientHandler.BookingCommandDelegate bookingDelegate) {
        this(host, port, ticketManager, sessionRegistry, bookingDelegate, null);
    }

    public SocketServer(String host,
                        int port,
                        TicketManager ticketManager,
                        ClientSessionRegistry sessionRegistry,
                        ClientHandler.BookingCommandDelegate bookingDelegate,
                        AuthService authService) {
        this(host, port, ticketManager, sessionRegistry, bookingDelegate, authService, false);
    }

    public SocketServer(String host,
                        int port,
                        TicketManager ticketManager,
                        ClientSessionRegistry sessionRegistry,
                        ClientHandler.BookingCommandDelegate bookingDelegate,
                        AuthService authService,
                        boolean requireAuthForBooking) {
        this(host, port, ticketManager, sessionRegistry, bookingDelegate, authService,
                requireAuthForBooking, DEFAULT_TEST_MAX_CONNECTIONS, DEFAULT_READ_TIMEOUT_MS);
    }

    public SocketServer(String host,
                        int port,
                        TicketManager ticketManager,
                        ClientSessionRegistry sessionRegistry,
                        ClientHandler.BookingCommandDelegate bookingDelegate,
                        AuthService authService,
                        boolean requireAuthForBooking,
                        int maxConnections,
                        int clientReadTimeoutMillis) {
        this.host = host;
        this.port = port;
        this.ticketManager = ticketManager;
        this.sessionRegistry = sessionRegistry;
        this.bookingDelegate = bookingDelegate;
        this.authService = authService;
        this.requireAuthForBooking = requireAuthForBooking;
        this.maxConnections = Math.max(1, maxConnections);
        this.clientReadTimeoutMillis = Math.max(0, clientReadTimeoutMillis);
        this.connectionPermits = new Semaphore(this.maxConnections);

        AtomicInteger threadCounter = new AtomicInteger(1);
        this.clientExecutor = Executors.newFixedThreadPool(this.maxConnections, runnable -> {
            Thread t = new Thread(runnable, "client-handler-" + threadCounter.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Mở ServerSocket đồng bộ và khởi chạy luồng accept() ở nền.
     * Sau khi hàm này trả về, getActualPort() luôn sẵn sàng nhận kết nối.
     */
    public synchronized void start() throws IOException {
        if (running) {
            return;
        }
        InetAddress bindAddress = InetAddress.getByName(host);
        this.serverSocket = new ServerSocket(port, 200, bindAddress);
        this.running = true;

        this.acceptThread = new Thread(this::acceptLoop, "cinema-socket-acceptor");
        this.acceptThread.start();
        log.info("Đang lắng nghe TCP tại {}:{} (maxConnections={}, readTimeout={}ms)",
                host, getActualPort(), maxConnections, clientReadTimeoutMillis);
    }

    private void acceptLoop() {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket clientSocket = serverSocket.accept();
                if (!connectionPermits.tryAcquire()) {
                    rejectOverloadedConnection(clientSocket);
                    continue;
                }
                clientSocket.setTcpNoDelay(true);
                if (clientReadTimeoutMillis > 0) {
                    clientSocket.setSoTimeout(clientReadTimeoutMillis);
                }

                ClientHandler handler = new ClientHandler(
                        clientSocket, ticketManager, sessionRegistry, bookingDelegate, authService, requireAuthForBooking);
                clientExecutor.submit(() -> {
                    try {
                        handler.run();
                    } finally {
                        connectionPermits.release();
                    }
                });
            } catch (SocketException e) {
                if (running) {
                    log.error("SocketException trong acceptLoop: {}", e.getMessage());
                }
                break;
            } catch (IOException e) {
                if (running) {
                    log.error("Lỗi accept kết nối mới: {}", e.getMessage());
                }
            }
        }
    }

    private void rejectOverloadedConnection(Socket clientSocket) {
        log.warn("Từ chối kết nối do đạt giới hạn tối đa {} Client.", maxConnections);
        try (Socket socket = clientSocket;
             ObjectOutputStream oos = new ObjectOutputStream(socket.getOutputStream())) {
            oos.flush();
            oos.writeObject(Message.error(null, MessageType.WELCOME, ErrorCode.SERVER_ERROR,
                    "Máy chủ đang quá tải kết nối, vui lòng thử lại sau"));
            oos.flush();
        } catch (IOException ignored) {
        }
    }

    public int getActualPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : port;
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public synchronized void close() {
        running = false;
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        clientExecutor.shutdownNow();
        if (acceptThread != null) {
            acceptThread.interrupt();
        }
    }
}
