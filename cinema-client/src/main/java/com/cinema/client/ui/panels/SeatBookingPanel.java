package com.cinema.client.ui.panels;

import com.cinema.client.controller.BookingController;
import com.cinema.client.ui.components.SeatButton;
import com.cinema.client.ui.components.StatusBadge;
import com.cinema.client.ui.components.WrapLayout;
import com.cinema.client.ui.dialogs.CheckoutDialog;
import com.cinema.client.ui.dialogs.TicketResultDialog;
import com.cinema.client.ui.theme.CinemaTheme;
import com.cinema.client.ui.theme.ThemeTokens;
import com.cinema.client.ui.theme.VectorIcons;
import com.cinema.shared.enums.SeatStatus;
import com.cinema.shared.model.Movie;
import com.cinema.shared.model.Seat;
import com.cinema.shared.model.Showtime;
import com.cinema.shared.model.User;
import com.cinema.shared.protocol.dto.BookingResultResponse;
import com.cinema.shared.protocol.dto.HoldSeatResponse;
import com.cinema.shared.protocol.dto.SeatUpdateEvent;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.QuadCurve2D;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Màn hình đặt vé chính của Cinema Client:
 * Top Bar (trạng thái TLS/Reconnect) + Sidebar Phim/Suất chiếu + Sơ đồ ghế realtime + Cột Tóm tắt & TTL.
 * Tuân thủ đặc tả design-system/cinema-ticket-booking/pages/seat-booking.md.
 */
public class SeatBookingPanel extends JPanel {

    public interface NavigationCallbacks {
        void onLoggedOut(String bannerMessage);
    }

    private static final int MAX_SEATS_PER_SHOWTIME = 8;
    private static final NumberFormat VND_FORMAT = NumberFormat.getNumberInstance(Locale.of("vi", "VN"));
    private static final DateTimeFormatter SHOWTIME_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final NavigationCallbacks navCallbacks;
    private BookingController controller;

    // Top Bar & Alert Banner
    private final JLabel userInfoLabel = new JLabel();
    private final StatusBadge connectionBadge;
    private final JButton refreshButton = new JButton("Làm mới");
    private final JButton logoutButton = new JButton("Đăng xuất");
    private final JPanel alertBanner = new JPanel(new BorderLayout(10, 0));
    private final JLabel alertBannerLabel = new JLabel();
    private final JButton alertActionButton = new JButton("Đăng nhập lại");

    // Sidebar Movies & Showtimes
    private final DefaultListModel<Movie> movieModel = new DefaultListModel<>();
    private final JList<Movie> movieList = createViewportFittedList(movieModel);
    private final DefaultListModel<Showtime> showtimeModel = new DefaultListModel<>();
    private final JList<Showtime> showtimeList = createViewportFittedList(showtimeModel);

    // Center Seat Map
    private final JPanel seatGridPanel = new JPanel(new GridBagLayout());
    private final Map<String, SeatButton> seatButtonsById = new LinkedHashMap<>();
    private final Map<String, Seat> seatsById = new LinkedHashMap<>();

    // Right Order Summary & Countdown
    private final JLabel summaryMovieLabel = new JLabel("Chưa chọn suất chiếu");
    private final JLabel summaryShowtimeLabel = new JLabel("Chọn phim và suất ở cột bên trái");
    private final JLabel countdownValueLabel = new JLabel("--:--", JLabel.CENTER);
    private final JLabel countdownCaptionLabel = new JLabel("Chưa có ghế đang giữ", JLabel.CENTER);
    private final JPanel selectedSeatsListPanel = new JPanel();
    private final JPanel totalRow = new JPanel(new BorderLayout());
    private final JLabel totalAmountLabel = new JLabel("0 VND");
    private final JLabel feedbackLabel = new JLabel();
    private final JButton primaryCtaButton = new JButton("Chọn ghế để đặt");
    private final JButton releaseButton = new JButton("Nhả ghế đang giữ");

    private Movie currentMovie;
    private Showtime currentShowtime;
    private long lastRemainingSeconds = 0;
    private volatile Instant expiredHoldCutoff;
    private CheckoutDialog activeCheckoutDialog;

    public SeatBookingPanel(NavigationCallbacks navCallbacks) {
        this.navCallbacks = navCallbacks;
        setLayout(new BorderLayout());
        setBackground(ThemeTokens.BG_CANVAS);

        this.connectionBadge = new StatusBadge(
                "ONLINE",
                VectorIcons.lock(ThemeTokens.STATUS_ONLINE, 12),
                ThemeTokens.STATUS_ONLINE_BG,
                ThemeTokens.STATUS_ONLINE,
                ThemeTokens.SEAT_AVAIL_FG
        );

        add(buildNorthArea(), BorderLayout.NORTH);
        add(buildSidebar(), BorderLayout.WEST);
        add(buildSeatCenterArea(), BorderLayout.CENTER);
        add(buildSummaryPanel(), BorderLayout.EAST);

        wireInteractions();
        refreshSummaryState();
    }

    public void bindSession(BookingController controller, User user) {
        this.controller = controller;
        this.currentMovie = null;
        this.currentShowtime = null;
        this.seatButtonsById.clear();
        this.seatsById.clear();
        this.seatGridPanel.removeAll();
        this.seatGridPanel.revalidate();
        this.seatGridPanel.repaint();
        this.showtimeModel.clear();
        this.expiredHoldCutoff = null;
        resetCountdownDisplay();
        this.alertBanner.setVisible(false);
        hideFeedback();

        String userText = user != null
                ? user.getFullName() + " <" + user.getEmail() + ">"
                : "Khách";
        userInfoLabel.setText(userText);
        updateOnlineBadge(controller);
        refreshSummaryState();
        loadMovies();
    }

