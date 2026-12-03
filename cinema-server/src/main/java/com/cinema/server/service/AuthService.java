package com.cinema.server.service;

import com.cinema.server.repository.UserRepository;
import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.exception.AuthException;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.exception.InvalidBookingException;
import com.cinema.shared.model.User;
import com.cinema.shared.protocol.dto.LoginRequest;
import com.cinema.shared.protocol.dto.RegisterRequest;

import java.sql.SQLException;
import java.util.Optional;

/**
 * Xử lý nghiệp vụ đăng ký và đăng nhập tài khoản khách hàng.
 */
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;

    public AuthService(UserRepository userRepository, PasswordHasher passwordHasher) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
    }

    public User register(RegisterRequest req) throws CinemaException {
        if (req == null || isBlank(req.getFullName()) || isBlank(req.getEmail())
                || isBlank(req.getPhone()) || isBlank(req.getPassword())) {
            throw new InvalidBookingException("Vui lòng nhập đầy đủ họ tên, email, số điện thoại và mật khẩu");
        }
        String email = req.getEmail().trim().toLowerCase();
        if (!email.contains("@")) {
            throw new InvalidBookingException("Địa chỉ email không hợp lệ");
        }
        if (req.getPassword().length() < 6) {
            throw new InvalidBookingException("Mật khẩu phải có ít nhất 6 ký tự");
        }

        try {
            Optional<UserRepository.UserRecord> existing = userRepository.findByEmail(email);
            String hashed = passwordHasher.hash(req.getPassword());

            if (existing.isPresent()) {
                UserRepository.UserRecord record = existing.get();
                // Nếu email này trước đây từng đặt vé dạng khách vãng lai chưa có mật khẩu -> nâng cấp thành tài khoản
                if (record.passwordHash() == null || record.passwordHash().isBlank()) {
                    return userRepository.activateGuestAccount(
                            record.user().getId(), req.getFullName(), req.getPhone(), hashed);
                }
                throw new AuthException(ErrorCode.EMAIL_ALREADY_EXISTS,
                        "Email '" + email + "' đã được đăng ký trước đó");
            }

            return userRepository.createUser(req.getFullName(), email, req.getPhone(), hashed, "CUSTOMER");
        } catch (SQLException e) {
            throw new CinemaException(ErrorCode.SERVER_ERROR, "Lỗi CSDL khi đăng ký tài khoản", e);
        }
    }

    public User login(LoginRequest req) throws CinemaException {
        if (req == null || isBlank(req.getEmail()) || isBlank(req.getPassword())) {
            throw new InvalidBookingException("Email và mật khẩu không được để trống");
        }
        String email = req.getEmail().trim().toLowerCase();
        try {
            UserRepository.UserRecord record = userRepository.findByEmail(email)
                    .orElseThrow(() -> new AuthException(ErrorCode.AUTH_FAILED,
                            "Email hoặc mật khẩu không chính xác"));

            if (record.passwordHash() == null || !passwordHasher.verify(req.getPassword(), record.passwordHash())) {
                throw new AuthException(ErrorCode.AUTH_FAILED, "Email hoặc mật khẩu không chính xác");
            }
            return record.user();
        } catch (SQLException e) {
            throw new CinemaException(ErrorCode.SERVER_ERROR, "Lỗi CSDL khi đăng nhập", e);
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
