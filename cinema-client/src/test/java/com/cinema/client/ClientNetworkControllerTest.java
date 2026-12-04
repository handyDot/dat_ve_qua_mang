package com.cinema.client;

import com.cinema.client.controller.BookingController;
import com.cinema.client.controller.ClientEventListener;
import com.cinema.client.network.ServerConnection;
import com.cinema.shared.enums.ErrorCode;
import com.cinema.shared.enums.MessageType;
import com.cinema.shared.enums.SeatStatus;
import com.cinema.shared.enums.SeatType;
import com.cinema.shared.exception.AuthException;
import com.cinema.shared.exception.NetworkTimeoutException;
import com.cinema.shared.exception.TicketSoldOutException;
import com.cinema.shared.model.Movie;
import com.cinema.shared.model.Seat;
import com.cinema.shared.model.User;
import com.cinema.shared.protocol.Message;
import com.cinema.shared.protocol.dto.AuthResponse;
import com.cinema.shared.protocol.dto.HoldSeatRequest;
import com.cinema.shared.protocol.dto.HoldSeatResponse;
import com.cinema.shared.protocol.dto.LoginRequest;
import com.cinema.shared.protocol.dto.SeatUpdateEvent;
import com.cinema.shared.protocol.dto.WelcomeEvent;
import org.junit.jupiter.api.Test;

