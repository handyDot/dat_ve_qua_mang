package com.cinema.server.ui;

import com.cinema.server.config.AppConfig;
import com.cinema.server.config.DatabaseManager;
import com.cinema.server.network.ClientSessionRegistry;
import com.cinema.server.repository.BookingRepository;
import com.cinema.server.repository.SeatRepository;
import com.cinema.server.ui.ServerDashboardModel.DashboardSnapshot;
import com.cinema.server.ui.ServerDashboardModel.LogEntry;
import com.cinema.server.ui.ServerDashboardModel.LogLevel;
import com.cinema.server.ui.theme.ServerTheme;
import com.cinema.server.ui.theme.ServerThemeTokens;
import com.cinema.shared.model.Seat;
import com.cinema.shared.protocol.dto.ServerStatsSnapshot;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumnModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Giao diện quản trị Cinema Server theo thời gian thực (1200x760):
 * - Header dịch vụ (TCP/TLS, UDP Discovery, HTTP Callback, SQL Pool) & đồng hồ Server
 * - 4 thẻ KPI (Client Online, Ghế đang giữ, Vé đã phát hành, Doanh thu)
 * - 2 bảng mật độ cao (Phiên Client trực tuyến & Thống kê theo Suất chiếu)
 * - Console log sự kiện mạng thời gian thực giới hạn 500 dòng gần nhất
 */
public class ServerDashboardFrame extends JFrame {

    private static final int AUTO_REFRESH_MS = 2_000;
    private static final DateTimeFormatter CLOCK_LOCAL_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter CLOCK_UTC_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter SHOWTIME_FMT = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    private final AppConfig config;
    private final DatabaseManager databaseManager;
    private final ClientSessionRegistry sessionRegistry;
    private final SeatRepository seatRepository;
    private final BookingRepository bookingRepository;
    private final Runnable onShutdownRequested;

