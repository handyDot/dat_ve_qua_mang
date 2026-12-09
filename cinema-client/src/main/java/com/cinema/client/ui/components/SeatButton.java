package com.cinema.client.ui.components;

import com.cinema.client.ui.theme.ThemeTokens;
import com.cinema.shared.enums.SeatStatus;
import com.cinema.shared.enums.SeatType;
import com.cinema.shared.model.Seat;

import javax.swing.JButton;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * Nút hiển thị một ghế trên sơ đồ rạp: kết hợp màu sắc + kiểu viền + ký hiệu trạng thái
 * (không bao giờ phụ thuộc chỉ vào màu) và hỗ trợ hover/tooltip tức thì.
 */
public class SeatButton extends JButton {

    private static final NumberFormat VND_FORMAT = NumberFormat.getNumberInstance(Locale.of("vi", "VN"));
    private static final Stroke SOLID_THIN = new BasicStroke(1.5f);
    private static final Stroke SOLID_THICK = new BasicStroke(2.2f);
    private static final Stroke DASHED = new BasicStroke(
            1.3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{4f, 3f}, 0f);

    private Seat seat;
    private boolean myHeldSeat;
    private boolean localSelected;
    private boolean hovered;

    public SeatButton(Seat seat, boolean myHeldSeat) {
        this.seat = new Seat(seat);
        this.myHeldSeat = myHeldSeat;
        setPreferredSize(new Dimension(58, 46));
        setMinimumSize(new Dimension(54, 42));
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);

        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hovered = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hovered = false;
                repaint();
            }
        });
        syncVisualMetadata();
    }

    public Seat getSeat() {
        return seat;
    }

    public boolean isMyHeldSeat() {
        return myHeldSeat;
    }

    public boolean isLocalSelected() {
        return localSelected;
    }

    public void setLocalSelected(boolean localSelected) {
        this.localSelected = localSelected;
        syncVisualMetadata();
        repaint();
    }

    public void updateSeatState(Seat updated, boolean isMine) {
        this.seat = new Seat(updated);
        this.myHeldSeat = isMine;
        if (updated.getStatus() != SeatStatus.AVAILABLE) {
            this.localSelected = false;
        }
        syncVisualMetadata();
        repaint();
    }

    public boolean isInteractive() {
        return seat.getStatus() == SeatStatus.AVAILABLE;
    }

    private void syncVisualMetadata() {
        setCursor(isInteractive()
                ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                : Cursor.getDefaultCursor());

        String typeText = switch (seat.getType()) {
            case VIP -> "VIP";
            case COUPLE -> "Ghế đôi";
            case STANDARD -> "Thường";
        };
        String statusText = switch (seat.getStatus()) {
            case AVAILABLE -> localSelected ? "Đang chọn" : "Còn trống";
            case HOLDING -> myHeldSeat ? "Bạn đang giữ (*)" : "Khách khác đang giữ (!)";
            case BOOKED -> "Đã bán (X)";
        };
        BigDecimal price = seat.getPrice() != null ? seat.getPrice() : BigDecimal.ZERO;
        String formattedPrice = VND_FORMAT.format(price) + " VND";
        setToolTipText(String.format("Ghế %s (%s) • %s • %s",
                seat.getSeatId(), typeText, statusText, formattedPrice));
        getAccessibleContext().setAccessibleName("Ghế " + seat.getSeatId() + " " + statusText);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();

            Color bg;
            Color border;
            Color fg;
            Stroke stroke = SOLID_THIN;
            String subTag = switch (seat.getType()) {
                case VIP -> "VIP";
                case COUPLE -> "ĐÔI";
                case STANDARD -> "";
            };

            if (seat.getStatus() == SeatStatus.BOOKED) {
                bg = ThemeTokens.SEAT_BOOKED_BG;
                border = ThemeTokens.SEAT_BOOKED_BORDER;
                fg = ThemeTokens.SEAT_BOOKED_FG;
                subTag = "X";
            } else if (seat.getStatus() == SeatStatus.HOLDING) {
                if (myHeldSeat) {
                    bg = ThemeTokens.SEAT_MY_HOLD_BG;
                    border = ThemeTokens.SEAT_MY_HOLD_BORDER;
                    fg = ThemeTokens.SEAT_MY_HOLD_FG;
                    stroke = SOLID_THICK;
                    subTag = "* GIỮ";
                } else {
                    bg = ThemeTokens.SEAT_OTHER_HOLD_BG;
                    border = ThemeTokens.SEAT_OTHER_HOLD_BORDER;
                    fg = ThemeTokens.SEAT_OTHER_HOLD_FG;
                    stroke = DASHED;
                    subTag = "! BẬN";
                }
            } else if (localSelected) {
                bg = ThemeTokens.SEAT_SELECTED_BG;
                border = ThemeTokens.SEAT_SELECTED_BORDER;
                fg = ThemeTokens.SEAT_SELECTED_FG;
                stroke = SOLID_THICK;
                subTag = "CHỌN";
            } else if (seat.getType() == SeatType.VIP) {
                bg = hovered ? new Color(0x28, 0x24, 0x62) : ThemeTokens.SEAT_VIP_BG;
                border = ThemeTokens.SEAT_VIP_BORDER;
                fg = ThemeTokens.SEAT_VIP_FG;
            } else if (seat.getType() == SeatType.COUPLE) {
                bg = hovered ? new Color(0x58, 0x1C, 0x87) : ThemeTokens.SEAT_COUPLE_BG;
                border = ThemeTokens.SEAT_COUPLE_BORDER;
                fg = ThemeTokens.SEAT_COUPLE_FG;
            } else {
                bg = hovered ? ThemeTokens.SEAT_AVAIL_HOVER : ThemeTokens.SEAT_AVAIL_BG;
                border = ThemeTokens.SEAT_AVAIL_BORDER;
                fg = ThemeTokens.SEAT_AVAIL_FG;
            }

            int pad = 2;
            g2.setColor(bg);
            g2.fillRoundRect(pad, pad, w - pad * 2, h - pad * 2, 10, 10);

            g2.setStroke(isFocusOwner() ? SOLID_THICK : stroke);
            g2.setColor(isFocusOwner() ? ThemeTokens.TEXT_PRIMARY : border);
            g2.drawRoundRect(pad, pad, w - pad * 2, h - pad * 2, 10, 10);

            g2.setColor(fg);
            g2.setFont(ThemeTokens.FONT_MONO);
            FontMetrics fmId = g2.getFontMetrics();
            String id = seat.getSeatId();
            int idX = (w - fmId.stringWidth(id)) / 2;

            if (subTag.isEmpty()) {
                int idY = (h + fmId.getAscent() - fmId.getDescent()) / 2;
                g2.drawString(id, idX, idY);
            } else {
                int idY = h / 2 - 1;
                g2.drawString(id, idX, idY);

                g2.setFont(ThemeTokens.FONT_CAPTION.deriveFont(10f));
                FontMetrics fmSub = g2.getFontMetrics();
                int subX = (w - fmSub.stringWidth(subTag)) / 2;
                int subY = h - 7;
                g2.drawString(subTag, subX, subY);
            }
        } finally {
            g2.dispose();
        }
    }
}