    private JPanel buildNorthArea() {
        JPanel northWrapper = new JPanel(new BorderLayout());
        northWrapper.setOpaque(false);

        JPanel topBar = new JPanel(new BorderLayout(16, 0));
        topBar.setBackground(ThemeTokens.BG_TOPBAR);
        topBar.setPreferredSize(new Dimension(0, 56));
        topBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeTokens.BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(8, 18, 8, 18)
        ));

        // Trái: Brand + User
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 4));
        left.setOpaque(false);
        JLabel brand = new JLabel("Cinema Booking", VectorIcons.filmTicket(ThemeTokens.ACCENT_GOLD_TEXT, 20), JLabel.LEFT);
        brand.setFont(ThemeTokens.FONT_H2);
        brand.setForeground(ThemeTokens.TEXT_PRIMARY);
        brand.setIconTextGap(8);

        JLabel sepDot = new JLabel("•");
        sepDot.setForeground(ThemeTokens.TEXT_MUTED);

        userInfoLabel.setFont(ThemeTokens.FONT_BODY);
        userInfoLabel.setForeground(ThemeTokens.TEXT_SECONDARY);
        left.add(brand);
        left.add(sepDot);
        left.add(userInfoLabel);

        // Giữa: Network Badge
        JPanel center = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 6));
        center.setOpaque(false);
        center.add(connectionBadge);

        // Phải: Refresh + Logout
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        right.setOpaque(false);
        CinemaTheme.styleSecondaryButton(refreshButton, 34);
        CinemaTheme.styleDangerButton(logoutButton, 34);
        right.add(refreshButton);
        right.add(logoutButton);

        topBar.add(left, BorderLayout.WEST);
        topBar.add(center, BorderLayout.CENTER);
        topBar.add(right, BorderLayout.EAST);

        // Banner cảnh báo rớt mạng / hết phiên
        alertBanner.setBackground(ThemeTokens.STATUS_WARN_BG);
        alertBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeTokens.STATUS_WARN),
                BorderFactory.createEmptyBorder(8, 18, 8, 18)
        ));
        alertBannerLabel.setFont(ThemeTokens.FONT_BODY);
        alertBannerLabel.setForeground(ThemeTokens.TEXT_PRIMARY);
        CinemaTheme.styleSecondaryButton(alertActionButton, 28);
        alertActionButton.setVisible(false);
        alertBanner.add(alertBannerLabel, BorderLayout.CENTER);
        alertBanner.add(alertActionButton, BorderLayout.EAST);
        alertBanner.setVisible(false);

        northWrapper.add(topBar, BorderLayout.NORTH);
        northWrapper.add(alertBanner, BorderLayout.SOUTH);
        return northWrapper;
    }

    private JPanel buildSidebar() {
        JPanel sidebar = new JPanel(new BorderLayout(0, 12));
        sidebar.setBackground(ThemeTokens.BG_SURFACE);
        sidebar.setPreferredSize(new Dimension(356, 0));
        sidebar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, ThemeTokens.BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(16, 14, 16, 14)
        ));

        // Danh sách Phim
        JPanel moviesBox = new JPanel(new BorderLayout(0, 8));
        moviesBox.setOpaque(false);
        JLabel moviesHeader = new JLabel("1. Chọn Phim đang chiếu");
        moviesHeader.setFont(ThemeTokens.FONT_H3);
        moviesHeader.setForeground(ThemeTokens.TEXT_PRIMARY);

        movieList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        movieList.setBackground(ThemeTokens.BG_SURFACE);
        movieList.setCellRenderer(new MovieCellRenderer());
        JScrollPane movieScroll = new JScrollPane(movieList);
        movieScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        movieScroll.getVerticalScrollBar().setUnitIncrement(16);
        movieScroll.setBorder(BorderFactory.createLineBorder(ThemeTokens.BORDER_SUBTLE, 1, true));
        movieScroll.setPreferredSize(new Dimension(0, 290));

        moviesBox.add(moviesHeader, BorderLayout.NORTH);
        moviesBox.add(movieScroll, BorderLayout.CENTER);

        // Danh sách Suất chiếu
        JPanel showtimesBox = new JPanel(new BorderLayout(0, 8));
        showtimesBox.setOpaque(false);
        JLabel showtimesHeader = new JLabel("2. Chọn Suất chiếu");
        showtimesHeader.setFont(ThemeTokens.FONT_H3);
        showtimesHeader.setForeground(ThemeTokens.TEXT_PRIMARY);

        showtimeList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        showtimeList.setBackground(ThemeTokens.BG_SURFACE);
        showtimeList.setCellRenderer(new ShowtimeCellRenderer());
        JScrollPane showScroll = new JScrollPane(showtimeList);
        showScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        showScroll.getVerticalScrollBar().setUnitIncrement(16);
        showScroll.setBorder(BorderFactory.createLineBorder(ThemeTokens.BORDER_SUBTLE, 1, true));

        showtimesBox.add(showtimesHeader, BorderLayout.NORTH);
        showtimesBox.add(showScroll, BorderLayout.CENTER);

        sidebar.add(moviesBox, BorderLayout.NORTH);
        sidebar.add(showtimesBox, BorderLayout.CENTER);
        return sidebar;
    }

    private JPanel buildSeatCenterArea() {
        JPanel center = new JPanel(new BorderLayout(0, 12));
        center.setBackground(ThemeTokens.BG_CANVAS);
        center.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));

        // Thanh chú thích 7 trạng thái (tự xuống dòng và giãn chiều cao khi hẹp)
        JPanel legend = new JPanel(new WrapLayout(FlowLayout.CENTER, 14, 6));
        legend.setBackground(ThemeTokens.BG_SURFACE);
        legend.setBorder(CinemaTheme.createCardBorder(6));
        legend.add(createLegendItem("Trống", ThemeTokens.SEAT_AVAIL_BG, ThemeTokens.SEAT_AVAIL_BORDER));
        legend.add(createLegendItem("Đang chọn", ThemeTokens.SEAT_SELECTED_BG, ThemeTokens.SEAT_SELECTED_BORDER));
        legend.add(createLegendItem("VIP", ThemeTokens.SEAT_VIP_BG, ThemeTokens.SEAT_VIP_BORDER));
        legend.add(createLegendItem("Ghế đôi", ThemeTokens.SEAT_COUPLE_BG, ThemeTokens.SEAT_COUPLE_BORDER));
        legend.add(createLegendItem("Tôi giữ (*)", ThemeTokens.SEAT_MY_HOLD_BG, ThemeTokens.SEAT_MY_HOLD_BORDER));
        legend.add(createLegendItem("Khách giữ (!)", ThemeTokens.SEAT_OTHER_HOLD_BG, ThemeTokens.SEAT_OTHER_HOLD_BORDER));
        legend.add(createLegendItem("Đã bán (X)", ThemeTokens.SEAT_BOOKED_BG, ThemeTokens.SEAT_BOOKED_BORDER));
        center.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                legend.revalidate();
            }
        });
        center.add(legend, BorderLayout.NORTH);

        // Vùng màn hình chiếu + lưới ghế
        JPanel theaterCanvas = new JPanel(new BorderLayout(0, 18));
        theaterCanvas.setBackground(ThemeTokens.BG_CANVAS);
        theaterCanvas.setBorder(BorderFactory.createEmptyBorder(12, 8, 12, 8));

        theaterCanvas.add(new ScreenArcBanner(), BorderLayout.NORTH);

        seatGridPanel.setBackground(ThemeTokens.BG_CANVAS);
        JPanel gridCenterWrap = new JPanel(new GridBagLayout());
        gridCenterWrap.setBackground(ThemeTokens.BG_CANVAS);
        gridCenterWrap.add(seatGridPanel);
        theaterCanvas.add(gridCenterWrap, BorderLayout.CENTER);

        JScrollPane scroll = new JScrollPane(theaterCanvas);
        scroll.setBorder(BorderFactory.createLineBorder(ThemeTokens.BORDER_SUBTLE, 1, true));
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        center.add(scroll, BorderLayout.CENTER);

        return center;
    }

    private JPanel buildSummaryPanel() {
        JPanel east = new JPanel(new BorderLayout(0, 12));
        east.setBackground(ThemeTokens.BG_SURFACE);
        east.setPreferredSize(new Dimension(315, 0));
        east.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, ThemeTokens.BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(16, 16, 16, 16)
        ));

        // Top info + Countdown
        JPanel topInfo = new JPanel();
        topInfo.setLayout(new BoxLayout(topInfo, BoxLayout.Y_AXIS));
        topInfo.setOpaque(false);

        JLabel title = new JLabel("Tóm tắt đặt vé");
        title.setFont(ThemeTokens.FONT_H2);
        title.setForeground(ThemeTokens.TEXT_PRIMARY);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        summaryMovieLabel.setFont(ThemeTokens.FONT_H3);
        summaryMovieLabel.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);
        summaryMovieLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        summaryShowtimeLabel.setFont(ThemeTokens.FONT_CAPTION);
        summaryShowtimeLabel.setForeground(ThemeTokens.TEXT_SECONDARY);
        summaryShowtimeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Hộp đồng hồ đếm ngược TTL
        JPanel ttlBox = new JPanel(new BorderLayout(0, 2));
        ttlBox.setBackground(ThemeTokens.BG_ELEVATED);
        ttlBox.setBorder(CinemaTheme.createCardBorder(12));
        ttlBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        ttlBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));

        countdownValueLabel.setFont(ThemeTokens.FONT_MONO_LG);
        countdownValueLabel.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);
        countdownCaptionLabel.setFont(ThemeTokens.FONT_CAPTION);
        countdownCaptionLabel.setForeground(ThemeTokens.TEXT_MUTED);
        ttlBox.add(countdownValueLabel, BorderLayout.CENTER);
        ttlBox.add(countdownCaptionLabel, BorderLayout.SOUTH);

        topInfo.add(title);
        topInfo.add(Box.createVerticalStrut(10));
        topInfo.add(summaryMovieLabel);
        topInfo.add(Box.createVerticalStrut(4));
        topInfo.add(summaryShowtimeLabel);
        topInfo.add(Box.createVerticalStrut(14));
        topInfo.add(ttlBox);
        topInfo.add(Box.createVerticalStrut(12));

        JSeparator sep = new JSeparator();
        sep.setForeground(ThemeTokens.BORDER_SUBTLE);
        sep.setAlignmentX(Component.LEFT_ALIGNMENT);
        topInfo.add(sep);
        east.add(topInfo, BorderLayout.NORTH);

        // Center danh sách ghế chọn/giữ
        selectedSeatsListPanel.setLayout(new BoxLayout(selectedSeatsListPanel, BoxLayout.Y_AXIS));
        selectedSeatsListPanel.setBackground(ThemeTokens.BG_SURFACE);
        JScrollPane seatListScroll = new JScrollPane(selectedSeatsListPanel);
        seatListScroll.setBorder(null);
        east.add(seatListScroll, BorderLayout.CENTER);

        // Bottom Tổng tiền + CTA
        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.setOpaque(false);

        totalRow.setOpaque(false);
        totalRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        totalRow.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        JLabel totalLbl = new JLabel("Tổng tạm tính");
        totalLbl.setFont(ThemeTokens.FONT_BODY);
        totalLbl.setForeground(ThemeTokens.TEXT_SECONDARY);
        totalAmountLabel.setFont(ThemeTokens.FONT_MONO);
        totalAmountLabel.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);
        totalRow.add(totalLbl, BorderLayout.WEST);
        totalRow.add(totalAmountLabel, BorderLayout.EAST);

        feedbackLabel.setFont(ThemeTokens.FONT_CAPTION);
        feedbackLabel.setForeground(ThemeTokens.STATUS_DANGER);
        feedbackLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        feedbackLabel.setVisible(false);

        CinemaTheme.stylePrimaryButton(primaryCtaButton, 42);
        primaryCtaButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        primaryCtaButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));

        CinemaTheme.styleSecondaryButton(releaseButton, 36);
        releaseButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        releaseButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));

        bottom.add(totalRow);
        bottom.add(feedbackLabel);
        bottom.add(Box.createVerticalStrut(8));
        bottom.add(primaryCtaButton);
        bottom.add(Box.createVerticalStrut(8));
        bottom.add(releaseButton);
        east.add(bottom, BorderLayout.SOUTH);

        return east;
    }

    private void wireInteractions() {
        movieList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                Movie selected = movieList.getSelectedValue();
                if (selected != null && (currentMovie == null || !selected.getId().equals(currentMovie.getId()))) {
                    currentMovie = selected;
                    loadShowtimes(selected.getId());
                }
            }
        });

        showtimeList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                Showtime selected = showtimeList.getSelectedValue();
                if (selected != null && (currentShowtime == null || !selected.getId().equals(currentShowtime.getId()))) {
                    currentShowtime = selected;
                    summaryMovieLabel.setText(currentMovie != null ? currentMovie.getTitle() : selected.getId());
                    String timeStr = selected.getStartTime() != null ? SHOWTIME_FMT.format(selected.getStartTime()) : "";
                    summaryShowtimeLabel.setText(selected.getRoomName() + " • " + timeStr);
                    loadSeatsForCurrentShowtime();
                }
            }
        });

        refreshButton.addActionListener(e -> {
            hideFeedback();
            if (currentShowtime != null) {
                loadSeatsForCurrentShowtime();
            } else {
                loadMovies();
            }
        });

        logoutButton.addActionListener(e -> performLogout());
        alertActionButton.addActionListener(e -> performLogout());

        primaryCtaButton.addActionListener(e -> {
            List<Seat> localSelected = getLocalSelectedSeats();
            if (!localSelected.isEmpty()) {
                performHoldSelectedSeats(localSelected);
            } else {
                List<Seat> myHeld = getMyHeldSeatsInCurrentShowtime();
                if (!myHeld.isEmpty()) {
                    openCheckoutDialog(myHeld);
                }
            }
        });

        releaseButton.addActionListener(e -> performReleaseMyHeldSeats());
    }

    private void loadMovies() {
        if (controller == null) {
            return;
        }
        new SwingWorker<List<Movie>, Void>() {
            @Override
            protected List<Movie> doInBackground() throws Exception {
                return controller.getMovies();
            }

            @Override
            protected void done() {
                try {
                    List<Movie> movies = get();
                    movieModel.clear();
                    for (Movie m : movies) {
                        movieModel.addElement(m);
                    }
                    if (!movies.isEmpty()) {
                        movieList.setSelectedIndex(0);
                    }
                } catch (Exception ex) {
                    showFeedback(unwrapMessage(ex), true);
                }
            }
        }.execute();
    }

    private void loadShowtimes(String movieId) {
        if (controller == null) {
            return;
        }
        showtimeModel.clear();
        new SwingWorker<List<Showtime>, Void>() {
            @Override
            protected List<Showtime> doInBackground() throws Exception {
                return controller.getShowtimes(movieId);
            }

            @Override
            protected void done() {
                try {
                    List<Showtime> list = get();
                    showtimeModel.clear();
                    for (Showtime st : list) {
                        showtimeModel.addElement(st);
                    }
                    if (!list.isEmpty()) {
                        showtimeList.setSelectedIndex(0);
                    }
                } catch (Exception ex) {
                    showFeedback(unwrapMessage(ex), true);
                }
            }
        }.execute();
    }

    public void loadSeatsForCurrentShowtime() {
        if (controller == null || currentShowtime == null) {
            return;
        }
        final String targetShowtimeId = currentShowtime.getId();
        refreshButton.setEnabled(false);

        new SwingWorker<List<Seat>, Void>() {
            @Override
            protected List<Seat> doInBackground() throws Exception {
                return controller.getSeats(targetShowtimeId);
            }

            @Override
            protected void done() {
                refreshButton.setEnabled(true);
                try {
                    List<Seat> seats = get();
                    renderSeatGrid(seats);
                    syncCountdownFromSeats(seats);
                } catch (Exception ex) {
                    showFeedback(unwrapMessage(ex), true);
                }
            }
        }.execute();
    }

    private void renderSeatGrid(List<Seat> seats) {
        seatGridPanel.removeAll();
        seatButtonsById.clear();
        seatsById.clear();

        if (seats == null || seats.isEmpty()) {
            seatGridPanel.revalidate();
            seatGridPanel.repaint();
            refreshSummaryState();
            return;
        }

        Map<Integer, List<Seat>> rows = new LinkedHashMap<>();
        seats.stream()
                .sorted(Comparator.comparingInt(Seat::getRowIndex).thenComparingInt(Seat::getColIndex))
                .forEach(s -> {
                    Seat normalized = normalizeSnapshotSeat(s);
                    seatsById.put(normalized.getSeatId(), normalized);
                    rows.computeIfAbsent(normalized.getRowIndex(), k -> new ArrayList<>()).add(normalized);
                });

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);

        for (Map.Entry<Integer, List<Seat>> entry : rows.entrySet()) {
            int rowIdx = entry.getKey();
            List<Seat> rowSeats = entry.getValue();
            String rowLabel = rowSeats.get(0).getRowLabel();

            gbc.gridx = 0;
            gbc.gridy = rowIdx;
            seatGridPanel.add(createRowLabel(rowLabel), gbc);

            for (Seat seat : rowSeats) {
                boolean isMine = controller != null && controller.isMyHeldSeat(seat);
                SeatButton btn = new SeatButton(seat, isMine);
                btn.addActionListener(e -> onSeatClicked(btn));

                seatButtonsById.put(seat.getSeatId(), btn);
                gbc.gridx = seat.getColIndex() + 1;
                gbc.gridy = rowIdx;
                seatGridPanel.add(btn, gbc);
            }
        }

        seatGridPanel.revalidate();
        seatGridPanel.repaint();
        refreshSummaryState();
    }

    private void onSeatClicked(SeatButton btn) {
        hideFeedback();
        if (!btn.isInteractive()) {
            return;
        }
        if (!btn.isLocalSelected()) {
            int heldCount = getMyHeldSeatsInCurrentShowtime().size();
            int localCount = getLocalSelectedSeats().size();
            if (heldCount + localCount >= MAX_SEATS_PER_SHOWTIME) {
                showFeedback("Chỉ được chọn tối đa " + MAX_SEATS_PER_SHOWTIME + " ghế cho mỗi suất chiếu.", true);
                return;
            }
            btn.setLocalSelected(true);
        } else {
            btn.setLocalSelected(false);
        }
        refreshSummaryState();
    }

    private void performHoldSelectedSeats(List<Seat> toHold) {
        if (controller == null || currentShowtime == null || toHold.isEmpty()) {
            return;
        }
        hideFeedback();
        List<String> ids = toHold.stream().map(Seat::getSeatId).toList();
        primaryCtaButton.setEnabled(false);
        primaryCtaButton.setText("Đang giữ ghế...");

        new SwingWorker<HoldSeatResponse, Void>() {
            @Override
            protected HoldSeatResponse doInBackground() throws Exception {
                return controller.holdSeats(currentShowtime.getId(), ids);
            }

            @Override
            protected void done() {
                try {
                    HoldSeatResponse res = get();
                    expiredHoldCutoff = null;
                    String myClientId = controller != null ? controller.getClientId() : null;
                    for (Seat s : res.getHeldSeats()) {
                        Seat heldSeat = new Seat(s);
                        if (heldSeat.getStatus() == null || heldSeat.getStatus() == SeatStatus.AVAILABLE) {
                            heldSeat.setStatus(SeatStatus.HOLDING);
                        }
                        if (heldSeat.getHeldByClientId() == null && myClientId != null) {
                            heldSeat.setHeldByClientId(myClientId);
                        }
                        if (heldSeat.getHoldExpiresAt() == null && res.getHoldExpiresAt() != null) {
                            heldSeat.setHoldExpiresAt(res.getHoldExpiresAt());
                        }
                        seatsById.put(heldSeat.getSeatId(), heldSeat);
                        SeatButton btn = seatButtonsById.get(heldSeat.getSeatId());
                        if (btn != null) {
                            btn.updateSeatState(heldSeat, true);
                        }
                    }
                    Instant expiry = res.getHoldExpiresAt();
                    if (expiry == null && controller != null) {
                        expiry = controller.getHoldExpiresAt();
                    }
                    if (expiry != null) {
                        long rem = Math.max(1L, Duration.between(Instant.now(), expiry).getSeconds());
                        handleCountdownTick(rem);
                    } else {
                        syncCountdownFromSeats(res.getHeldSeats());
                    }
                    showFeedback("Đã giữ " + res.getHeldSeats().size() + " ghế thành công.", false);
                } catch (Exception ex) {
                    showFeedback(unwrapMessage(ex), true);
                    loadSeatsForCurrentShowtime();
                } finally {
                    refreshSummaryState();
                }
            }
        }.execute();
    }

    private void performReleaseMyHeldSeats() {
        if (controller == null || currentShowtime == null) {
            return;
        }
        List<Seat> myHeld = getMyHeldSeatsInCurrentShowtime();
        if (myHeld.isEmpty()) {
            return;
        }
        hideFeedback();
        List<String> ids = myHeld.stream().map(Seat::getSeatId).toList();
        releaseButton.setEnabled(false);

        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                return controller.releaseSeats(currentShowtime.getId(), ids);
            }

            @Override
            protected void done() {
                try {
                    boolean released = get();
                    if (released) {
                        for (String id : ids) {
                            Seat seat = seatsById.get(id);
                            if (seat != null) {
                                seat.setStatus(SeatStatus.AVAILABLE);
                                seat.setHeldByClientId(null);
                                seat.setHoldExpiresAt(null);
                                SeatButton btn = seatButtonsById.get(id);
                                if (btn != null) {
                                    btn.updateSeatState(seat, false);
                                }
                            }
                        }
                        resetCountdownDisplay();
                        showFeedback("Đã nhả " + ids.size() + " ghế đang giữ.", false);
                    }
                } catch (Exception ex) {
                    showFeedback(unwrapMessage(ex), true);
                } finally {
                    refreshSummaryState();
                }
            }
        }.execute();
    }

    private void openCheckoutDialog(List<Seat> heldSeats) {
        if (controller == null || currentShowtime == null) {
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        String movieTitle = currentMovie != null ? currentMovie.getTitle() : currentShowtime.getMovieTitle();
        activeCheckoutDialog = new CheckoutDialog(
                owner,
                controller,
                movieTitle,
                currentShowtime,
                heldSeats,
                lastRemainingSeconds,
                new CheckoutDialog.CheckoutListener() {
                    @Override
                    public void onPaymentCompleted(BookingResultResponse result) {
                        activeCheckoutDialog = null;
                        resetCountdownDisplay();
                        loadSeatsForCurrentShowtime();
                        new TicketResultDialog(owner, result).setVisible(true);
                    }

                    @Override
                    public void onBookingCancelled() {
                        activeCheckoutDialog = null;
                        resetCountdownDisplay();
                        loadSeatsForCurrentShowtime();
                        showFeedback("Đã hủy đơn và trả lại ghế.", false);
                    }
                }
        );
        activeCheckoutDialog.setVisible(true);
        activeCheckoutDialog = null;
    }

    private void performLogout() {
        BookingController ctrl = this.controller;
        if (ctrl == null) {
            navCallbacks.onLoggedOut(null);
            return;
        }
        logoutButton.setEnabled(false);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                if (ctrl.isConnected()) {
                    ctrl.logout();
                }
                return null;
            }

            @Override
            protected void done() {
                logoutButton.setEnabled(true);
                navCallbacks.onLoggedOut(null);
            }
        }.execute();
    }

    // --- Các phương thức được gọi từ CinemaClientFrame trên EDT ---

    public void handleSeatsUpdated(SeatUpdateEvent event) {
        if (event == null || currentShowtime == null || !currentShowtime.getId().equals(event.getShowtimeId())) {
            return;
        }
        for (Seat updated : event.getUpdatedSeats()) {
            seatsById.put(updated.getSeatId(), new Seat(updated));
            SeatButton btn = seatButtonsById.get(updated.getSeatId());
            if (btn != null) {
                boolean isMine = controller != null && controller.isMyHeldSeat(updated);
                btn.updateSeatState(updated, isMine);
            }
        }
        refreshSummaryState();
    }

    public void handleBookingCompleted(BookingResultResponse result) {
        resetCountdownDisplay();
        if (activeCheckoutDialog != null && activeCheckoutDialog.isDisplayable()) {
            activeCheckoutDialog.onExternalBookingCompleted(result);
            return;
        }
        loadSeatsForCurrentShowtime();
        Window owner = SwingUtilities.getWindowAncestor(this);
        new TicketResultDialog(owner, result).setVisible(true);
    }

    public void handleCountdownTick(long remainingSeconds) {
        if (remainingSeconds <= 0) {
            resetCountdownDisplay();
            if (activeCheckoutDialog != null && activeCheckoutDialog.isDisplayable()) {
                activeCheckoutDialog.updateCountdown(0);
            }
            return;
        }
        this.lastRemainingSeconds = remainingSeconds;
        countdownValueLabel.setText(String.format("%02d:%02d", remainingSeconds / 60, remainingSeconds % 60));
        boolean urgent = remainingSeconds < 30;
        countdownValueLabel.setForeground(urgent ? ThemeTokens.STATUS_DANGER : ThemeTokens.ACCENT_GOLD_TEXT);
        countdownCaptionLabel.setText(urgent ? "Sắp hết thời gian giữ ghế!" : "Thời gian giữ ghế còn lại");
        countdownCaptionLabel.setForeground(urgent ? ThemeTokens.STATUS_DANGER : ThemeTokens.TEXT_MUTED);
        if (activeCheckoutDialog != null && activeCheckoutDialog.isDisplayable()) {
            activeCheckoutDialog.updateCountdown(remainingSeconds);
        }
    }

    public void handleHoldExpired() {
        Instant cutoff = Instant.now();
        for (Seat s : seatsById.values()) {
            if (isOwnedHeldSeat(s) && s.getHoldExpiresAt() != null && s.getHoldExpiresAt().isAfter(cutoff)) {
                cutoff = s.getHoldExpiresAt();
            }
        }
        this.expiredHoldCutoff = cutoff;

        clearMyHeldSeatsLocally();
        resetCountdownDisplay();
        refreshSummaryState();

        if (activeCheckoutDialog != null && activeCheckoutDialog.isDisplayable()) {
            activeCheckoutDialog.updateCountdown(0);
        }
        showFeedback("Thời gian giữ ghế đã hết hạn!", true);
        loadSeatsForCurrentShowtime();
    }

    private void clearMyHeldSeatsLocally() {
        for (Seat seat : seatsById.values()) {
            if (isOwnedHeldSeat(seat)) {
                seat.setStatus(SeatStatus.AVAILABLE);
                seat.setHeldByClientId(null);
                seat.setHoldExpiresAt(null);
                SeatButton btn = seatButtonsById.get(seat.getSeatId());
                if (btn != null) {
                    btn.updateSeatState(seat, false);
                }
            }
        }
    }

    private Seat normalizeSnapshotSeat(Seat raw) {
        Seat copy = new Seat(raw);
        if (copy.getStatus() == SeatStatus.HOLDING && copy.getHoldExpiresAt() != null) {
            boolean passedNow = !copy.getHoldExpiresAt().isAfter(Instant.now());
            boolean matchedExpiredHold = expiredHoldCutoff != null
                    && isMyClientHolder(copy)
                    && !copy.getHoldExpiresAt().isAfter(expiredHoldCutoff);
            if (passedNow || matchedExpiredHold) {
                copy.setStatus(SeatStatus.AVAILABLE);
                copy.setHeldByClientId(null);
                copy.setHoldExpiresAt(null);
            }
        }
        return copy;
    }

    private boolean isMyClientHolder(Seat seat) {
        String myId = controller != null ? controller.getClientId() : null;
        return seat != null
                && myId != null
                && seat.getHeldByClientId() != null
                && myId.trim().equals(seat.getHeldByClientId().trim());
    }

    public void handleDisconnected(String reason) {
        connectionBadge.updateState(
                "Mất kết nối",
                VectorIcons.alert(ThemeTokens.STATUS_DANGER, 12),
                ThemeTokens.STATUS_DANGER_BG,
                ThemeTokens.STATUS_DANGER,
                ThemeTokens.SEAT_BOOKED_FG
        );
        alertBanner.setBackground(ThemeTokens.STATUS_WARN_BG);
        alertBannerLabel.setIcon(VectorIcons.alert(ThemeTokens.STATUS_WARN, 15));
        alertBannerLabel.setText(reason + " — Hệ thống đang thử kết nối lại...");
        alertActionButton.setVisible(false);
        alertBanner.setVisible(true);
        primaryCtaButton.setEnabled(false);
    }

    public void handleReconnecting(int attempt, int maxAttempts, long delayMillis) {
        connectionBadge.updateState(
                String.format("Đang kết nối lại (%d/%d)...", attempt, maxAttempts),
                VectorIcons.wifi(ThemeTokens.STATUS_WARN, 12),
                ThemeTokens.STATUS_WARN_BG,
                ThemeTokens.STATUS_WARN,
                ThemeTokens.ACCENT_GOLD_TEXT
        );
        alertBannerLabel.setText(String.format("Đang tự kết nối lại lần %d/%d (chờ %dms)...",
                attempt, maxAttempts, delayMillis));
        alertBanner.setVisible(true);
    }

    public void handleReconnected(BookingController ctrl, User restoredUser) {
        this.controller = ctrl;
        updateOnlineBadge(ctrl);
        alertBanner.setVisible(false);
        if (restoredUser != null) {
            userInfoLabel.setText(restoredUser.getFullName() + " <" + restoredUser.getEmail() + ">");
        }
        refreshSummaryState();
        loadSeatsForCurrentShowtime();
        showFeedback("Đã khôi phục kết nối & phiên làm việc thành công.", false);
    }

    public void handleSessionExpired(String reason) {
        connectionBadge.updateState(
                "Phiên hết hạn",
                VectorIcons.alert(ThemeTokens.STATUS_DANGER, 12),
                ThemeTokens.STATUS_DANGER_BG,
                ThemeTokens.STATUS_DANGER,
                ThemeTokens.SEAT_BOOKED_FG
        );
        alertBanner.setBackground(ThemeTokens.STATUS_DANGER_BG);
        alertBannerLabel.setIcon(VectorIcons.alert(ThemeTokens.STATUS_DANGER, 15));
        alertBannerLabel.setText("Phiên làm việc đã hết hạn (" + reason + "). Vui lòng đăng nhập lại.");
        alertActionButton.setVisible(true);
        alertBanner.setVisible(true);
        resetCountdownDisplay();
        refreshSummaryState();
    }

    public void handleReconnectFailed(String reason) {
        connectionBadge.updateState(
                "Mất kết nối",
                VectorIcons.alert(ThemeTokens.STATUS_DANGER, 12),
                ThemeTokens.STATUS_DANGER_BG,
                ThemeTokens.STATUS_DANGER,
                ThemeTokens.SEAT_BOOKED_FG
        );
        alertBanner.setBackground(ThemeTokens.STATUS_DANGER_BG);
        alertBannerLabel.setText(reason);
        alertActionButton.setVisible(true);
        alertBanner.setVisible(true);
    }

    private void updateOnlineBadge(BookingController ctrl) {
        if (ctrl == null) {
            return;
        }
        String text = (ctrl.isTlsEnabled() ? "ONLINE • TLS • " : "ONLINE • TCP • ") + ctrl.getClientId();
        connectionBadge.updateState(
                text,
                VectorIcons.lock(ThemeTokens.STATUS_ONLINE, 12),
                ThemeTokens.STATUS_ONLINE_BG,
                ThemeTokens.STATUS_ONLINE,
                ThemeTokens.SEAT_AVAIL_FG
        );
    }

    private void refreshSummaryState() {
        List<Seat> localSelected = getLocalSelectedSeats();
        List<Seat> myHeld = getMyHeldSeatsInCurrentShowtime();

        selectedSeatsListPanel.removeAll();
        BigDecimal total = BigDecimal.ZERO;

        if (!myHeld.isEmpty()) {
            JLabel heldHdr = new JLabel("Đang giữ (" + myHeld.size() + " ghế):");
            heldHdr.setFont(ThemeTokens.FONT_CAPTION);
            heldHdr.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);
            heldHdr.setAlignmentX(Component.LEFT_ALIGNMENT);
            selectedSeatsListPanel.add(heldHdr);
            selectedSeatsListPanel.add(Box.createVerticalStrut(4));
            for (Seat s : myHeld) {
                selectedSeatsListPanel.add(createSummarySeatRow(s, true));
                if (s.getPrice() != null) {
                    total = total.add(s.getPrice());
                }
            }
            selectedSeatsListPanel.add(Box.createVerticalStrut(10));
        }

        if (!localSelected.isEmpty()) {
            JLabel selHdr = new JLabel("Đang chọn (" + localSelected.size() + " ghế):");
            selHdr.setFont(ThemeTokens.FONT_CAPTION);
            selHdr.setForeground(ThemeTokens.SEAT_SELECTED_BORDER);
            selHdr.setAlignmentX(Component.LEFT_ALIGNMENT);
            selectedSeatsListPanel.add(selHdr);
            selectedSeatsListPanel.add(Box.createVerticalStrut(4));
            for (Seat s : localSelected) {
                selectedSeatsListPanel.add(createSummarySeatRow(s, false));
                if (s.getPrice() != null) {
                    total = total.add(s.getPrice());
                }
            }
        }

        if (myHeld.isEmpty() && localSelected.isEmpty()) {
            JLabel empty = new JLabel("Chưa chọn ghế nào trên sơ đồ");
            empty.setFont(ThemeTokens.FONT_CAPTION);
            empty.setForeground(ThemeTokens.TEXT_MUTED);
            selectedSeatsListPanel.add(empty);
        }

        boolean hasActiveSeats = !myHeld.isEmpty() || !localSelected.isEmpty();
        totalRow.setVisible(hasActiveSeats);
        totalAmountLabel.setText(VND_FORMAT.format(total) + " VND");
        if (totalRow.getParent() != null) {
            totalRow.getParent().revalidate();
            totalRow.getParent().repaint();
        }

        boolean online = controller != null && controller.isConnected();
        if (!localSelected.isEmpty()) {
            primaryCtaButton.setText("Giữ ghế đã chọn (" + localSelected.size() + ")");
            primaryCtaButton.setEnabled(online);
        } else if (!myHeld.isEmpty()) {
            primaryCtaButton.setText("Tiến hành thanh toán (" + myHeld.size() + ")");
            primaryCtaButton.setEnabled(online);
        } else {
            primaryCtaButton.setText("Chọn ghế để đặt");
            primaryCtaButton.setEnabled(false);
        }
        releaseButton.setEnabled(online && !myHeld.isEmpty());

        selectedSeatsListPanel.revalidate();
        selectedSeatsListPanel.repaint();

        if (!myHeld.isEmpty() && lastRemainingSeconds <= 0) {
            syncCountdownFromSeats(myHeld);
        }
    }

    private void syncCountdownFromSeats(List<Seat> seats) {
        if (controller == null || seats == null) {
            return;
        }
        Instant earliest = null;
        for (Seat s : seats) {
            if (isOwnedHeldSeat(s) && s.getHoldExpiresAt() != null) {
                if (earliest == null || s.getHoldExpiresAt().isBefore(earliest)) {
                    earliest = s.getHoldExpiresAt();
                }
            }
        }
        if (earliest == null && !getMyHeldSeatsInCurrentShowtime().isEmpty()) {
            earliest = controller.getHoldExpiresAt();
        }
        if (earliest != null) {
            long rem = Duration.between(Instant.now(), earliest).getSeconds();
            if (rem > 0) {
                handleCountdownTick(rem);
                return;
            }
        }
        resetCountdownDisplay();
    }

    private void resetCountdownDisplay() {
        this.lastRemainingSeconds = 0;
        countdownValueLabel.setText("--:--");
        countdownValueLabel.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);
        countdownCaptionLabel.setText("Chưa có ghế đang giữ");
        countdownCaptionLabel.setForeground(ThemeTokens.TEXT_MUTED);
    }

    private List<Seat> getLocalSelectedSeats() {
        List<Seat> list = new ArrayList<>();
        for (SeatButton btn : seatButtonsById.values()) {
            if (btn.isLocalSelected() && btn.getSeat().getStatus() == SeatStatus.AVAILABLE) {
                list.add(btn.getSeat());
            }
        }
        return list;
    }

    private List<Seat> getMyHeldSeatsInCurrentShowtime() {
        List<Seat> list = new ArrayList<>();
        if (controller == null) {
            return list;
        }
        for (Seat seat : seatsById.values()) {
            if (isOwnedHeldSeat(seat)) {
                list.add(seat);
            }
        }
        return list;
    }

    private boolean isOwnedHeldSeat(Seat seat) {
        if (seat == null || seat.getStatus() != SeatStatus.HOLDING) {
            return false;
        }
        if (controller != null && controller.isMyHeldSeat(seat)) {
            return true;
        }
        SeatButton btn = seatButtonsById.get(seat.getSeatId());
        return btn != null && btn.isMyHeldSeat() && btn.getSeat().getStatus() == SeatStatus.HOLDING;
    }

    private JPanel createSummarySeatRow(Seat s, boolean held) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        JLabel left = new JLabel(String.format("%s (%s)%s", s.getSeatId(), s.getType(), held ? " *" : ""));
        left.setFont(ThemeTokens.FONT_BODY);
        left.setForeground(ThemeTokens.TEXT_PRIMARY);
        BigDecimal price = s.getPrice() != null ? s.getPrice() : BigDecimal.ZERO;
        JLabel right = new JLabel(VND_FORMAT.format(price) + " đ");
        right.setFont(ThemeTokens.FONT_MONO);
        right.setForeground(ThemeTokens.TEXT_SECONDARY);
        row.add(left, BorderLayout.WEST);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private static JPanel createLegendItem(String text, Color bg, Color border) {
        JPanel item = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        item.setOpaque(false);
        JPanel swatch = new JPanel();
        swatch.setPreferredSize(new Dimension(14, 14));
        swatch.setBackground(bg);
        swatch.setBorder(BorderFactory.createLineBorder(border, 1));
        JLabel label = new JLabel(text);
        label.setFont(ThemeTokens.FONT_CAPTION);
        label.setForeground(ThemeTokens.TEXT_SECONDARY);
        item.add(swatch);
        item.add(label);
        return item;
    }

    private static JLabel createRowLabel(String row) {
        JLabel lbl = new JLabel(row, JLabel.CENTER);
        lbl.setPreferredSize(new Dimension(24, 42));
        lbl.setFont(ThemeTokens.FONT_MONO);
        lbl.setForeground(ThemeTokens.TEXT_MUTED);
        return lbl;
    }

    private void showFeedback(String msg, boolean isError) {
        String safe = msg == null ? "" : msg
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
        feedbackLabel.setText("<html><div style='width:248px'>" + safe + "</div></html>");
        feedbackLabel.setForeground(isError ? ThemeTokens.STATUS_DANGER : ThemeTokens.STATUS_ONLINE);
        feedbackLabel.setVisible(true);
    }

    private void hideFeedback() {
        feedbackLabel.setVisible(false);
    }

    private static <T> JList<T> createViewportFittedList(DefaultListModel<T> model) {
        return new JList<>(model) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }
        };
    }

    private static String unwrapMessage(Throwable ex) {
        Throwable cur = ex;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getMessage() != null ? cur.getMessage() : cur.getClass().getSimpleName();
    }

    private static final class ScreenArcBanner extends JPanel {
        ScreenArcBanner() {
            setPreferredSize(new Dimension(420, 42));
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int x1 = Math.max(40, w / 8);
                int x2 = w - x1;
                g2.setColor(ThemeTokens.ACCENT_GOLD);
                g2.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(new QuadCurve2D.Float(x1, 20, w / 2f, 2, x2, 20));

                g2.setColor(ThemeTokens.TEXT_MUTED);
                g2.setFont(ThemeTokens.FONT_CAPTION);
                String text = "MÀN HÌNH CHIẾU";
                int textW = g2.getFontMetrics().stringWidth(text);
                g2.drawString(text, (w - textW) / 2, 36);
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class MovieCellRenderer implements ListCellRenderer<Movie> {
        @Override
        public Component getListCellRendererComponent(JList<? extends Movie> list, Movie value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            JPanel card = new JPanel(new BorderLayout(0, 4));
            card.setBackground(isSelected ? ThemeTokens.BRAND_SECONDARY : ThemeTokens.BG_SURFACE);
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, isSelected ? 3 : 0, 1, 0,
                            isSelected ? ThemeTokens.ACCENT_GOLD : ThemeTokens.BORDER_SUBTLE),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)
            ));

            JPanel topRow = new JPanel(new BorderLayout(8, 0));
            topRow.setOpaque(false);

            JLabel title = new JLabel(value.getTitle());
            title.setFont(ThemeTokens.FONT_BODY_BOLD);
            title.setForeground(ThemeTokens.TEXT_PRIMARY);
            topRow.add(title, BorderLayout.CENTER);

            String rating = value.getAgeRating() != null ? value.getAgeRating().trim() : "";
            if (!rating.isEmpty()) {
                JLabel ageBadge = new JLabel(rating);
                ageBadge.setOpaque(true);
                ageBadge.setFont(ThemeTokens.FONT_CAPTION);
                ageBadge.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);
                ageBadge.setBackground(ThemeTokens.BG_ELEVATED);
                ageBadge.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(ThemeTokens.ACCENT_GOLD, 1, true),
                        BorderFactory.createEmptyBorder(1, 6, 1, 6)
                ));
                topRow.add(ageBadge, BorderLayout.EAST);
            }

            JLabel meta = new JLabel(String.format("%s • %d phút",
                    value.getGenre(), value.getDurationMinutes()));
            meta.setFont(ThemeTokens.FONT_CAPTION);
            meta.setForeground(isSelected ? ThemeTokens.TEXT_SECONDARY : ThemeTokens.TEXT_MUTED);

            card.add(topRow, BorderLayout.NORTH);
            card.add(meta, BorderLayout.SOUTH);
            return card;
        }
    }

    private static final class ShowtimeCellRenderer implements ListCellRenderer<Showtime> {
        @Override
        public Component getListCellRendererComponent(JList<? extends Showtime> list, Showtime value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            JPanel card = new JPanel(new BorderLayout(0, 4));
            card.setBackground(isSelected ? ThemeTokens.BRAND_SECONDARY : ThemeTokens.BG_SURFACE);
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, isSelected ? 3 : 0, 1, 0,
                            isSelected ? ThemeTokens.ACCENT_GOLD : ThemeTokens.BORDER_SUBTLE),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)
            ));

            JPanel topRow = new JPanel(new BorderLayout(8, 0));
            topRow.setOpaque(false);

            JLabel roomLabel = new JLabel(value.getRoomName());
            roomLabel.setFont(ThemeTokens.FONT_BODY_BOLD);
            roomLabel.setForeground(ThemeTokens.TEXT_PRIMARY);
            topRow.add(roomLabel, BorderLayout.CENTER);

            String timeStr = value.getStartTime() != null ? SHOWTIME_FMT.format(value.getStartTime()) : "";
            JLabel timeLabel = new JLabel(timeStr);
            timeLabel.setFont(ThemeTokens.FONT_MONO);
            timeLabel.setForeground(ThemeTokens.ACCENT_GOLD_TEXT);
            topRow.add(timeLabel, BorderLayout.EAST);

            BigDecimal base = value.getBasePrice() != null ? value.getBasePrice() : BigDecimal.ZERO;
            JLabel price = new JLabel("Giá chuẩn: " + VND_FORMAT.format(base) + " VND");
            price.setFont(ThemeTokens.FONT_CAPTION);
            price.setForeground(ThemeTokens.TEXT_SECONDARY);

            card.add(topRow, BorderLayout.NORTH);
            card.add(price, BorderLayout.SOUTH);
            return card;
        }
    }
}