import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientNetworkControllerTest {

    @Test
    void shouldConnectReceiveWelcomeHandleRequestsPushAndTranslateExceptions() throws Exception {
        try (ServerSocket mockServer = new ServerSocket(0)) {
            Thread serverThread = new Thread(() -> {
                try (Socket client = mockServer.accept()) {
                    ObjectOutputStream oos = new ObjectOutputStream(client.getOutputStream());
                    oos.flush();
                    ObjectInputStream ois = new ObjectInputStream(client.getInputStream());

                    // 1. Gửi WELCOME ngay khi kết nối
                    oos.writeObject(Message.push(MessageType.WELCOME, new WelcomeEvent("CLI-CLIENT01", 300)));
                    oos.flush();

                    while (true) {
                        Message req = (Message) ois.readObject();
                        if (req.getType() == MessageType.DISCONNECT) {
                            break;
                        }
                        switch (req.getType()) {
                            case LOGIN -> {
                                LoginRequest login = req.getPayloadAs(LoginRequest.class);
                                if ("ok@example.com".equals(login.getEmail())) {
                                    User u = new User("USR-1", "Nguyen A", "ok@example.com", "0901234567");
                                    oos.reset();
                                    oos.writeObject(Message.ok(req.getRequestId(), MessageType.LOGIN,
                                            new AuthResponse(u, "CLI-CLIENT01")));
                                } else {
                                    oos.reset();
                                    oos.writeObject(Message.error(req.getRequestId(), MessageType.LOGIN,
                                            ErrorCode.AUTH_FAILED, "Sai mật khẩu"));
                                }
                                oos.flush();
                            }
                            case GET_MOVIES -> {
                                oos.reset();
                                oos.writeObject(Message.ok(req.getRequestId(), MessageType.GET_MOVIES,
                                        List.of(new Movie("MOV-01", "Dune 2", "Sci-Fi", 166, "T13", null, "Desc"))));
                                oos.flush();
                            }
                            case HOLD_SEATS -> {
                                HoldSeatRequest holdReq = req.getPayloadAs(HoldSeatRequest.class);
                                if (holdReq.getSeatIds().contains("B5")) {
                                    oos.reset();
                                    oos.writeObject(Message.error(req.getRequestId(), MessageType.HOLD_SEATS,
                                            ErrorCode.TICKET_SOLD_OUT, "Ghế B5 đã bán", List.of("B5")));
                                    oos.flush();
                                } else {
                                    Seat held = new Seat("A1", "ST-01", "A", 0, 0, SeatType.STANDARD,
                                            BigDecimal.valueOf(90000), SeatStatus.HOLDING,
                                            "CLI-CLIENT01", Instant.now().plusSeconds(300));
                                    oos.reset();
                                    oos.writeObject(Message.ok(req.getRequestId(), MessageType.HOLD_SEATS,
                                            new HoldSeatResponse("ST-01", List.of(held),
                                                    held.getHoldExpiresAt(), BigDecimal.valueOf(90000))));
                                    oos.flush();

                                    // Đẩy thêm một gói SEAT_UPDATED push
                                    Seat pushedSeat = new Seat("A2", "ST-01", "A", 0, 1, SeatType.STANDARD,
                                            BigDecimal.valueOf(90000), SeatStatus.BOOKED, null, null);
                                    oos.reset();
                                    oos.writeObject(Message.push(MessageType.SEAT_UPDATED,
                                            new SeatUpdateEvent("ST-01", List.of(pushedSeat))));
                                    oos.flush();
                                }
                            }
                            default -> {
                                // Không phản hồi PING để test timeout trên một case riêng nếu cần
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }, "mock-cinema-server");
            serverThread.setDaemon(true);
            serverThread.start();

            BlockingQueue<SeatUpdateEvent> pushQueue = new LinkedBlockingQueue<>();
            try (BookingController controller = new BookingController()) {
                controller.addListener(new ClientEventListener() {
                    @Override
                    public void onSeatsUpdated(SeatUpdateEvent event) {
                        pushQueue.offer(event);
                    }
                });

                controller.connect("127.0.0.1", mockServer.getLocalPort());
                assertTrue(controller.isConnected());
                assertEquals("CLI-CLIENT01", controller.getClientId());

                // Sai mật khẩu -> AuthException
                assertThrows(AuthException.class, () -> controller.login("bad@example.com", "123456"));

                // Đúng mật khẩu -> User
                User user = controller.login("ok@example.com", "123456");
                assertEquals("Nguyen A", user.getFullName());

                // Lấy danh sách phim
                List<Movie> movies = controller.getMovies();
                assertEquals(1, movies.size());

                // Giữ ghế đã bán -> TicketSoldOutException
                TicketSoldOutException soldOut = assertThrows(TicketSoldOutException.class,
                        () -> controller.holdSeats("ST-01", List.of("B5")));
                assertEquals(List.of("B5"), soldOut.getAffectedSeatIds());

                // Giữ ghế hợp lệ -> nhận diện isMyHeldSeat & nhận Push SEAT_UPDATED
                HoldSeatResponse holdRes = controller.holdSeats("ST-01", List.of("A1"));
                assertTrue(controller.isMyHeldSeat(holdRes.getHeldSeats().get(0)));

                SeatUpdateEvent push = pushQueue.poll(3, TimeUnit.SECONDS);
                assertNotNull(push);
                assertEquals("A2", push.getUpdatedSeats().get(0).getSeatId());
                assertFalse(controller.isMyHeldSeat(push.getUpdatedSeats().get(0)));
            }
        }
    }

    @Test
    void shouldThrowNetworkTimeoutWhenServerDoesNotReplyInTime() throws Exception {
        try (ServerSocket silentServer = new ServerSocket(0)) {
            Thread serverThread = new Thread(() -> {
                try (Socket client = silentServer.accept()) {
                    ObjectOutputStream oos = new ObjectOutputStream(client.getOutputStream());
                    oos.flush();
                    ObjectInputStream ois = new ObjectInputStream(client.getInputStream());
                    oos.writeObject(Message.push(MessageType.WELCOME, new WelcomeEvent("CLI-TIMEOUT", 300)));
                    oos.flush();
                    // Đọc request rồi im lặng không trả lời
                    ois.readObject();
                    Thread.sleep(2000);
                } catch (Exception ignored) {
                }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            try (ServerConnection conn = new ServerConnection()) {
                conn.connect("127.0.0.1", silentServer.getLocalPort());
                assertThrows(NetworkTimeoutException.class,
                        () -> conn.sendRequest(MessageType.PING, null, 200));
            }
        }
    }
}
