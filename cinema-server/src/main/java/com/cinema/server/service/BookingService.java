package com.cinema.server.service;

import com.cinema.server.integration.payment.PaymentGateway;
import com.cinema.server.network.ClientHandler;
import com.cinema.server.network.ClientSessionRegistry;
import com.cinema.server.repository.BookingRepository;
import com.cinema.shared.enums.BookingStatus;
import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.enums.MessageType;
import com.cinema.shared.enums.PaymentMethod;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.exception.InvalidBookingException;
import com.cinema.shared.exception.SeatHoldExpiredException;
import com.cinema.shared.model.Seat;
import com.cinema.shared.model.User;
import com.cinema.shared.protocol.Message;
import com.cinema.shared.protocol.dto.BookingResultResponse;
import com.cinema.shared.protocol.dto.ConfirmBookingRequest;
import com.cinema.shared.protocol.dto.PaymentInitResponse;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Điều phối nghiệp vụ đặt vé:
 * khởi tạo cổng thanh toán, chốt vé BOOKED dưới khóa đồng bộ showtimeLock,
 * phát sóng cập nhật và kích hoạt gửi Email QR / SMS bất đồng bộ.
 */
public class BookingService implements ClientHandler.BookingCommandDelegate, TicketManager.SeatLifecycleListener {

    private record PendingBookingContext(
            String bookingId,
            String showtimeId,
            List<String> seatIds,
            String clientId,
            User customer,
            PaymentMethod paymentMethod,
            BigDecimal totalAmount,
            Instant holdExpiresAt
    ) {
    }

    private final BookingRepository bookingRepository;
    private final TicketManager ticketManager;
    private final ClientSessionRegistry sessionRegistry;
    private final Map<PaymentMethod, PaymentGateway> paymentGateways;
    private final NotificationDispatcher notificationDispatcher;

    private final ConcurrentHashMap<String, PendingBookingContext> pendingBookings = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, BookingResultResponse> completedBookings = new ConcurrentHashMap<>();

    public BookingService(BookingRepository bookingRepository,
                          TicketManager ticketManager,
                          ClientSessionRegistry sessionRegistry) {
        this(bookingRepository, ticketManager, sessionRegistry, Map.of(), null);
    }

    public BookingService(BookingRepository bookingRepository,
                          TicketManager ticketManager,
                          ClientSessionRegistry sessionRegistry,
                          Map<PaymentMethod, PaymentGateway> paymentGateways,
                          NotificationDispatcher notificationDispatcher) {
        this.bookingRepository = bookingRepository;
        this.ticketManager = ticketManager;
        this.sessionRegistry = sessionRegistry;
        this.paymentGateways = paymentGateways != null ? paymentGateways : Map.of();
        this.notificationDispatcher = notificationDispatcher;
    }

    @Override
    public PaymentInitResponse initPayment(ConfirmBookingRequest request, String clientId) throws CinemaException {
        validateConfirmRequest(request);

        String showtimeId = request.getShowtimeId();
        List<String> seatIds = request.getSeatIds().stream().distinct().sorted().toList();
        PaymentMethod method = request.getPaymentMethod() != null ? request.getPaymentMethod() : PaymentMethod.MOCK;

        BookingRepository.PendingBookingRecord pendingRecord;
        synchronized (ticketManager.getShowtimeLock(showtimeId)) {
            try {
                pendingRecord = bookingRepository.createPendingBooking(
                        showtimeId,
                        seatIds,
                        clientId,
                        request.getCustomer(),
                        method,
                        Instant.now()
                );
            } catch (SQLException e) {
                throw new CinemaException(ErrorCode.SERVER_ERROR, "Lỗi CSDL khi khởi tạo đơn đặt vé", e);
            }
        }

        String paymentUrl = null;
        String qrData = "PAY|" + method.name() + "|" + pendingRecord.bookingId() + "|" + pendingRecord.totalAmount();

        PaymentGateway gateway = paymentGateways.get(method);
        if (gateway != null) {
            try {
                PaymentGateway.PaymentCreationResult created = gateway.createPayment(
                        pendingRecord.bookingId(),
                        pendingRecord.totalAmount(),
                        "Thanh toan ve xem phim " + pendingRecord.bookingId(),
                        "127.0.0.1"
                );
                paymentUrl = created.paymentUrl();
                qrData = created.qrData();
            } catch (CinemaException ex) {
                markBookingStatusQuietly(pendingRecord.bookingId(), BookingStatus.FAILED, ex.getMessage());
                throw ex;
            }
        }

        PendingBookingContext context = new PendingBookingContext(
                pendingRecord.bookingId(),
                showtimeId,
                seatIds,
                clientId,
                request.getCustomer(),
                method,
                pendingRecord.totalAmount(),
                pendingRecord.holdExpiresAt()
        );
        pendingBookings.put(pendingRecord.bookingId(), context);

        return new PaymentInitResponse(
                pendingRecord.bookingId(),
                method,
                paymentUrl,
                qrData,
                pendingRecord.totalAmount(),
                pendingRecord.holdExpiresAt()
        );
    }

