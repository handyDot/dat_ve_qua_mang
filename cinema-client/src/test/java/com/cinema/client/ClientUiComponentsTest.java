package com.cinema.client;

import com.cinema.client.controller.BookingController;
import com.cinema.client.network.ServerConnection;
import com.cinema.client.ui.components.QrCodeRenderer;
import com.cinema.client.ui.components.SeatButton;
import com.cinema.client.ui.components.WrapLayout;
import com.cinema.client.ui.theme.CinemaTheme;
import com.cinema.client.ui.theme.ThemeTokens;
import com.cinema.shared.enums.SeatStatus;
import com.cinema.shared.enums.SeatType;
import com.cinema.shared.model.Seat;
import org.junit.jupiter.api.Test;

import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientUiComponentsTest {

    @Test
    void shouldRenderQrCodeIconWithWhitePaddingAndRejectBlankInput() {
        assertNull(QrCodeRenderer.renderQrIcon("   ", 120));
        ImageIcon icon = QrCodeRenderer.renderQrIcon("CINEMA|TK-1|BK-1|ST-01|A1", 120);
        assertNotNull(icon);
        assertEquals(132, icon.getIconWidth());
        assertEquals(132, icon.getIconHeight());
    }

    @Test
    void shouldTrackSeatButtonInteractiveAndStateTransitions() {
        Seat avail = new Seat("A1", "ST-01", "A", 0, 0, SeatType.VIP,
                BigDecimal.valueOf(112500), SeatStatus.AVAILABLE, null, null);
        SeatButton btn = new SeatButton(avail, false);

        assertTrue(btn.isInteractive());
        assertFalse(btn.isLocalSelected());

        btn.setLocalSelected(true);
        assertTrue(btn.isLocalSelected());
        assertNotNull(ThemeTokens.FONT_MONO);

        Seat heldByOther = new Seat("A1", "ST-01", "A", 0, 0, SeatType.VIP,
                BigDecimal.valueOf(112500), SeatStatus.HOLDING, "CLI-OTHER", Instant.now().plusSeconds(300));
        btn.updateSeatState(heldByOther, false);

        assertFalse(btn.isInteractive());
        assertFalse(btn.isLocalSelected());
        assertFalse(btn.isMyHeldSeat());
    }

    @Test
    void shouldInstallFlatLafThemeAndStyleButtonsWithoutError() {
        CinemaTheme.install();
        JButton primary = new JButton("Primary");
        JButton secondary = new JButton("Secondary");
        JButton danger = new JButton("Danger");

        CinemaTheme.stylePrimaryButton(primary, 40);
        CinemaTheme.styleSecondaryButton(secondary, 36);
        CinemaTheme.styleDangerButton(danger, 36);

        assertEquals(40, primary.getPreferredSize().height);
        assertEquals(36, secondary.getPreferredSize().height);
        assertEquals(36, danger.getPreferredSize().height);

        int initialWidth = primary.getPreferredSize().width;
        primary.setText("Tiến hành thanh toán (2)");
        assertTrue(primary.getPreferredSize().width > initialWidth);
        assertEquals(40, primary.getPreferredSize().height);

        secondary.setText("Làm mới");
        danger.setText("Đăng xuất");
        assertTrue(secondary.getPreferredSize().width >= secondary.getFontMetrics(secondary.getFont()).stringWidth("Làm mới") + 24);
        assertTrue(danger.getPreferredSize().width >= danger.getFontMetrics(danger.getFont()).stringWidth("Đăng xuất") + 24);
    }

    @Test
    void shouldExpandPreferredHeightWhenWrapLayoutWrapsToSecondRow() {
        JPanel panel = new JPanel(new WrapLayout(FlowLayout.CENTER, 10, 6));
        for (int i = 0; i < 5; i++) {
            JLabel lbl = new JLabel("Item " + i);
            lbl.setPreferredSize(new Dimension(100, 22));
            panel.add(lbl);
        }

        panel.setSize(600, 50);
        int singleRowHeight = panel.getLayout().preferredLayoutSize(panel).height;

        panel.setSize(280, 50);
        int multiRowHeight = panel.getLayout().preferredLayoutSize(panel).height;

        assertTrue(multiRowHeight >= singleRowHeight + 22);
    }

    @Test
    void shouldNotTreatExpiredHoldAsMyHeldSeat() {
        ServerConnection stubConn = new ServerConnection() {
            @Override
            public String getClientId() {
                return "CLI-TEST01";
            }
        };
        try (BookingController controller = new BookingController(stubConn)) {
            Seat active = new Seat("A1", "ST-01", "A", 0, 0, SeatType.STANDARD,
                    BigDecimal.valueOf(90000), SeatStatus.HOLDING, "CLI-TEST01", Instant.now().plusSeconds(120));
            Seat expired = new Seat("A2", "ST-01", "A", 0, 1, SeatType.STANDARD,
                    BigDecimal.valueOf(90000), SeatStatus.HOLDING, "CLI-TEST01", Instant.now().minusSeconds(1));

            assertTrue(controller.isMyHeldSeat(active));
            assertFalse(controller.isMyHeldSeat(expired));
        }
    }
}
