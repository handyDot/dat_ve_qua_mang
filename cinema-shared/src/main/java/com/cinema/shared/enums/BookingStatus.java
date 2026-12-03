package com.cinema.shared.enums;

/**
 * Trạng thái vòng đời của một đơn đặt vé.
 */
public enum BookingStatus {
    PENDING_PAYMENT,
    PAID,
    CANCELLED,
    EXPIRED,
    FAILED
}