    @Override
    public BookingResultResponse confirmPayment(String bookingId, String clientId) throws CinemaException {
        if (bookingId == null || bookingId.isBlank()) {
            throw new InvalidBookingException("Mã đơn đặt vé không được để trống");
        }
        BookingResultResponse alreadyCompleted = completedBookings.get(bookingId);
        if (alreadyCompleted != null) {
            return alreadyCompleted;
        }

        PendingBookingContext context = pendingBookings.get(bookingId);
        if (context == null) {
            throw new InvalidBookingException(ErrorCode.BOOKING_INVALID_STATE,
                    "Không tìm thấy đơn chờ thanh toán '" + bookingId + "' hoặc đơn đã hết hạn");
        }
        if (!context.clientId().equals(clientId)) {
            throw new InvalidBookingException(ErrorCode.UNAUTHORIZED,
                    "Bạn không có quyền xác nhận đơn đặt vé của phiên khác");
        }
        if (context.paymentMethod() != PaymentMethod.MOCK) {
            throw new InvalidBookingException(ErrorCode.PAYMENT_FAILED,
                    "Đơn thanh toán qua " + context.paymentMethod() + " phải được xác nhận qua cổng thanh toán");
        }

        return completeBookingInternal(bookingId, "MOCK-" + bookingId, "CONFIRMED_MOCK");
    }

    /**
     * Xử lý callback / IPN từ PaymentCallbackServer (VNPay, MoMo, hoặc Mock URL).
     */
    public void handlePaymentCallback(PaymentMethod method,
                                      PaymentGateway.PaymentCallbackResult callbackResult,
                                      String rawPayload) throws CinemaException {
        String bookingId = callbackResult.bookingId();
        if (bookingId == null || bookingId.isBlank()) {
            throw new InvalidBookingException("Thiếu mã đơn đặt vé từ callback thanh toán");
        }

        PendingBookingContext context = pendingBookings.get(bookingId);
        if (!callbackResult.validSignature() || !callbackResult.success()) {
            if (context != null && pendingBookings.remove(bookingId, context)) {
                markBookingStatusQuietly(bookingId, BookingStatus.FAILED, callbackResult.message());
                ticketManager.releaseSeats(context.showtimeId(), context.seatIds(), context.clientId());
            }
            throw new CinemaException(ErrorCode.PAYMENT_FAILED, callbackResult.message());
        }

        BookingResultResponse result = completeBookingInternal(
                bookingId,
                callbackResult.transactionCode(),
                rawPayload
        );
        if (context != null) {
            pushBookingCompletedToClient(context.clientId(), result);
        }
    }

    /**
     * Hàm chốt vé dùng chung cho cả thanh toán giả lập (MOCK) và webhook cổng thanh toán ngoài (VNPay/MoMo).
     */
    public BookingResultResponse completeBookingInternal(String bookingId,
                                                         String transactionCode,
                                                         String rawResponse) throws CinemaException {
        PendingBookingContext context = pendingBookings.get(bookingId);
        if (context == null) {
            BookingResultResponse completed = completedBookings.get(bookingId);
            if (completed != null) {
                return completed;
            }
            throw new SeatHoldExpiredException("Đơn đặt vé đã hết hạn giữ ghế hoặc đã bị hủy: " + bookingId);
        }

        BookingRepository.BookingConfirmationResult result;
        synchronized (ticketManager.getShowtimeLock(context.showtimeId())) {
            try {
                result = bookingRepository.confirmBookingPaid(
                        bookingId,
                        context.showtimeId(),
                        context.seatIds(),
                        context.clientId(),
                        transactionCode,
                        rawResponse,
                        Instant.now()
                );
            } catch (SeatHoldExpiredException ex) {
                pendingBookings.remove(bookingId);
                markBookingStatusQuietly(bookingId, BookingStatus.EXPIRED, ex.getMessage());
                throw ex;
            } catch (SQLException e) {
                throw new CinemaException(ErrorCode.SERVER_ERROR, "Lỗi CSDL khi chốt vé", e);
            }
        }

        pendingBookings.remove(bookingId);
        BookingResultResponse response = new BookingResultResponse(
                bookingId,
                BookingStatus.PAID,
                result.tickets(),
                result.totalAmount(),
                "Đặt vé và xuất mã QR thành công!"
        );
        completedBookings.put(bookingId, response);

        // Broadcast và gửi Email/SMS ngoài khối synchronized
        sessionRegistry.broadcastSeatUpdate(context.showtimeId(), result.bookedSeats());
        if (notificationDispatcher != null) {
            notificationDispatcher.dispatchBookingConfirmation(context.customer(), response);
        }
        return response;
    }

