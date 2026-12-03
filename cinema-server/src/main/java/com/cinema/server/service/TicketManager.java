package com.cinema.server.service;

import com.cinema.server.network.ClientSessionRegistry;
import com.cinema.server.repository.MovieRepository;
import com.cinema.server.repository.SeatRepository;
import com.cinema.server.repository.ShowtimeRepository;
import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.exception.InvalidBookingException;
import com.cinema.shared.model.Movie;
import com.cinema.shared.model.Seat;
import com.cinema.shared.model.Showtime;
import com.cinema.shared.protocol.dto.HoldSeatResponse;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bộ quản lý vé trung tâm — xử lý đồng bộ hóa (Synchronization) theo từng suất chiếu
 * để ngăn chặn Race Condition khi nhiều Client cùng đặt một ghế tại cùng thời điểm.
 */
public class TicketManager {

    public interface SeatLifecycleListener {
        void onSeatsReleased(String showtimeId, List<Seat> releasedSeats, boolean expired);
    }

    private final MovieRepository movieRepository;
    private final ShowtimeRepository showtimeRepository;
    private final SeatRepository seatRepository;
    private final ClientSessionRegistry sessionRegistry;
    private final int holdDurationSeconds;
    private volatile SeatLifecycleListener lifecycleListener;

    /**
     * Khóa riêng cho từng showtimeId giúp suất chiếu khác nhau không bị chặn lẫn nhau.
     */
    private final ConcurrentHashMap<String, Object> showtimeLocks = new ConcurrentHashMap<>();

    /**
     * Theo dõi các suất chiếu mà mỗi Client từng giữ ghế để dọn sạch nhanh khi mất kết nối.
     */
    private final ConcurrentHashMap<String, Set<String>> clientHeldShowtimes = new ConcurrentHashMap<>();

    public TicketManager(MovieRepository movieRepository,
                         ShowtimeRepository showtimeRepository,
                         SeatRepository seatRepository,
                         ClientSessionRegistry sessionRegistry,
                         int holdDurationSeconds) {
        this.movieRepository = movieRepository;
        this.showtimeRepository = showtimeRepository;
        this.seatRepository = seatRepository;
        this.sessionRegistry = sessionRegistry;
        this.holdDurationSeconds = Math.max(1, holdDurationSeconds);
    }

    public int getHoldDurationSeconds() {
        return holdDurationSeconds;
    }

    public void setLifecycleListener(SeatLifecycleListener lifecycleListener) {
        this.lifecycleListener = lifecycleListener;
    }

    public Object getShowtimeLock(String showtimeId) {
        return showtimeLocks.computeIfAbsent(showtimeId, k -> new Object());
    }

    public List<Movie> getMovies() throws CinemaException {
        try {
            return movieRepository.findAll();
        } catch (SQLException e) {
            throw new CinemaException(ErrorCode.SERVER_ERROR, "Không thể tải danh sách phim", e);
        }
    }

    public List<Showtime> getShowtimes(String movieId) throws CinemaException {
        if (movieId == null || movieId.isBlank()) {
            throw new InvalidBookingException("Mã phim không được để trống");
        }
        try {
            return showtimeRepository.findByMovieId(movieId);
        } catch (SQLException e) {
            throw new CinemaException(ErrorCode.SERVER_ERROR, "Không thể tải danh sách suất chiếu", e);
        }
    }

    public List<Seat> getSeats(String showtimeId) throws CinemaException {
        if (showtimeId == null || showtimeId.isBlank()) {
            throw new InvalidBookingException("Mã suất chiếu không được để trống");
        }
        try {
            synchronized (getShowtimeLock(showtimeId)) {
                return seatRepository.findByShowtimeId(showtimeId).stream()
                        .map(Seat::new)
                        .toList();
            }
        } catch (SQLException e) {
            throw new CinemaException(ErrorCode.SERVER_ERROR, "Không thể tải sơ đồ ghế", e);
        }
    }

