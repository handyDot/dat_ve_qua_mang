package com.cinema.server;

import com.cinema.server.config.AppConfig;
import com.cinema.server.config.DatabaseManager;
import com.cinema.server.integration.mail.EmailService;
import com.cinema.server.integration.payment.MoMoGateway;
import com.cinema.server.integration.payment.MockPaymentGateway;
import com.cinema.server.integration.payment.PaymentCallbackServer;
import com.cinema.server.integration.payment.PaymentGateway;
import com.cinema.server.integration.payment.VnPayGateway;
import com.cinema.server.integration.sms.SmsService;
import com.cinema.server.integration.sms.TwilioSmsService;
import com.cinema.server.network.ClientSessionRegistry;
import com.cinema.server.network.SocketServer;
import com.cinema.server.repository.BookingRepository;
import com.cinema.server.repository.MovieRepository;
import com.cinema.server.repository.SeatRepository;
import com.cinema.server.repository.ShowtimeRepository;
import com.cinema.server.repository.UserRepository;
import com.cinema.server.service.AuthService;
import com.cinema.server.service.BookingService;
import com.cinema.server.service.NotificationDispatcher;
import com.cinema.server.service.PasswordHasher;
import com.cinema.server.service.SeatHoldExpirationTask;
import com.cinema.server.service.TicketManager;
import com.cinema.shared.enums.PaymentMethod;

import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;

/**
 * Điểm khởi chạy chính (Entry Point) của ứng dụng Cinema Server.
 * Lắp ráp cấu hình, SQL Server pool, xác thực, đặt vé, cổng thanh toán, Email/SMS và TCP Socket Server.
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
            System.err.println("[ServerApplication] Hãy chắc chắn bạn đã chạy cinema_booking_db.sql trên đúng SQL Server instance ở "
                    + config.getDbHost() + ":" + config.getDbPort() + ".");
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

        // Tầng Repository
        MovieRepository movieRepository = new MovieRepository(databaseManager);
        ShowtimeRepository showtimeRepository = new ShowtimeRepository(databaseManager);
        SeatRepository seatRepository = new SeatRepository(databaseManager);
        UserRepository userRepository = new UserRepository(databaseManager);
        BookingRepository bookingRepository = new BookingRepository(databaseManager, seatRepository);

        // Tầng Integration (Payment, Email, SMS)
        Map<PaymentMethod, PaymentGateway> paymentGateways = new EnumMap<>(PaymentMethod.class);
        paymentGateways.put(PaymentMethod.MOCK, new MockPaymentGateway(config));
        paymentGateways.put(PaymentMethod.VNPAY, new VnPayGateway(config));
        paymentGateways.put(PaymentMethod.MOMO, new MoMoGateway(config));

        EmailService emailService = new EmailService(config);
        SmsService smsService = new TwilioSmsService(config);
        NotificationDispatcher notificationDispatcher = new NotificationDispatcher(emailService, smsService);

        // Tầng Network & Service lõi
        ClientSessionRegistry sessionRegistry = new ClientSessionRegistry();
        sessionRegistry.addListener(new ClientSessionRegistry.SessionListener() {
            @Override
            public void onClientConnected(String clientId, String remoteAddress) {
                System.out.println("[SocketServer] Client kết nối: " + clientId + " (" + remoteAddress
                        + ") | Đang online: " + sessionRegistry.getOnlineCount());
            }

            @Override
            public void onClientDisconnected(String clientId) {
                System.out.println("[SocketServer] Client ngắt kết nối: " + clientId
                        + " | Đang online: " + sessionRegistry.getOnlineCount());
            }
        });
        AuthService authService = new AuthService(userRepository, new PasswordHasher());
        TicketManager ticketManager = new TicketManager(
                movieRepository,
                showtimeRepository,
                seatRepository,
                sessionRegistry,
                config.getSeatHoldDurationSeconds()
        );
        BookingService bookingService = new BookingService(
                bookingRepository,
                ticketManager,
                sessionRegistry,
                paymentGateways,
                notificationDispatcher
        );
        ticketManager.setLifecycleListener(bookingService);

        PaymentCallbackServer callbackServer = new PaymentCallbackServer(
                config.getPaymentCallbackPort(),
                paymentGateways,
                bookingService::handlePaymentCallback
        );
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
            callbackServer.close();
            expirationTask.close();
            notificationDispatcher.close();
            databaseManager.close();
            System.out.println("[ServerApplication] Đã giải phóng toàn bộ tài nguyên.");
        }, "server-shutdown-hook"));

        try {
            expirationTask.start();
            callbackServer.start();
            socketServer.start();
            System.out.println("[ServerApplication] Hệ thống sẵn sàng phục vụ (Hold TTL = "
                    + config.getSeatHoldDurationSeconds() + "s).");
        } catch (IOException e) {
            System.err.println("[ServerApplication] Lỗi khởi động dịch vụ mạng: " + e.getMessage());
            socketServer.close();
            callbackServer.close();
            expirationTask.close();
            notificationDispatcher.close();
            databaseManager.close();
            System.exit(1);
        }
    }
}