    @Override
    public BookingResultResponse checkPaymentStatus(String bookingId, String clientId) throws CinemaException {
        if (bookingId == null || bookingId.isBlank()) {
            throw new InvalidBookingException("Mã đơn đặt vé không được để trống");
        }
        BookingResultResponse completed = completedBookings.get(bookingId);
        if (completed != null) {
            return completed;
        }
        PendingBookingContext pending = pendingBookings.get(bookingId);
        if (pending != null) {
            if (!pending.clientId().equals(clientId)) {
                throw new InvalidBookingException(ErrorCode.UNAUTHORIZED, "Không có quyền xem đơn đặt vé này");
            }
            return new BookingResultResponse(
                    bookingId,
                    BookingStatus.PENDING_PAYMENT,
                    List.of(),
                    pending.totalAmount(),
                    "Đơn đang chờ thanh toán"
            );
        }

        try {
            var tickets = bookingRepository.findTicketsByBookingId(bookingId);
            if (!tickets.isEmpty()) {
                BigDecimal total = tickets.stream()
                        .map(t -> t.getFinalPrice() != null ? t.getFinalPrice() : BigDecimal.ZERO)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                return new BookingResultResponse(bookingId, BookingStatus.PAID, tickets, total, "Đã thanh toán");
            }
        } catch (SQLException e) {
            throw new CinemaException(ErrorCode.SERVER_ERROR, "Lỗi CSDL khi kiểm tra trạng thái đơn", e);
        }

        throw new InvalidBookingException(ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy đơn đặt vé: " + bookingId);
    }

    @Override
    public boolean cancelBooking(String bookingId, String clientId) throws CinemaException {
        if (bookingId == null || bookingId.isBlank()) {
            throw new InvalidBookingException("Mã đơn đặt vé không được để trống");
        }
        PendingBookingContext pending = pendingBookings.get(bookingId);
        if (pending == null) {
            return false;
        }
        if (!pending.clientId().equals(clientId)) {
            throw new InvalidBookingException(ErrorCode.UNAUTHORIZED, "Không có quyền hủy đơn đặt vé của phiên khác");
        }

        pendingBookings.remove(bookingId);
        markBookingStatusQuietly(bookingId, BookingStatus.CANCELLED, "CLIENT_CANCELLED");
        ticketManager.releaseSeats(pending.showtimeId(), pending.seatIds(), clientId);
        return true;
    }

    @Override
    public void onSeatsReleased(String showtimeId, List<Seat> releasedSeats, boolean expired) {
        if (releasedSeats == null || releasedSeats.isEmpty()) {
            return;
        }
        Set<String> releasedSeatIds = releasedSeats.stream()
                .map(Seat::getSeatId)
                .collect(java.util.stream.Collectors.toSet());

        BookingStatus targetStatus = expired ? BookingStatus.EXPIRED : BookingStatus.CANCELLED;
        String reason = expired ? "HOLD_EXPIRED" : "CLIENT_DISCONNECTED";

        for (PendingBookingContext context : pendingBookings.values()) {
            if (!context.showtimeId().equals(showtimeId)) {
                continue;
            }
            boolean overlaps = context.seatIds().stream().anyMatch(releasedSeatIds::contains);
            if (overlaps && pendingBookings.remove(context.bookingId(), context)) {
                markBookingStatusQuietly(context.bookingId(), targetStatus, reason);
            }
        }
    }

    public void pushBookingCompletedToClient(String clientId, BookingResultResponse result) {
        sessionRegistry.sendToClient(clientId, Message.push(MessageType.BOOKING_COMPLETED, result));
    }

    private void markBookingStatusQuietly(String bookingId, BookingStatus status, String reason) {
        try {
            bookingRepository.updateBookingFailedOrCancelled(bookingId, status, reason);
        } catch (SQLException e) {
            System.err.println("[BookingService] Lỗi cập nhật trạng thái đơn " + bookingId + ": " + e.getMessage());
        }
    }

    private void validateConfirmRequest(ConfirmBookingRequest request) throws InvalidBookingException {
        if (request == null) {
            throw new InvalidBookingException("Thiếu thông tin xác nhận đặt vé");
        }
        if (request.getShowtimeId() == null || request.getShowtimeId().isBlank()) {
            throw new InvalidBookingException("Mã suất chiếu không hợp lệ");
        }
        if (request.getSeatIds() == null || request.getSeatIds().isEmpty()) {
            throw new InvalidBookingException("Danh sách ghế không được rỗng");
        }
        User customer = request.getCustomer();
        if (customer == null
                || isBlank(customer.getFullName())
                || isBlank(customer.getEmail())
                || isBlank(customer.getPhone())) {
            throw new InvalidBookingException("Vui lòng đăng nhập hoặc nhập đủ họ tên, email, số điện thoại");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
