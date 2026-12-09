package com.cinema.server;

import com.cinema.server.network.ClientSessionRegistry;
import com.cinema.server.repository.SeatRepository;
import com.cinema.server.ui.ServerDashboardModel;
import com.cinema.server.ui.ServerDashboardModel.LogEntry;
import com.cinema.server.ui.ServerDashboardModel.LogLevel;
import com.cinema.server.ui.theme.ServerTheme;
import com.cinema.shared.enums.SeatStatus;
import com.cinema.shared.enums.SeatType;
import com.cinema.shared.model.Seat;
import org.junit.jupiter.api.Test;

import javax.swing.JButton;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerDashboardTest {

    @Test
    void shouldCapLogBufferAt500EntriesAndFormatLines() {
        ServerDashboardModel model = new ServerDashboardModel();
        for (int i = 1; i <= 550; i++) {
            model.addLogEntry(new LogEntry(Instant.now(), LogLevel.INFO, "Event #" + i));
        }

        assertEquals(ServerDashboardModel.MAX_LOG_LINES, model.getLogCount());
        List<LogEntry> entries = model.getLogEntries();
        assertTrue(entries.get(0).formatLine().contains("Event #51"));
        assertTrue(entries.get(entries.size() - 1).formatLine().contains("Event #550"));
    }

    @Test
    void shouldFormatShowtimeOccupancyAndCurrencyAndBroadcastSummary() {
        SeatRepository.ShowtimeSeatStats stats = new SeatRepository.ShowtimeSeatStats(
                "ST-01",
                "Lật Mặt 8",
                "Phòng 1",
                LocalDateTime.of(2026, 12, 24, 19, 30),
                20,
                2,
                18
        );
        assertEquals(40, stats.totalSeats());
        assertEquals(45, stats.occupancyPercent());
        assertEquals("45% (18/40)", ServerDashboardModel.formatOccupancyText(stats));
        assertTrue(ServerDashboardModel.formatCurrencyVnd(BigDecimal.valueOf(360000)).contains("360.000"));

        List<Seat> seats = List.of(
                new Seat("A1", "ST-01", "A", 0, 0, SeatType.STANDARD,
                        BigDecimal.valueOf(90000), SeatStatus.HOLDING, "CLI-1", Instant.now().plusSeconds(300)),
                new Seat("A2", "ST-01", "A", 0, 1, SeatType.STANDARD,
                        BigDecimal.valueOf(90000), SeatStatus.HOLDING, "CLI-1", Instant.now().plusSeconds(300))
        );
        String summary = ServerDashboardModel.formatSeatBroadcastSummary("ST-01", seats);
        assertTrue(summary.contains("ST-01"));
        assertTrue(summary.contains("A1:HOLDING"));
        assertTrue(summary.contains("A2:HOLDING"));
    }

    @Test
    void shouldInstallServerThemeAndReturnEmptySnapshotSafely() {
        ServerTheme.install();
        JButton refresh = new JButton("Làm mới thống kê");
        JButton pause = new JButton("Tạm dừng Log");
        ServerTheme.styleSecondaryButton(refresh, 34);
        ServerTheme.styleWarnButton(pause, 34);

        assertEquals(34, refresh.getPreferredSize().height);
        assertEquals(34, pause.getPreferredSize().height);

        try (ClientSessionRegistry registry = new ClientSessionRegistry()) {
            assertEquals(0, registry.getActiveSessionsSnapshot().size());
        }
    }
}
