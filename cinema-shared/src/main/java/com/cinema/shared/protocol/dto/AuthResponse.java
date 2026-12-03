package com.cinema.shared.protocol.dto;

import com.cinema.shared.model.User;

import java.io.Serial;
import java.io.Serializable;

/**
 * Phản hồi khi đăng nhập hoặc đăng ký thành công.
 */
public class AuthResponse implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private User user;
    private String sessionClientId;

    public AuthResponse() {
    }

    public AuthResponse(User user, String sessionClientId) {
        this.user = user;
        this.sessionClientId = sessionClientId;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public String getSessionClientId() {
        return sessionClientId;
    }

    public void setSessionClientId(String sessionClientId) {
        this.sessionClientId = sessionClientId;
    }
}
