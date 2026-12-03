package com.cinema.server.network;

import com.cinema.server.service.AuthService;
import com.cinema.server.service.TicketManager;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Máy chủ TCP Socket đa luồng tiếp nhận kết nối từ các Client đặt vé.
 */
public class SocketServer implements AutoCloseable {

    private final String host;
    private final int port;
    private final TicketManager ticketManager;
    private final ClientSessionRegistry sessionRegistry;
    private final ClientHandler.BookingCommandDelegate bookingDelegate;
    private final AuthService authService;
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
        this.host = host;
        this.port = port;
        this.ticketManager = ticketManager;
        this.sessionRegistry = sessionRegistry;
        this.bookingDelegate = bookingDelegate;
        this.authService = authService;

        AtomicInteger threadCounter = new AtomicInteger(1);
        this.clientExecutor = Executors.newCachedThreadPool(runnable -> {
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
        System.out.println("[SocketServer] Đang lắng nghe TCP tại " + host + ":" + getActualPort());
    }

    private void acceptLoop() {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket clientSocket = serverSocket.accept();
                clientSocket.setTcpNoDelay(true);
                ClientHandler handler = new ClientHandler(
                        clientSocket, ticketManager, sessionRegistry, bookingDelegate, authService);
                clientExecutor.submit(handler);
            } catch (SocketException e) {
                if (running) {
                    System.err.println("[SocketServer] SocketException trong acceptLoop: " + e.getMessage());
                }
                break;
            } catch (IOException e) {
                if (running) {
                    System.err.println("[SocketServer] Lỗi accept kết nối mới: " + e.getMessage());
                }
            }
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
