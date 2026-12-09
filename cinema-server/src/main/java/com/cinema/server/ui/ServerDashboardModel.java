package com.cinema.server.ui;

import com.cinema.server.network.ClientSessionRegistry;
import com.cinema.server.repository.SeatRepository;
import com.cinema.shared.model.Seat;
import com.cinema.shared.protocol.dto.ServerStatsSnapshot;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Mô hình dữ liệu và các hàm xử lý/định dạng thuần cho Cinema Server Dashboard,
 * tách biệt khỏi Swing component để dễ kiểm thử đơn vị.
 */
public final class ServerDashboardModel {

    public static final int MAX_LOG_LINES = 500;
    private static final NumberFormat VND_FORMAT = NumberFormat.getNumberInstance(Locale.of("vi", "VN"));
    private static final DateTimeFormatter LOG_TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    public enum LogLevel {
        INFO("INFO"),
        SUCCESS("OK"),
        WARN("WARN"),
        ERROR("ERROR");

        private final String tag;

        LogLevel(String tag) {
            this.tag = tag;
        }

        public String tag() {
            return tag;
        }
    }

    public record LogEntry(Instant timestamp, LogLevel level, String message) {
        public String formatLine() {
            String time = LOG_TIME_FMT.format(timestamp != null ? timestamp : Instant.now());
            String tag = level != null ? level.tag() : LogLevel.INFO.tag();
            String msg = message != null ? message : "";
            return String.format("[%s] [%-5s] %s", time, tag, msg);
        }
    }

    public record DashboardSnapshot(
            ServerStatsSnapshot stats,
            int onlineClients,
            int detachedClients,
            int totalHoldingSeats,
            boolean dbHealthy,
            List<ClientSessionRegistry.ClientSessionInfo> sessions,
            List<SeatRepository.ShowtimeSeatStats> showtimes,
            Instant capturedAt
    ) {
    }

    private final Deque<LogEntry> logBuffer = new ArrayDeque<>(MAX_LOG_LINES);

    public synchronized void addLogEntry(LogEntry entry) {
        if (entry == null) {
            return;
        }
        while (logBuffer.size() >= MAX_LOG_LINES) {
            logBuffer.removeFirst();
        }
        logBuffer.addLast(entry);
    }

    public synchronized List<LogEntry> getLogEntries() {
        return List.copyOf(new ArrayList<>(logBuffer));
    }

    public synchronized int getLogCount() {
        return logBuffer.size();
    }

    public synchronized void clearLogs() {
        logBuffer.clear();
    }

    public static String formatCurrencyVnd(BigDecimal amount) {
        BigDecimal safe = amount != null ? amount : BigDecimal.ZERO;
        synchronized (VND_FORMAT) {
            return VND_FORMAT.format(safe) + " VND";
        }
    }

    public static String formatOccupancyText(SeatRepository.ShowtimeSeatStats stats) {
        if (stats == null) {
            return "0% (0/0)";
        }
        return String.format("%d%% (%d/%d)",
                stats.occupancyPercent(), stats.bookedCount(), stats.totalSeats());
    }

    public static String formatSeatBroadcastSummary(String showtimeId, List<Seat> updatedSeats) {
        if (updatedSeats == null || updatedSeats.isEmpty()) {
            return String.format("Broadcast suất %s (0 ghế)", showtimeId);
        }
        String seatList = updatedSeats.stream()
                .limit(6)
                .map(s -> s.getSeatId() + ":" + s.getStatus())
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
        if (updatedSeats.size() > 6) {
            seatList += String.format(" (+%d)", updatedSeats.size() - 6);
        }
        return String.format("Broadcast %d ghế suất %s [%s]", updatedSeats.size(), showtimeId, seatList);
    }
}
