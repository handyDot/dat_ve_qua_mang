package com.cinema.shared;

import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.enums.MessageType;
import com.cinema.shared.enums.SeatStatus;
import com.cinema.shared.enums.SeatType;
import com.cinema.shared.model.Seat;
import com.cinema.shared.protocol.Message;
import com.cinema.shared.protocol.SerializationFilter;
import com.cinema.shared.protocol.dto.HoldSeatRequest;
import com.cinema.shared.protocol.dto.HoldSeatResponse;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InvalidClassException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.PriorityQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageSerializationTest {

    @Test
    void shouldSerializeAndDeserializeHoldSeatMessage() throws Exception {
        HoldSeatRequest requestDto = new HoldSeatRequest("ST-01", List.of("B4", "B5"));
        Message request = Message.request(MessageType.HOLD_SEATS, "CLIENT-1", requestDto);

        Message restoredRequest = roundTrip(request);
        assertEquals(MessageType.HOLD_SEATS, restoredRequest.getType());
        assertEquals("CLIENT-1", restoredRequest.getSenderId());
        assertTrue(restoredRequest.isSuccess());

        HoldSeatRequest restoredDto = restoredRequest.getPayloadAs(HoldSeatRequest.class);
        assertNotNull(restoredDto);
        assertEquals("ST-01", restoredDto.getShowtimeId());
        assertEquals(List.of("B4", "B5"), restoredDto.getSeatIds());
    }

    @Test
    void shouldSerializeAndDeserializeHoldSeatResponseAndError() throws Exception {
        Seat seat = new Seat("B4", "ST-01", "B", 1, 3, SeatType.VIP,
                BigDecimal.valueOf(100000), SeatStatus.HOLDING, "CLIENT-1", Instant.now().plusSeconds(300));
        HoldSeatResponse responseDto = new HoldSeatResponse(
                "ST-01", List.of(seat), seat.getHoldExpiresAt(), BigDecimal.valueOf(100000));
        Message okMsg = Message.ok("REQ-1", MessageType.HOLD_SEATS, responseDto);

        Message restoredOk = roundTrip(okMsg);
        HoldSeatResponse restoredRes = restoredOk.getPayloadAs(HoldSeatResponse.class);
        assertEquals(1, restoredRes.getHeldSeats().size());
        assertEquals(SeatStatus.HOLDING, restoredRes.getHeldSeats().get(0).getStatus());

        Message errMsg = Message.error("REQ-2", MessageType.HOLD_SEATS,
                ErrorCode.TICKET_SOLD_OUT, "Ghế B4 đã có người đặt", List.of("B4"));
        Message restoredErr = roundTrip(errMsg);
        assertFalse(restoredErr.isSuccess());
        assertEquals(ErrorCode.TICKET_SOLD_OUT, restoredErr.getErrorCode());
        assertEquals(List.of("B4"), restoredErr.getErrorSeatIds());
    }

    @Test
    void shouldRejectUntrustedClassesWhenUsingProtocolFilter() throws Exception {
        PriorityQueue<String> untrusted = new PriorityQueue<>();
        untrusted.add("payload");

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(untrusted);
        }

        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
            ois.setObjectInputFilter(SerializationFilter.createProtocolFilter());
            assertThrows(InvalidClassException.class, ois::readObject);
        }
    }

    private Message roundTrip(Message original) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(original);
        }
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
            ois.setObjectInputFilter(SerializationFilter.createProtocolFilter());
            return (Message) ois.readObject();
        }
    }
}
