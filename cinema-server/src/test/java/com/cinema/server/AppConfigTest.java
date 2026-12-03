package com.cinema.server;

import com.cinema.server.config.AppConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppConfigTest {

    @Test
    void shouldLoadDefaultApplicationProperties() {
        AppConfig config = new AppConfig();

        assertEquals(8888, config.getServerPort());
        assertEquals(300, config.getSeatHoldDurationSeconds());
        assertEquals("CinemaBookingDB", config.getDbName());
        assertTrue(config.getDbJdbcUrl().contains("databaseName=CinemaBookingDB"));
    }
}
