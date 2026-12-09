package com.cinema.client.ui.panels;

import com.cinema.client.config.ClientConfig;
import com.cinema.client.controller.BookingController;
import com.cinema.client.ui.components.StatusBadge;
import com.cinema.client.ui.theme.CinemaTheme;
import com.cinema.client.ui.theme.ThemeTokens;
import com.cinema.client.ui.theme.VectorIcons;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.model.User;
import com.cinema.shared.protocol.DiscoveryProtocol;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.function.Consumer;

/**
 * Màn hình Kết nối Server (UDP LAN Discovery / thủ công + TLS) và Xác thực (Đăng nhập / Đăng ký).
 * Tuân thủ đặc tả design-system/cinema-ticket-booking/pages/connect-and-auth.md.
 */
public class ConnectAndAuthPanel extends JPanel {

    public interface AuthCallbacks {
        BookingController connect(String host, int port, boolean useTls) throws CinemaException;

        BookingController getCurrentController();

        void onAuthenticated(User user);
    }

    private final ClientConfig clientConfig;
    private final AuthCallbacks callbacks;

    private final StatusBadge networkBadge;
    private final JComboBox<DiscoveryProtocol.DiscoveredServer> lanComboBox = new JComboBox<>();
    private final JButton scanLanButton = new JButton("Quét LAN (UDP)");
    private final JTextField hostField = new JTextField();
    private final JTextField portField = new JTextField();
    private final JCheckBox tlsCheckBox = new JCheckBox("Mã hóa TLS");
    private final JButton connectButton = new JButton("Kết nối Server");
    private final JLabel connectionErrorLabel = createErrorLabel();

    private final JTabbedPane authTabs = new JTabbedPane();
    private final JLabel authBannerLabel = new JLabel();

    // Login form
    private final JTextField loginEmailField = new JTextField();
    private final JLabel loginEmailError = createErrorLabel();
    private final JPasswordField loginPasswordField = new JPasswordField();
    private final JLabel loginPasswordError = createErrorLabel();
    private final JButton loginButton = new JButton("Đăng nhập");
    private final JButton fillDemoButton = new JButton("Điền tài khoản demo");

    // Register form
    private final JTextField regNameField = new JTextField();
    private final JLabel regNameError = createErrorLabel();
    private final JTextField regEmailField = new JTextField();
    private final JLabel regEmailError = createErrorLabel();
    private final JTextField regPhoneField = new JTextField();
    private final JLabel regPhoneError = createErrorLabel();
    private final JPasswordField regPasswordField = new JPasswordField();
    private final JLabel regPasswordError = createErrorLabel();
    private final JButton registerButton = new JButton("Tạo tài khoản & Đăng nhập");

    private boolean connected = false;

    public ConnectAndAuthPanel(ClientConfig clientConfig, AuthCallbacks callbacks) {
        this.clientConfig = clientConfig;
        this.callbacks = callbacks;

        setLayout(new BorderLayout());
        setBackground(ThemeTokens.BG_CANVAS);

        this.networkBadge = new StatusBadge(
                "Chưa kết nối",
                VectorIcons.dot(ThemeTokens.TEXT_MUTED, 10),
                ThemeTokens.BG_ELEVATED,
                ThemeTokens.BORDER_SUBTLE,
                ThemeTokens.TEXT_SECONDARY
        );

        JPanel card = buildCard();
        JPanel wrapper = new JPanel(new GridBagLayout());
        wrapper.setBackground(ThemeTokens.BG_CANVAS);
        wrapper.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        wrapper.add(card);

        JScrollPane scrollPane = new JScrollPane(wrapper);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        add(scrollPane, BorderLayout.CENTER);

        initInitialValues();
        wireActions();
        setAuthEnabled(false);
    }

    private JPanel buildCard() {
        JPanel card = new JPanel() {
            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                return new Dimension(490, d.height);
            }
        };
        card.setBackground(ThemeTokens.BG_SURFACE);
        card.setBorder(CinemaTheme.createCardBorder(24));
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setMaximumSize(new Dimension(500, Integer.MAX_VALUE));

        // 1. Brand header
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel title = new JLabel("Cinema Booking", VectorIcons.filmTicket(ThemeTokens.ACCENT_GOLD_TEXT, 24), JLabel.LEFT);
        title.setFont(ThemeTokens.FONT_DISPLAY);
        title.setForeground(ThemeTokens.TEXT_PRIMARY);
        title.setIconTextGap(10);