    private final ServerDashboardModel dashboardModel = new ServerDashboardModel();
    private final ExecutorService refreshExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "server-dashboard-refresh");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean refreshInFlight = new AtomicBoolean(false);
    private final AtomicBoolean disposed = new AtomicBoolean(false);

    // Header UI
    private final JLabel sqlPoolBadge = createServiceBadge("SQL Pool: Đang kiểm tra...",
            ServerThemeTokens.STATUS_INFO_BG, ServerThemeTokens.STATUS_INFO, ServerThemeTokens.TEXT_PRIMARY);
    private final JLabel clockLabel = new JLabel();
    private final JButton refreshStatsButton = new JButton("Làm mới thống kê");
    private final JButton toggleLogButton = new JButton("Tạm dừng Log");

    // KPI Cards
    private final JLabel kpiOnlineValue = new JLabel("0");
    private final JLabel kpiOnlineSub = new JLabel("DETACHED (Grace): 0");
    private final JLabel kpiHoldingValue = new JLabel("0");
    private final JLabel kpiHoldingSub = new JLabel("TTL giữ ghế: 300s");
    private final JLabel kpiTicketsValue = new JLabel("0");
    private final JLabel kpiTicketsSub = new JLabel("Tổng vé dbo.Tickets");
    private final JLabel kpiRevenueValue = new JLabel("0 VND");
    private final JLabel kpiRevenueSub = new JLabel("Tổng doanh thu thực tế");

    // Tables
    private final ClientSessionTableModel clientTableModel = new ClientSessionTableModel();
    private final JTable clientTable = new JTable(clientTableModel);
    private final ShowtimeStatsTableModel showtimeTableModel = new ShowtimeStatsTableModel();
    private final JTable showtimeTable = new JTable(showtimeTableModel);

    // Log Console
    private final JTextPane logTextPane = new JTextPane();
    private final JLabel logCountLabel = new JLabel("0 / " + ServerDashboardModel.MAX_LOG_LINES + " dòng");
    private final JLabel logStateLabel = new JLabel("Đang ghi trực tiếp");
    private final JButton clearLogButton = new JButton("Xóa Log");
    private final Deque<LogEntry> pausedQueue = new ArrayDeque<>(ServerDashboardModel.MAX_LOG_LINES);
    private boolean logPaused = false;

    private final Timer clockTimer;
    private final Timer refreshTimer;
    private final ClientSessionRegistry.SessionListener sessionListener;

    public ServerDashboardFrame(AppConfig config,
                                DatabaseManager databaseManager,
                                ClientSessionRegistry sessionRegistry,
                                SeatRepository seatRepository,
                                BookingRepository bookingRepository,
                                Runnable onShutdownRequested) {
        super("Cinema Server Monitor — Quản trị hệ thống thời gian thực");
        ServerTheme.install();

        this.config = config;
        this.databaseManager = databaseManager;
        this.sessionRegistry = sessionRegistry;
        this.seatRepository = seatRepository;
        this.bookingRepository = bookingRepository;
        this.onShutdownRequested = onShutdownRequested;

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setSize(1200, 760);
        setMinimumSize(new Dimension(1100, 680));
        setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(ServerThemeTokens.BG_CANVAS);
        root.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));

        JPanel northContainer = new JPanel(new BorderLayout(0, 12));
        northContainer.setOpaque(false);
        northContainer.add(buildHeaderBar(), BorderLayout.NORTH);
        northContainer.add(buildKpiRow(), BorderLayout.CENTER);

        root.add(northContainer, BorderLayout.NORTH);
        root.add(buildCenterSplitPane(), BorderLayout.CENTER);
        root.add(buildLogConsolePanel(), BorderLayout.SOUTH);
        setContentPane(root);

        wireActions();

        this.sessionListener = createSessionListener();
        if (this.sessionRegistry != null) {
            this.sessionRegistry.addListener(this.sessionListener);
        }

        this.clockTimer = new Timer(1_000, e -> updateServerClock());
        this.refreshTimer = new Timer(AUTO_REFRESH_MS, e -> triggerAsyncRefresh());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdownAndClose();
            }
        });

        updateServerClock();
        this.clockTimer.start();
        this.refreshTimer.start();
        triggerAsyncRefresh();
    }

    private JPanel buildHeaderBar() {
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setBackground(ServerThemeTokens.BG_TOPBAR);
        header.setPreferredSize(new Dimension(0, 56));
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ServerThemeTokens.BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(8, 16, 8, 16)
        ));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        left.setOpaque(false);
        JLabel title = new JLabel("Cinema Server Monitor");
        title.setFont(ServerThemeTokens.FONT_H2);
        title.setForeground(ServerThemeTokens.TEXT_PRIMARY);
        left.add(title);
        left.add(Box.createHorizontalStrut(6));

        boolean tls = config != null && config.isTlsEnabled();
        int tcpPort = config != null ? config.getServerPort() : 8888;
        left.add(createServiceBadge(
                (tls ? "TLS :" : "TCP :") + tcpPort,
                ServerThemeTokens.STATUS_ONLINE_BG,
                ServerThemeTokens.STATUS_ONLINE,
                ServerThemeTokens.STATUS_ONLINE_FG));

        boolean discovery = config != null && config.isDiscoveryEnabled();
        int udpPort = config != null ? config.getDiscoveryUdpPort() : 8889;
        left.add(createServiceBadge(
                discovery ? ("UDP :" + udpPort) : "UDP OFF",
                discovery ? ServerThemeTokens.STATUS_INFO_BG : ServerThemeTokens.BG_ELEVATED,
                discovery ? ServerThemeTokens.STATUS_INFO : ServerThemeTokens.BORDER_SUBTLE,
                ServerThemeTokens.TEXT_PRIMARY));

        int httpPort = config != null ? config.getPaymentCallbackPort() : 8080;
        left.add(createServiceBadge(
                "HTTP :" + httpPort,
                ServerThemeTokens.STATUS_INFO_BG,
                ServerThemeTokens.STATUS_INFO,
                ServerThemeTokens.TEXT_PRIMARY));

        left.add(sqlPoolBadge);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        right.setOpaque(false);
        clockLabel.setFont(ServerThemeTokens.FONT_MONO);
        clockLabel.setForeground(ServerThemeTokens.TEXT_SECONDARY);
        clockLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));

        ServerTheme.styleSecondaryButton(refreshStatsButton, 34);
        ServerTheme.styleWarnButton(toggleLogButton, 34);

        right.add(clockLabel);
        right.add(refreshStatsButton);
        right.add(toggleLogButton);

        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JPanel buildKpiRow() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 16));

        JPanel grid = new JPanel(new GridLayout(1, 4, 14, 0));
        grid.setOpaque(false);

        int ttlSeconds = config != null ? config.getSeatHoldDurationSeconds() : 300;
        kpiHoldingSub.setText("TTL giữ ghế: " + ttlSeconds + "s");

        grid.add(createKpiCard("Client Online", kpiOnlineValue, ServerThemeTokens.STATUS_ONLINE, kpiOnlineSub));
        grid.add(createKpiCard("Ghế đang giữ (HOLDING)", kpiHoldingValue, ServerThemeTokens.STATUS_WARN, kpiHoldingSub));
        grid.add(createKpiCard("Vé đã phát hành", kpiTicketsValue, ServerThemeTokens.STATUS_INFO, kpiTicketsSub));
        grid.add(createKpiCard("Doanh thu (VND)", kpiRevenueValue, ServerThemeTokens.ACCENT_GOLD_TEXT, kpiRevenueSub));

        wrapper.add(grid, BorderLayout.CENTER);
        return wrapper;
    }

    private JPanel createKpiCard(String titleText, JLabel valueLabel, Color accentColor, JLabel subLabel) {
        JPanel card = ServerTheme.createSurfaceCard(16);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

        JLabel title = new JLabel(titleText);
        title.setFont(ServerThemeTokens.FONT_CAPTION_BOLD);
        title.setForeground(ServerThemeTokens.TEXT_SECONDARY);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        valueLabel.setFont(ServerThemeTokens.FONT_KPI);
        valueLabel.setForeground(accentColor);
        valueLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        subLabel.setFont(ServerThemeTokens.FONT_CAPTION);
        subLabel.setForeground(ServerThemeTokens.TEXT_MUTED);
        subLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        card.add(title);
        card.add(Box.createVerticalStrut(6));
        card.add(valueLabel);
        card.add(Box.createVerticalStrut(4));
        card.add(subLabel);
        return card;
    }

    private JComponent buildCenterSplitPane() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 16));

        JPanel sessionsCard = buildSessionsTableCard();
        JPanel showtimesCard = buildShowtimesTableCard();

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sessionsCard, showtimesCard);
        splitPane.setResizeWeight(0.46);
        splitPane.setDividerSize(8);
        splitPane.setBorder(null);
        splitPane.setOpaque(false);

        wrapper.add(splitPane, BorderLayout.CENTER);
        return wrapper;
    }

    private JPanel buildSessionsTableCard() {
        JPanel card = ServerTheme.createSurfaceCard(12);
        card.setLayout(new BorderLayout(0, 10));

        JLabel header = new JLabel("Phiên Client trực tuyến (TCP/TLS & Grace Period)");
        header.setFont(ServerThemeTokens.FONT_H3);
        header.setForeground(ServerThemeTokens.TEXT_PRIMARY);
        card.add(header, BorderLayout.NORTH);

        ServerTheme.configureDenseTable(clientTable);
        configureClientTableColumns();

        JScrollPane scroll = new JScrollPane(clientTable);
        scroll.setBorder(BorderFactory.createLineBorder(ServerThemeTokens.BORDER_SUBTLE, 1));
        card.add(scroll, BorderLayout.CENTER);
        return card;
    }

    private void configureClientTableColumns() {
        TableColumnModel cols = clientTable.getColumnModel();
        DefaultTableCellRenderer monoLeft = createAlignedRenderer(SwingConstants.LEFT, ServerThemeTokens.FONT_MONO);
        DefaultTableCellRenderer textLeft = createAlignedRenderer(SwingConstants.LEFT, ServerThemeTokens.FONT_BODY);

        cols.getColumn(0).setPreferredWidth(105);
        cols.getColumn(0).setCellRenderer(monoLeft);

        cols.getColumn(1).setPreferredWidth(120);
        cols.getColumn(1).setCellRenderer(monoLeft);

        cols.getColumn(2).setPreferredWidth(155);
        cols.getColumn(2).setCellRenderer(textLeft);

        cols.getColumn(3).setPreferredWidth(85);
        cols.getColumn(3).setCellRenderer(monoLeft);

        cols.getColumn(4).setPreferredWidth(115);
        cols.getColumn(4).setCellRenderer(new SessionStatusCellRenderer());
    }

    private JPanel buildShowtimesTableCard() {
        JPanel card = ServerTheme.createSurfaceCard(12);
        card.setLayout(new BorderLayout(0, 10));

        JLabel header = new JLabel("Thống kê ghế & Tỷ lệ lấp đầy theo Suất chiếu");
        header.setFont(ServerThemeTokens.FONT_H3);
        header.setForeground(ServerThemeTokens.TEXT_PRIMARY);
        card.add(header, BorderLayout.NORTH);

        ServerTheme.configureDenseTable(showtimeTable);
        configureShowtimeTableColumns();

        JScrollPane scroll = new JScrollPane(showtimeTable);
        scroll.setBorder(BorderFactory.createLineBorder(ServerThemeTokens.BORDER_SUBTLE, 1));
        card.add(scroll, BorderLayout.CENTER);
        return card;
    }

    private void configureShowtimeTableColumns() {
        TableColumnModel cols = showtimeTable.getColumnModel();
        DefaultTableCellRenderer monoLeft = createAlignedRenderer(SwingConstants.LEFT, ServerThemeTokens.FONT_MONO);
        DefaultTableCellRenderer textLeft = createAlignedRenderer(SwingConstants.LEFT, ServerThemeTokens.FONT_BODY);
        DefaultTableCellRenderer numRight = createAlignedRenderer(SwingConstants.RIGHT, ServerThemeTokens.FONT_MONO);

        cols.getColumn(0).setPreferredWidth(70);
        cols.getColumn(0).setCellRenderer(monoLeft);

        cols.getColumn(1).setPreferredWidth(210);
        cols.getColumn(1).setCellRenderer(textLeft);

        cols.getColumn(2).setPreferredWidth(58);
        cols.getColumn(2).setCellRenderer(numRight);

        cols.getColumn(3).setPreferredWidth(64);
        cols.getColumn(3).setCellRenderer(numRight);

        cols.getColumn(4).setPreferredWidth(58);
        cols.getColumn(4).setCellRenderer(numRight);

        cols.getColumn(5).setPreferredWidth(135);
        cols.getColumn(5).setCellRenderer(new OccupancyProgressRenderer());
    }

    private JPanel buildLogConsolePanel() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 16));
        wrapper.setPreferredSize(new Dimension(0, 190));

        JPanel consoleCard = new JPanel(new BorderLayout(0, 6));
        consoleCard.setBackground(ServerThemeTokens.BG_CONSOLE);
        consoleCard.setBorder(ServerTheme.createCardBorder(10));

        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setOpaque(false);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        JLabel hdr = new JLabel("Log sự kiện mạng thời gian thực");
        hdr.setFont(ServerThemeTokens.FONT_CAPTION_BOLD);
        hdr.setForeground(ServerThemeTokens.TEXT_PRIMARY);
        logStateLabel.setFont(ServerThemeTokens.FONT_CAPTION);
        logStateLabel.setForeground(ServerThemeTokens.STATUS_ONLINE);
        left.add(hdr);
        left.add(logStateLabel);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        logCountLabel.setFont(ServerThemeTokens.FONT_CAPTION);
        logCountLabel.setForeground(ServerThemeTokens.TEXT_MUTED);
        ServerTheme.styleSecondaryButton(clearLogButton, 26);
        right.add(logCountLabel);
        right.add(clearLogButton);

        top.add(left, BorderLayout.WEST);
        top.add(right, BorderLayout.EAST);

        logTextPane.setEditable(false);
        logTextPane.setBackground(ServerThemeTokens.BG_CONSOLE);
        logTextPane.setForeground(ServerThemeTokens.TEXT_SECONDARY);
        logTextPane.setFont(ServerThemeTokens.FONT_MONO_LOG);
        logTextPane.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        JScrollPane scroll = new JScrollPane(logTextPane);
        scroll.setBorder(BorderFactory.createLineBorder(ServerThemeTokens.BORDER_SUBTLE, 1));
        scroll.getVerticalScrollBar().setUnitIncrement(16);

        consoleCard.add(top, BorderLayout.NORTH);
        consoleCard.add(scroll, BorderLayout.CENTER);
        wrapper.add(consoleCard, BorderLayout.CENTER);
        return wrapper;
    }

    private void wireActions() {
        refreshStatsButton.addActionListener(e -> triggerAsyncRefresh());

        toggleLogButton.addActionListener(e -> {
            logPaused = !logPaused;
            if (logPaused) {
                toggleLogButton.setText("Tiếp tục Log");
                logStateLabel.setText("Đã tạm dừng hiển thị log");
                logStateLabel.setForeground(ServerThemeTokens.STATUS_WARN);
            } else {
                toggleLogButton.setText("Tạm dừng Log");
                logStateLabel.setText("Đang ghi trực tiếp");
                logStateLabel.setForeground(ServerThemeTokens.STATUS_ONLINE);
                flushPausedLogs();
            }
        });

        clearLogButton.addActionListener(e -> {
            dashboardModel.clearLogs();
            pausedQueue.clear();
            logTextPane.setText("");
            updateLogCounterLabel();
        });
    }

    private ClientSessionRegistry.SessionListener createSessionListener() {
        return new ClientSessionRegistry.SessionListener() {
            @Override
            public void onClientConnected(String clientId, String remoteAddress) {
                appendLog(LogLevel.INFO, String.format("Client %s kết nối (%s) | Online: %d",
                        clientId, remoteAddress, sessionRegistry.getOnlineCount()));
                triggerAsyncRefresh();
            }

            @Override
            public void onClientDisconnected(String clientId) {
                appendLog(LogLevel.WARN, String.format("Client %s đã ngắt kết nối | Online: %d",
                        clientId, sessionRegistry.getOnlineCount()));
                triggerAsyncRefresh();
            }

            @Override
            public void onSessionDetached(String clientId, long gracePeriodMillis) {
                appendLog(LogLevel.WARN, String.format("Client %s mất kết nối tạm thời — giữ phiên %dms (Grace)",
                        clientId, gracePeriodMillis));
                triggerAsyncRefresh();
            }

            @Override
            public void onSessionResumed(String clientId, String remoteAddress) {
                appendLog(LogLevel.SUCCESS, String.format("Client %s đã khôi phục phiên từ %s",
                        clientId, remoteAddress));
                triggerAsyncRefresh();
            }

            @Override
            public void onSeatsBroadcasted(String showtimeId, List<Seat> updatedSeats) {
                appendLog(LogLevel.INFO, ServerDashboardModel.formatSeatBroadcastSummary(showtimeId, updatedSeats));
                triggerAsyncRefresh();
            }
        };
    }

    private void updateServerClock() {
        Instant now = Instant.now();
        String localStr = CLOCK_LOCAL_FMT.format(LocalDateTime.now());
        String utcStr = CLOCK_UTC_FMT.format(now);
        clockLabel.setText(localStr + " (UTC " + utcStr + ")");
    }

    public void triggerAsyncRefresh() {
        if (disposed.get() || !refreshInFlight.compareAndSet(false, true)) {
            return;
        }
        refreshExecutor.execute(() -> {
            try {
                DashboardSnapshot snapshot = collectSnapshot();
                SwingUtilities.invokeLater(() -> {
                    if (!disposed.get()) {
                        applySnapshot(snapshot);
                    }
                });
            } catch (Exception ex) {
                appendLog(LogLevel.ERROR, "Lỗi làm mới thống kê Server: " + ex.getMessage());
            } finally {
                refreshInFlight.set(false);
            }
        });
    }

    private DashboardSnapshot collectSnapshot() {
        int online = sessionRegistry != null ? sessionRegistry.getOnlineCount() : 0;
        int detached = sessionRegistry != null ? sessionRegistry.getDetachedSessionCount() : 0;
        List<ClientSessionRegistry.ClientSessionInfo> sessions = sessionRegistry != null
                ? sessionRegistry.getActiveSessionsSnapshot()
                : List.of();

        boolean dbOk = databaseManager != null && databaseManager.isHealthy();
        ServerStatsSnapshot stats = new ServerStatsSnapshot(online, 0L, BigDecimal.ZERO);
        List<SeatRepository.ShowtimeSeatStats> showtimeStats = List.of();

        if (dbOk) {
            try {
                if (bookingRepository != null) {
                    stats = bookingRepository.getServerStats(online);
                }
                if (seatRepository != null) {
                    showtimeStats = seatRepository.getShowtimeSeatStats();
                }
            } catch (SQLException ex) {
                dbOk = false;
                appendLog(LogLevel.ERROR, "Lỗi truy vấn thống kê SQL Server: " + ex.getMessage());
            }
        }

        int totalHolding = showtimeStats.stream().mapToInt(SeatRepository.ShowtimeSeatStats::holdingCount).sum();
        return new DashboardSnapshot(
                stats,
                online,
                detached,
                totalHolding,
                dbOk,
                sessions,
                showtimeStats,
                Instant.now()
        );
    }

    private void applySnapshot(DashboardSnapshot snapshot) {
        kpiOnlineValue.setText(String.valueOf(snapshot.onlineClients()));
        kpiOnlineSub.setText("DETACHED (Grace): " + snapshot.detachedClients());

        kpiHoldingValue.setText(String.valueOf(snapshot.totalHoldingSeats()));
        kpiTicketsValue.setText(String.valueOf(snapshot.stats().getTotalTicketsSold()));
        kpiRevenueValue.setText(ServerDashboardModel.formatCurrencyVnd(snapshot.stats().getTotalRevenue()));

        updateSqlPoolBadge(snapshot.dbHealthy());
        clientTableModel.setRows(snapshot.sessions());
        showtimeTableModel.setRows(snapshot.showtimes());
    }

    private void updateSqlPoolBadge(boolean healthy) {
        if (healthy) {
            sqlPoolBadge.setText("SQL Pool OK");
            sqlPoolBadge.setBackground(ServerThemeTokens.STATUS_ONLINE_BG);
            sqlPoolBadge.setForeground(ServerThemeTokens.STATUS_ONLINE_FG);
            sqlPoolBadge.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(ServerThemeTokens.STATUS_ONLINE, 1, true),
                    BorderFactory.createEmptyBorder(3, 8, 3, 8)
            ));
        } else {
            sqlPoolBadge.setText("SQL Pool Lỗi");
            sqlPoolBadge.setBackground(ServerThemeTokens.STATUS_DANGER_BG);
            sqlPoolBadge.setForeground(ServerThemeTokens.STATUS_DANGER_FG);
            sqlPoolBadge.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(ServerThemeTokens.STATUS_DANGER, 1, true),
                    BorderFactory.createEmptyBorder(3, 8, 3, 8)
            ));
        }
    }

    public void appendLog(LogLevel level, String message) {
        if (disposed.get()) {
            return;
        }
        LogEntry entry = new LogEntry(Instant.now(), level, message);
        SwingUtilities.invokeLater(() -> {
            if (disposed.get()) {
                return;
            }
            if (logPaused) {
                while (pausedQueue.size() >= ServerDashboardModel.MAX_LOG_LINES) {
                    pausedQueue.removeFirst();
                }
                pausedQueue.addLast(entry);
                logStateLabel.setText("Đã tạm dừng (" + pausedQueue.size() + " sự kiện chờ)");
                return;
            }
            appendEntryToDocument(entry);
        });
    }

    private void flushPausedLogs() {
        while (!pausedQueue.isEmpty()) {
            appendEntryToDocument(pausedQueue.removeFirst());
        }
    }

    private void appendEntryToDocument(LogEntry entry) {
        dashboardModel.addLogEntry(entry);
        StyledDocument doc = logTextPane.getStyledDocument();
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        Color color = switch (entry.level()) {
            case SUCCESS -> ServerThemeTokens.STATUS_ONLINE;
            case WARN -> ServerThemeTokens.STATUS_WARN;
            case ERROR -> ServerThemeTokens.STATUS_DANGER;
            case INFO -> ServerThemeTokens.STATUS_INFO;
        };
        StyleConstants.setForeground(attrs, color);

        try {
            String prefix = doc.getLength() > 0 ? "\n" : "";
            doc.insertString(doc.getLength(), prefix + entry.formatLine(), attrs);
            trimDocumentToMaxLines(doc, ServerDashboardModel.MAX_LOG_LINES);
            logTextPane.setCaretPosition(doc.getLength());
        } catch (BadLocationException ignored) {
        }
        updateLogCounterLabel();
    }

    private void trimDocumentToMaxLines(Document doc, int maxLines) throws BadLocationException {
        Element root = doc.getDefaultRootElement();
        while (root.getElementCount() > maxLines) {
            Element firstLine = root.getElement(0);
            int removeLen = Math.min(doc.getLength(), firstLine.getEndOffset());
            if (removeLen <= 0) {
                break;
            }
            doc.remove(0, removeLen);
        }
    }

    private void updateLogCounterLabel() {
        logCountLabel.setText(dashboardModel.getLogCount() + " / " + ServerDashboardModel.MAX_LOG_LINES + " dòng");
    }

    private void shutdownAndClose() {
        dispose();
        if (onShutdownRequested != null) {
            onShutdownRequested.run();
        }
    }

    @Override
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        clockTimer.stop();
        refreshTimer.stop();
        if (sessionRegistry != null && sessionListener != null) {
            sessionRegistry.removeListener(sessionListener);
        }
        refreshExecutor.shutdownNow();
        super.dispose();
    }

    private static JLabel createServiceBadge(String text, Color bg, Color border, Color fg) {
        JLabel badge = new JLabel(text);
        badge.setOpaque(true);
        badge.setFont(ServerThemeTokens.FONT_CAPTION_BOLD);
        badge.setBackground(bg);
        badge.setForeground(fg);
        badge.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border, 1, true),
                BorderFactory.createEmptyBorder(3, 8, 3, 8)
        ));
        return badge;
    }

    private static DefaultTableCellRenderer createAlignedRenderer(int align, Font font) {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(align);
                setFont(font);
                setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
                if (!isSelected) {
                    setBackground(row % 2 == 0 ? ServerThemeTokens.BG_SURFACE : ServerThemeTokens.BG_ALT_ROW);
                    setForeground(ServerThemeTokens.TEXT_PRIMARY);
                }
                return this;
            }
        };
    }

    private static final class SessionStatusCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            boolean detached = Boolean.TRUE.equals(value);
            setText(detached ? "DETACHED (Grace)" : "ONLINE");
            setHorizontalAlignment(SwingConstants.CENTER);
            setFont(ServerThemeTokens.FONT_CAPTION_BOLD);
            if (!isSelected) {
                setBackground(row % 2 == 0 ? ServerThemeTokens.BG_SURFACE : ServerThemeTokens.BG_ALT_ROW);
            }
            setForeground(detached ? ServerThemeTokens.STATUS_WARN : ServerThemeTokens.STATUS_ONLINE);
            return this;
        }
    }

    private static final class OccupancyProgressRenderer extends JProgressBar
            implements javax.swing.table.TableCellRenderer {

        OccupancyProgressRenderer() {
            super(0, 100);
            setStringPainted(true);
            setFont(ServerThemeTokens.FONT_CAPTION_BOLD);
            setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            SeatRepository.ShowtimeSeatStats stats =
                    (value instanceof SeatRepository.ShowtimeSeatStats s) ? s : null;
            int pct = stats != null ? stats.occupancyPercent() : 0;
            setValue(pct);
            setString(ServerDashboardModel.formatOccupancyText(stats));
            setBackground(isSelected
                    ? ServerThemeTokens.BRAND_SECONDARY
                    : (row % 2 == 0 ? ServerThemeTokens.BG_SURFACE : ServerThemeTokens.BG_ALT_ROW));
            if (pct >= 80) {
                setForeground(ServerThemeTokens.STATUS_DANGER);
            } else if (pct >= 40) {
                setForeground(ServerThemeTokens.ACCENT_GOLD);
            } else {
                setForeground(ServerThemeTokens.STATUS_ONLINE);
            }
            return this;
        }
    }

    private static final class ClientSessionTableModel extends AbstractTableModel {

        private static final String[] COLUMNS = {
                "ClientId", "Địa chỉ IP", "Tài khoản (Email)", "Suất đang xem", "Trạng thái"
        };
        private List<ClientSessionRegistry.ClientSessionInfo> rows = List.of();

        public void setRows(List<ClientSessionRegistry.ClientSessionInfo> rows) {
            this.rows = rows != null ? rows : List.of();
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            ClientSessionRegistry.ClientSessionInfo info = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> info.clientId();
                case 1 -> info.remoteAddress() != null ? info.remoteAddress() : "-";
                case 2 -> info.userEmail() != null ? info.userEmail() : "(Chưa đăng nhập)";
                case 3 -> info.viewingShowtimeId() != null ? info.viewingShowtimeId() : "-";
                case 4 -> info.detached();
                default -> "";
            };
        }
    }

    private static final class ShowtimeStatsTableModel extends AbstractTableModel {

        private static final String[] COLUMNS = {
                "Mã suất", "Phim & Phòng", "Trống", "Giữ", "Bán", "Lấp đầy"
        };
        private List<SeatRepository.ShowtimeSeatStats> rows = List.of();

        public void setRows(List<SeatRepository.ShowtimeSeatStats> rows) {
            this.rows = rows != null ? rows : List.of();
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            SeatRepository.ShowtimeSeatStats s = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> s.showtimeId();
                case 1 -> {
                    String time = s.startTime() != null ? SHOWTIME_FMT.format(s.startTime()) : "";
                    yield String.format("%s • %s (%s)", s.movieTitle(), s.roomName(), time);
                }
                case 2 -> s.availableCount();
                case 3 -> s.holdingCount();
                case 4 -> s.bookedCount();
                case 5 -> s;
                default -> "";
            };
        }
    }
}
