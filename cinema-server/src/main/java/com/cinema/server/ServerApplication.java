package com.cinema.server;

import com.cinema.server.config.AppConfig;
import com.cinema.server.config.DatabaseManager;
import com.cinema.server.network.ClientSessionRegistry;
import com.cinema.server.network.SocketServer;
import com.cinema.server.repository.BookingRepository;
import com.cinema.server.repository.MovieRepository;
import com.cinema.server.repository.SeatRepository;
import com.cinema.server.repository.ShowtimeRepository;
import com.cinema.server.repository.UserRepository;
import com.cinema.server.service.AuthService;
import com.cinema.server.service.BookingService;
import com.cinema.server.service.PasswordHasher;
import com.cinema.server.service.SeatHoldExpirationTask;
import com.cinema.server.service.TicketManager;

import java.io.IOException;

/**
 * Điểm khởi chạy chính (Entry Point) của ứng dụng Cinema Server.
 * Lắp ráp cấu hình, SQL Server pool, dịch vụ xác thực/đặt vé và TCP Socket Server.
 */
public class ServerApplication {

    public static void main(String[] args) {
        System.out.println("====================================================");
        System.out.println("  CINEMA TICKET BOOKING SERVER - STARTING UP...     ");
        System.out.println("====================================================");

        AppConfig config = new AppConfig();
        DatabaseManager databaseManager;
        try {
            databaseManager = new DatabaseManager(config);
        } catch (Exception e) {
            System.err.println("[ServerApplication] Không thể khởi tạo kết nối SQL Server (" + config.getDbJdbcUrl() + ").");
            System.err.println("[ServerApplication] Chi tiết lỗi: " + e.getMessage());
            System.exit(1);
            return;
        }

        if (!databaseManager.isHealthy()) {
            System.err.println("[ServerApplication] Không thể kết nối tới SQL Server (" + config.getDbJdbcUrl() + ").");
            databaseManager.close();
            System.exit(1);
            return;
        }
        System.out.println("[ServerApplication] Kết nối SQL Server thành công: " + config.getDbName());

        // Khởi tạo tầng Repository
        MovieRepository movieRepository = new MovieRepository(databaseManager);
        ShowtimeRepository showtimeRepository = new ShowtimeRepository(databaseManager);
        SeatRepository seatRepository = new SeatRepository(databaseManager);
        UserRepository userRepository = new UserRepository(databaseManager);
        BookingRepository bookingRepository = new BookingRepository(databaseManager, seatRepository);

        // Khởi tạo tầng Network & Service lõi
        ClientSessionRegistry sessionRegistry = new ClientSessionRegistry();
        AuthService authService = new AuthService(userRepository, new PasswordHasher());
        TicketManager ticketManager = new TicketManager(
                movieRepository,
                showtimeRepository,
                seatRepository,
                sessionRegistry,
                config.getSeatHoldDurationSeconds()
        );
        BookingService bookingService = new BookingService(bookingRepository, ticketManager, sessionRegistry);
        ticketManager.setLifecycleListener(bookingService);

        SeatHoldExpirationTask expirationTask = new SeatHoldExpirationTask(
                ticketManager,
                config.getSeatCleanupIntervalSeconds()
        );
        SocketServer socketServer = new SocketServer(
                config.getServerHost(),
                config.getServerPort(),
                ticketManager,
                sessionRegistry,
                bookingService,
                authService
        );

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("[ServerApplication] Đang dừng Cinema Server...");
            socketServer.close();
            expirationTask.close();
            databaseManager.close();
            System.out.println("[ServerApplication] Đã giải phóng toàn bộ tài nguyên.");
        }, "server-shutdown-hook"));

        try {
            expirationTask.start();
            socketServer.start();
            System.out.println("[ServerApplication] Hệ thống sẵn sàng phục vụ (Hold TTL = "
                    + config.getSeatHoldDurationSeconds() + "s).");
        } catch (IOException e) {
            System.err.println("[ServerApplication] Không thể mở cổng TCP " + config.getServerPort() + ": " + e.getMessage());
            socketServer.close();
            expirationTask.close();
            databaseManager.close();
            System.exit(1);
        }
    }
}