        JPanel badgeWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 4));
        badgeWrap.setOpaque(false);
        badgeWrap.add(networkBadge);

        header.add(title, BorderLayout.WEST);
        header.add(badgeWrap, BorderLayout.EAST);

        JLabel subtitle = new JLabel("Đặt vé xem phim qua mạng • TLSv1.3 & UDP LAN Discovery");
        subtitle.setFont(ThemeTokens.FONT_CAPTION);
        subtitle.setForeground(ThemeTokens.TEXT_MUTED);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        card.add(header);
        card.add(Box.createVerticalStrut(4));
        card.add(subtitle);
        card.add(Box.createVerticalStrut(16));

        // 2. Connection section
        card.add(buildConnectionSection());
        card.add(Box.createVerticalStrut(14));

        JSeparator sep = new JSeparator();
        sep.setForeground(ThemeTokens.BORDER_SUBTLE);
        sep.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(sep);
        card.add(Box.createVerticalStrut(12));

        // 3. Banner lỗi/trạng thái xác thực
        authBannerLabel.setFont(ThemeTokens.FONT_CAPTION);
        authBannerLabel.setVisible(false);
        authBannerLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        authBannerLabel.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        authBannerLabel.setOpaque(true);
        card.add(authBannerLabel);
        card.add(Box.createVerticalStrut(6));

        // 4. Tabs Đăng nhập / Đăng ký
        authTabs.addTab("Đăng nhập", buildLoginTab());
        authTabs.addTab("Đăng ký mới", buildRegisterTab());
        authTabs.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(authTabs);

        return card;
    }

    private JPanel buildConnectionSection() {
        JPanel section = new JPanel();
        section.setLayout(new BoxLayout(section, BoxLayout.Y_AXIS));
        section.setOpaque(false);
        section.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel secTitle = new JLabel("1. Kết nối tới Cinema Server");
        secTitle.setFont(ThemeTokens.FONT_H3);
        secTitle.setForeground(ThemeTokens.TEXT_PRIMARY);
        secTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        section.add(secTitle);
        section.add(Box.createVerticalStrut(8));

        // Hàng quét UDP LAN
        JPanel lanRow = new JPanel(new BorderLayout(8, 0));
        lanRow.setOpaque(false);
        lanRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        lanRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));

        lanComboBox.setPreferredSize(new Dimension(260, 36));
        CinemaTheme.styleSecondaryButton(scanLanButton, 36);
        scanLanButton.setIcon(VectorIcons.wifi(ThemeTokens.STATUS_INFO, 15));

        lanRow.add(lanComboBox, BorderLayout.CENTER);
        lanRow.add(scanLanButton, BorderLayout.EAST);
        section.add(lanRow);
        section.add(Box.createVerticalStrut(8));

        // Hàng Host / Port / TLS
        JPanel manualRow = new JPanel(new GridBagLayout());
        manualRow.setOpaque(false);
        manualRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(0, 0, 0, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        CinemaTheme.styleInput(hostField);
        CinemaTheme.setPlaceholder(hostField, "IP / Hostname");
        hostField.setFont(ThemeTokens.FONT_MONO);
        gbc.gridx = 0;
        gbc.weightx = 0.55;
        manualRow.add(hostField, gbc);

        CinemaTheme.styleInput(portField);
        CinemaTheme.setPlaceholder(portField, "Port");
        portField.setFont(ThemeTokens.FONT_MONO);
        gbc.gridx = 1;
        gbc.weightx = 0.22;
        manualRow.add(portField, gbc);

        tlsCheckBox.setOpaque(false);
        tlsCheckBox.setForeground(ThemeTokens.TEXT_SECONDARY);
        tlsCheckBox.setFont(ThemeTokens.FONT_CAPTION);
        gbc.gridx = 2;
        gbc.weightx = 0.23;
        gbc.insets = new Insets(0, 0, 0, 0);
        manualRow.add(tlsCheckBox, gbc);

        section.add(manualRow);
        section.add(Box.createVerticalStrut(8));

        CinemaTheme.stylePrimaryButton(connectButton, 38);
        connectButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        connectButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        section.add(connectButton);
        section.add(Box.createVerticalStrut(4));
        section.add(connectionErrorLabel);

        return section;
    }

    private JPanel buildLoginTab() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(ThemeTokens.BG_SURFACE);
        panel.setBorder(BorderFactory.createEmptyBorder(14, 4, 4, 4));

        panel.add(createFieldLabel("Email"));
        panel.add(Box.createVerticalStrut(4));
        CinemaTheme.styleInput(loginEmailField);
        CinemaTheme.setPlaceholder(loginEmailField, "demo1@cinema.vn");
        loginEmailField.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(loginEmailField);
        panel.add(loginEmailError);
        panel.add(Box.createVerticalStrut(8));

        panel.add(createFieldLabel("Mật khẩu"));
        panel.add(Box.createVerticalStrut(4));
        panel.add(createPasswordRow(loginPasswordField, "Nhập mật khẩu"));
        panel.add(loginPasswordError);
        panel.add(Box.createVerticalStrut(12));

        CinemaTheme.stylePrimaryButton(loginButton, 42);
        loginButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        loginButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        panel.add(loginButton);
        panel.add(Box.createVerticalStrut(8));

        JPanel hintRow = new JPanel(new BorderLayout());
        hintRow.setOpaque(false);
        hintRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel demoHint = new JLabel("Tài khoản mẫu (seed SQL): demo1@cinema.vn / Demo@123");
        demoHint.setFont(ThemeTokens.FONT_CAPTION);
        demoHint.setForeground(ThemeTokens.TEXT_MUTED);
        CinemaTheme.styleSecondaryButton(fillDemoButton, 28);
        fillDemoButton.setFont(ThemeTokens.FONT_CAPTION);
        hintRow.add(demoHint, BorderLayout.WEST);
        hintRow.add(fillDemoButton, BorderLayout.EAST);
        panel.add(hintRow);

        return panel;
    }

    private JPanel buildRegisterTab() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(ThemeTokens.BG_SURFACE);
        panel.setBorder(BorderFactory.createEmptyBorder(14, 4, 4, 4));

        panel.add(createFieldLabel("Họ và tên"));
        panel.add(Box.createVerticalStrut(4));
        CinemaTheme.styleInput(regNameField);
        CinemaTheme.setPlaceholder(regNameField, "Nguyễn Văn A");
        regNameField.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(regNameField);
        panel.add(regNameError);
        panel.add(Box.createVerticalStrut(6));

        panel.add(createFieldLabel("Email"));
        panel.add(Box.createVerticalStrut(4));
        CinemaTheme.styleInput(regEmailField);
        CinemaTheme.setPlaceholder(regEmailField, "khachhang@example.com");
        regEmailField.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(regEmailField);
        panel.add(regEmailError);
        panel.add(Box.createVerticalStrut(6));

        panel.add(createFieldLabel("Số điện thoại"));
        panel.add(Box.createVerticalStrut(4));
        CinemaTheme.styleInput(regPhoneField);
        CinemaTheme.setPlaceholder(regPhoneField, "0901234567");
        regPhoneField.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(regPhoneField);
        panel.add(regPhoneError);
        panel.add(Box.createVerticalStrut(6));

        panel.add(createFieldLabel("Mật khẩu (>= 6 ký tự)"));
        panel.add(Box.createVerticalStrut(4));
        panel.add(createPasswordRow(regPasswordField, "Tối thiểu 6 ký tự"));
        panel.add(regPasswordError);
        panel.add(Box.createVerticalStrut(12));

        CinemaTheme.stylePrimaryButton(registerButton, 42);
        registerButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        registerButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        panel.add(registerButton);

        return panel;
    }

    private JPanel createPasswordRow(JPasswordField field, String placeholder) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));

        CinemaTheme.styleInput(field);
        CinemaTheme.setPlaceholder(field, placeholder);
        char defaultEcho = field.getEchoChar();

        JToggleButton eyeBtn = new JToggleButton(VectorIcons.eye(ThemeTokens.TEXT_SECONDARY, 16, false));
        eyeBtn.setPreferredSize(new Dimension(40, 38));
        eyeBtn.setBackground(ThemeTokens.BG_ELEVATED);
        eyeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        eyeBtn.setToolTipText("Hiện / ẩn mật khẩu");
        eyeBtn.addActionListener(e -> {
            boolean show = eyeBtn.isSelected();
            field.setEchoChar(show ? (char) 0 : defaultEcho);
            eyeBtn.setIcon(VectorIcons.eye(ThemeTokens.TEXT_SECONDARY, 16, show));
        });

        row.add(field, BorderLayout.CENTER);
        row.add(eyeBtn, BorderLayout.EAST);
        return row;
    }

    private void initInitialValues() {
        hostField.setText(clientConfig.getServerHost());
        portField.setText(String.valueOf(clientConfig.getServerPort()));
        tlsCheckBox.setSelected(clientConfig.isTlsEnabled());
    }

    private void wireActions() {
        scanLanButton.addActionListener(e -> triggerLanScan());

        lanComboBox.addActionListener(e -> {
            Object selected = lanComboBox.getSelectedItem();
            if (selected instanceof DiscoveryProtocol.DiscoveredServer srv) {
                hostField.setText(srv.host());
                portField.setText(String.valueOf(srv.tcpPort()));
                tlsCheckBox.setSelected(srv.tlsEnabled());
            }
        });

        connectButton.addActionListener(e -> performConnect());
        loginButton.addActionListener(e -> performLogin());
        registerButton.addActionListener(e -> performRegister());
        loginPasswordField.addActionListener(e -> performLogin());
        regPasswordField.addActionListener(e -> performRegister());

        fillDemoButton.addActionListener(e -> {
            loginEmailField.setText("demo1@cinema.vn");
            loginPasswordField.setText("Demo@123");
            clearFieldError(loginEmailField, loginEmailError);
            clearFieldError(loginPasswordField, loginPasswordError);
        });
    }

    public void triggerLanScan() {
        if (!clientConfig.isDiscoveryEnabled()) {
            return;
        }
        scanLanButton.setEnabled(false);
        scanLanButton.setText("Đang quét...");
        clearErrorLabel(connectionErrorLabel);

        new SwingWorker<List<DiscoveryProtocol.DiscoveredServer>, Void>() {
            @Override
            protected List<DiscoveryProtocol.DiscoveredServer> doInBackground() throws Exception {
                return BookingController.discoverLanServers(
                        clientConfig.getDiscoveryUdpPort(),
                        clientConfig.getDiscoveryTimeoutMs(),
                        clientConfig.isDiscoveryIncludeLoopback());
            }

            @Override
            protected void done() {
                scanLanButton.setEnabled(true);
                scanLanButton.setText("Quét LAN (UDP)");
                try {
                    List<DiscoveryProtocol.DiscoveredServer> servers = get();
                    DefaultComboBoxModel<DiscoveryProtocol.DiscoveredServer> model = new DefaultComboBoxModel<>();
                    for (DiscoveryProtocol.DiscoveredServer s : servers) {
                        model.addElement(s);
                    }
                    lanComboBox.setModel(model);
                    if (!servers.isEmpty()) {
                        DiscoveryProtocol.DiscoveredServer first = servers.get(0);
                        lanComboBox.setSelectedIndex(0);
                        hostField.setText(first.host());
                        portField.setText(String.valueOf(first.tcpPort()));
                        tlsCheckBox.setSelected(first.tlsEnabled());
                    } else {
                        showErrorLabel(connectionErrorLabel,
                                "Không thấy Server phản hồi UDP " + clientConfig.getDiscoveryUdpPort()
                                        + ". Bạn có thể nhập IP/Port trực tiếp.");
                    }
                } catch (Exception ex) {
                    showErrorLabel(connectionErrorLabel, "Lỗi quét UDP: " + unwrapMessage(ex));
                }
            }
        }.execute();
    }

    private void performConnect() {
        clearErrorLabel(connectionErrorLabel);
        String host = hostField.getText().trim();
        int port;
        if (host.isEmpty()) {
            showErrorLabel(connectionErrorLabel, "Vui lòng nhập IP hoặc hostname của Server.");
            hostField.requestFocusInWindow();
            return;
        }
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            showErrorLabel(connectionErrorLabel, "Cổng TCP không hợp lệ (1 - 65535).");
            portField.requestFocusInWindow();
            return;
        }

        boolean useTls = tlsCheckBox.isSelected();
        connectButton.setEnabled(false);
        connectButton.setText("Đang kết nối...");

        new SwingWorker<BookingController, Void>() {
            @Override
            protected BookingController doInBackground() throws Exception {
                return callbacks.connect(host, port, useTls);
            }

            @Override
            protected void done() {
                connectButton.setEnabled(true);
                try {
                    BookingController ctrl = get();
                    markConnected(ctrl);
                    loginEmailField.requestFocusInWindow();
                } catch (Exception ex) {
                    connectButton.setText("Kết nối Server");
                    setConnectedVisual(false, null, useTls);
                    showErrorLabel(connectionErrorLabel, unwrapMessage(ex));
                }
            }
        }.execute();
    }

    public void markConnected(BookingController ctrl) {
        this.connected = true;
        setAuthEnabled(true);
        connectButton.setText("Kết nối lại Server");
        setConnectedVisual(true, ctrl.getClientId(), ctrl.isTlsEnabled());
    }

    public void resetToDisconnected(String bannerMessage) {
        this.connected = false;
        setAuthEnabled(false);
        setConnectedVisual(false, null, tlsCheckBox.isSelected());
        if (bannerMessage != null && !bannerMessage.isBlank()) {
            showAuthBanner(bannerMessage, true);
        }
    }

    private void performLogin() {
        clearAllAuthErrors();
        if (!connected || callbacks.getCurrentController() == null) {
            showAuthBanner("Vui lòng kết nối tới Server trước khi đăng nhập.", true);
            return;
        }

        String email = loginEmailField.getText().trim();
        String password = new String(loginPasswordField.getPassword());
        boolean valid = true;
        if (email.isEmpty() || !email.contains("@")) {
            setFieldError(loginEmailField, loginEmailError, "Vui lòng nhập địa chỉ email hợp lệ.");
            valid = false;
        }
        if (password.isEmpty()) {
            setFieldError(loginPasswordField, loginPasswordError, "Vui lòng nhập mật khẩu.");
            valid = false;
        }
        if (!valid) {
            return;
        }

        loginButton.setEnabled(false);
        loginButton.setText("Đang đăng nhập...");

        new SwingWorker<User, Void>() {
            @Override
            protected User doInBackground() throws Exception {
                return callbacks.getCurrentController().login(email, password);
            }

            @Override
            protected void done() {
                loginButton.setEnabled(true);
                loginButton.setText("Đăng nhập");
                try {
                    User user = get();
                    loginPasswordField.setText("");
                    callbacks.onAuthenticated(user);
                } catch (Exception ex) {
                    showAuthBanner(unwrapMessage(ex), true);
                    loginPasswordField.requestFocusInWindow();
                }
            }
        }.execute();
    }

    private void performRegister() {
        clearAllAuthErrors();
        if (!connected || callbacks.getCurrentController() == null) {
            showAuthBanner("Vui lòng kết nối tới Server trước khi đăng ký.", true);
            return;
        }

        String name = regNameField.getText().trim();
        String email = regEmailField.getText().trim();
        String phone = regPhoneField.getText().trim();
        String password = new String(regPasswordField.getPassword());

        boolean valid = true;
        if (name.isEmpty()) {
            setFieldError(regNameField, regNameError, "Họ tên không được để trống.");
            valid = false;
        }
        if (email.isEmpty() || !email.contains("@")) {
            setFieldError(regEmailField, regEmailError, "Email không đúng định dạng.");
            valid = false;
        }
        if (phone.length() < 8) {
            setFieldError(regPhoneField, regPhoneError, "Vui lòng nhập số điện thoại hợp lệ.");
            valid = false;
        }
        if (password.length() < 6) {
            setFieldError(regPasswordField, regPasswordError, "Mật khẩu phải có ít nhất 6 ký tự.");
            valid = false;
        }
        if (!valid) {
            return;
        }

        registerButton.setEnabled(false);
        registerButton.setText("Đang tạo tài khoản...");

        new SwingWorker<User, Void>() {
            @Override
            protected User doInBackground() throws Exception {
                return callbacks.getCurrentController().register(name, email, phone, password);
            }

            @Override
            protected void done() {
                registerButton.setEnabled(true);
                registerButton.setText("Tạo tài khoản & Đăng nhập");
                try {
                    User user = get();
                    regPasswordField.setText("");
                    callbacks.onAuthenticated(user);
                } catch (Exception ex) {
                    showAuthBanner(unwrapMessage(ex), true);
                }
            }
        }.execute();
    }

    private void setAuthEnabled(boolean enabled) {
        authTabs.setEnabled(enabled);
        loginEmailField.setEnabled(enabled);
        loginPasswordField.setEnabled(enabled);
        loginButton.setEnabled(enabled);
        fillDemoButton.setEnabled(enabled);
        regNameField.setEnabled(enabled);
        regEmailField.setEnabled(enabled);
        regPhoneField.setEnabled(enabled);
        regPasswordField.setEnabled(enabled);
        registerButton.setEnabled(enabled);
        if (!enabled) {
            showAuthBanner("Kết nối tới Server ở bước 1 để mở khóa đăng nhập / đăng ký.", false);
        } else {
            authBannerLabel.setVisible(false);
        }
    }

    private void setConnectedVisual(boolean isConnected, String clientId, boolean tls) {
        if (isConnected) {
            String label = (tls ? "ONLINE • TLS • " : "ONLINE • TCP • ") + clientId;
            networkBadge.updateState(
                    label,
                    VectorIcons.lock(ThemeTokens.STATUS_ONLINE, 12),
                    ThemeTokens.STATUS_ONLINE_BG,
                    ThemeTokens.STATUS_ONLINE,
                    ThemeTokens.SEAT_AVAIL_FG
            );
        } else {
            networkBadge.updateState(
                    "Chưa kết nối",
                    VectorIcons.dot(ThemeTokens.TEXT_MUTED, 10),
                    ThemeTokens.BG_ELEVATED,
                    ThemeTokens.BORDER_SUBTLE,
                    ThemeTokens.TEXT_SECONDARY
            );
        }
    }

    private void clearAllAuthErrors() {
        authBannerLabel.setVisible(false);
        clearFieldError(loginEmailField, loginEmailError);
        clearFieldError(loginPasswordField, loginPasswordError);
        clearFieldError(regNameField, regNameError);
        clearFieldError(regEmailField, regEmailError);
        clearFieldError(regPhoneField, regPhoneError);
        clearFieldError(regPasswordField, regPasswordError);
    }

    private void showAuthBanner(String message, boolean isError) {
        authBannerLabel.setText(message);
        authBannerLabel.setIcon(isError
                ? VectorIcons.alert(ThemeTokens.STATUS_DANGER, 14)
                : VectorIcons.dot(ThemeTokens.STATUS_INFO, 10));
        authBannerLabel.setBackground(isError ? ThemeTokens.STATUS_DANGER_BG : ThemeTokens.STATUS_INFO_BG);
        authBannerLabel.setForeground(isError ? new Color(0xFC, 0xA5, 0xA5) : ThemeTokens.TEXT_SECONDARY);
        authBannerLabel.setVisible(true);
    }

    private static JLabel createFieldLabel(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(ThemeTokens.FONT_CAPTION);
        lbl.setForeground(ThemeTokens.TEXT_SECONDARY);
        lbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        return lbl;
    }

    private static JLabel createErrorLabel() {
        JLabel lbl = new JLabel(" ");
        lbl.setFont(ThemeTokens.FONT_CAPTION.deriveFont(11.5f));
        lbl.setForeground(ThemeTokens.STATUS_DANGER);
        lbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        lbl.setVisible(false);
        return lbl;
    }

    private static void setFieldError(JTextField field, JLabel errorLabel, String message) {
        field.putClientProperty(FlatClientProperties.OUTLINE, FlatClientProperties.OUTLINE_ERROR);
        showErrorLabel(errorLabel, message);
    }

    private static void clearFieldError(JTextField field, JLabel errorLabel) {
        field.putClientProperty(FlatClientProperties.OUTLINE, null);
        clearErrorLabel(errorLabel);
    }

    private static void showErrorLabel(JLabel lbl, String message) {
        lbl.setText(message);
        lbl.setVisible(true);
    }

    private static void clearErrorLabel(JLabel lbl) {
        lbl.setText(" ");
        lbl.setVisible(false);
    }

    private static String unwrapMessage(Throwable ex) {
        Throwable cur = ex;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getMessage() != null ? cur.getMessage() : cur.getClass().getSimpleName();
    }
}