    /**
     * Giữ ghế đồng bộ tuyệt đối (All-or-Nothing) theo khóa của từng suất chiếu.
     */
    public HoldSeatResponse holdSeats(String showtimeId, List<String> seatIds, String clientId)
            throws CinemaException {
        validateSeatRequest(showtimeId, seatIds, clientId);

        Instant expiresAt = Instant.now().plusSeconds(holdDurationSeconds);
        List<Seat> heldSeats;

        synchronized (getShowtimeLock(showtimeId)) {
            try {
                heldSeats = seatRepository.holdSeatsAtomically(showtimeId, seatIds, clientId, expiresAt);
            } catch (SQLException e) {
                throw new CinemaException(ErrorCode.SERVER_ERROR, "Lỗi CSDL khi giữ ghế", e);
            }
        }

        clientHeldShowtimes
                .computeIfAbsent(clientId, k -> ConcurrentHashMap.newKeySet())
                .add(showtimeId);

        // Broadcast bên ngoài khối synchronized để tránh giữ lock khi gửi qua mạng
        sessionRegistry.broadcastSeatUpdate(showtimeId, heldSeats);

        BigDecimal totalAmount = heldSeats.stream()
                .map(Seat::getPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Seat> seatCopies = heldSeats.stream().map(Seat::new).toList();
        return new HoldSeatResponse(showtimeId, seatCopies, expiresAt, totalAmount);
    }

    /**
     * Nhả một hoặc nhiều ghế do chính clientId đang giữ.
     */
    public boolean releaseSeats(String showtimeId, List<String> seatIds, String clientId)
            throws CinemaException {
        validateSeatRequest(showtimeId, seatIds, clientId);

        List<Seat> releasedSeats;
        synchronized (getShowtimeLock(showtimeId)) {
            try {
                releasedSeats = seatRepository.releaseSeats(showtimeId, seatIds, clientId);
            } catch (SQLException e) {
                throw new CinemaException(ErrorCode.SERVER_ERROR, "Lỗi CSDL khi nhả ghế", e);
            }
        }

        if (!releasedSeats.isEmpty()) {
            sessionRegistry.broadcastSeatUpdate(showtimeId, releasedSeats);
            return true;
        }
        return false;
    }

    /**
     * Giải phóng toàn bộ ghế đang giữ của một Client khi ngắt kết nối đột ngột.
     */
    public void releaseAllSeatsForClient(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        Set<String> touchedShowtimes = clientHeldShowtimes.remove(clientId);
        try {
            Map<String, List<Seat>> releasedByShowtime;
            if (touchedShowtimes != null && !touchedShowtimes.isEmpty()) {
                List<String> sortedShowtimes = new ArrayList<>(touchedShowtimes);
                sortedShowtimes.sort(String::compareTo);
                releasedByShowtime = releaseForClientWithLocks(clientId, sortedShowtimes, 0);
            } else {
                releasedByShowtime = seatRepository.releaseSeatsHeldByClient(clientId);
            }

            releasedByShowtime.forEach((showtimeId, seats) -> {
                sessionRegistry.broadcastSeatUpdate(showtimeId, seats);
                if (lifecycleListener != null) {
                    lifecycleListener.onSeatsReleased(showtimeId, seats, false);
                }
            });
        } catch (SQLException e) {
            System.err.println("[TicketManager] Lỗi giải phóng ghế khi client " + clientId + " ngắt kết nối: " + e.getMessage());
        }
    }

    private Map<String, List<Seat>> releaseForClientWithLocks(String clientId,
                                                              List<String> sortedShowtimes,
                                                              int index) throws SQLException {
        if (index >= sortedShowtimes.size()) {
            return seatRepository.releaseSeatsHeldByClient(clientId);
        }
        synchronized (getShowtimeLock(sortedShowtimes.get(index))) {
            return releaseForClientWithLocks(clientId, sortedShowtimes, index + 1);
        }
    }

    /**
     * Quét và trả lại các ghế giữ quá hạn TTL về trạng thái AVAILABLE.
     */
    public int releaseExpiredHolds() {
        try {
            Map<String, List<Seat>> releasedByShowtime = releaseExpiredWithLocks();
            int totalReleased = 0;
            for (Map.Entry<String, List<Seat>> entry : releasedByShowtime.entrySet()) {
                List<Seat> seats = entry.getValue();
                totalReleased += seats.size();
                sessionRegistry.broadcastSeatUpdate(entry.getKey(), seats);
                if (lifecycleListener != null) {
                    lifecycleListener.onSeatsReleased(entry.getKey(), seats, true);
                }
            }
            return totalReleased;
        } catch (SQLException e) {
            System.err.println("[TicketManager] Lỗi quét ghế hết hạn: " + e.getMessage());
            return 0;
        }
    }

    private Map<String, List<Seat>> releaseExpiredWithLocks() throws SQLException {
        List<String> knownShowtimes = new ArrayList<>(showtimeLocks.keySet());
        knownShowtimes.sort(String::compareTo);
        return releaseExpiredRecursive(knownShowtimes, 0, Instant.now());
    }

    private Map<String, List<Seat>> releaseExpiredRecursive(List<String> sortedShowtimes,
                                                            int index,
                                                            Instant now) throws SQLException {
        if (index >= sortedShowtimes.size()) {
            return seatRepository.releaseExpiredHolds(now);
        }
        synchronized (getShowtimeLock(sortedShowtimes.get(index))) {
            return releaseExpiredRecursive(sortedShowtimes, index + 1, now);
        }
    }

    private void validateSeatRequest(String showtimeId, List<String> seatIds, String clientId)
            throws InvalidBookingException {
        if (showtimeId == null || showtimeId.isBlank()) {
            throw new InvalidBookingException("Mã suất chiếu không hợp lệ");
        }
        if (seatIds == null || seatIds.isEmpty()) {
            throw new InvalidBookingException("Danh sách ghế chọn không được rỗng");
        }
        if (clientId == null || clientId.isBlank()) {
            throw new InvalidBookingException("Thiếu định danh phiên kết nối Client");
        }
    }
}
