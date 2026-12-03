package com.cinema.server.network;

import com.cinema.shared.enums.MessageType;
import com.cinema.shared.model.Seat;
import com.cinema.shared.protocol.Message;
import com.cinema.shared.protocol.dto.SeatUpdateEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Quản lý danh sách các Client đang kết nối trực tuyến và hỗ trợ Server Push (Broadcast).
 */
public class ClientSessionRegistry {

    public interface SessionListener {
        default void onClientConnected(String clientId, String remoteAddress) {}
        default void onClientDisconnected(String clientId) {}
        default void onSeatsBroadcasted(String showtimeId, List<Seat> updatedSeats) {}
    }

    private final ConcurrentHashMap<String, ClientHandler> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> viewingShowtimeByClient = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, com.cinema.shared.model.User> authenticatedUsers = new ConcurrentHashMap<>();
    private final List<SessionListener> listeners = new CopyOnWriteArrayList<>();

    public void addListener(SessionListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void register(ClientHandler handler) {
        sessions.put(handler.getClientId(), handler);
        for (SessionListener listener : listeners) {
            listener.onClientConnected(handler.getClientId(), handler.getRemoteAddress());
        }
    }

    public void unregister(String clientId) {
        ClientHandler removed = sessions.remove(clientId);
        viewingShowtimeByClient.remove(clientId);
        authenticatedUsers.remove(clientId);
        if (removed != null) {
            for (SessionListener listener : listeners) {
                listener.onClientDisconnected(clientId);
            }
        }
    }

    public void setAuthenticatedUser(String clientId, com.cinema.shared.model.User user) {
        if (clientId == null) {
            return;
        }
        if (user == null) {
            authenticatedUsers.remove(clientId);
        } else {
            authenticatedUsers.put(clientId, user);
        }
    }

    public Map<String, com.cinema.shared.model.User> getAuthenticatedUsersSnapshot() {
        return Map.copyOf(authenticatedUsers);
    }

    public void setViewingShowtime(String clientId, String showtimeId) {
        if (clientId != null && showtimeId != null) {
            viewingShowtimeByClient.put(clientId, showtimeId);
        }
    }

    public int getOnlineCount() {
        return sessions.size();
    }

    public List<String> getOnlineClientIds() {
        return Collections.unmodifiableList(new ArrayList<>(sessions.keySet()));
    }

    public Map<String, String> getClientViewingSnapshot() {
        return Map.copyOf(viewingShowtimeByClient);
    }

    /**
     * Đẩy sự kiện cập nhật ghế tới tất cả các Client đang xem suất chiếu đó.
     */
    public void broadcastSeatUpdate(String showtimeId, List<Seat> updatedSeats) {
        if (showtimeId == null || updatedSeats == null || updatedSeats.isEmpty()) {
            return;
        }
        List<Seat> defensiveCopies = updatedSeats.stream().map(Seat::new).toList();
        Message pushMessage = Message.push(
                MessageType.SEAT_UPDATED,
                new SeatUpdateEvent(showtimeId, defensiveCopies)
        );

        for (Map.Entry<String, ClientHandler> entry : sessions.entrySet()) {
            String clientId = entry.getKey();
            String viewingShowtime = viewingShowtimeByClient.get(clientId);
            if (showtimeId.equals(viewingShowtime)) {
                entry.getValue().sendMessageSafely(pushMessage);
            }
        }

        for (SessionListener listener : listeners) {
            listener.onSeatsBroadcasted(showtimeId, defensiveCopies);
        }
    }

    /**
     * Gửi gói tin Push riêng cho một Client cụ thể (ví dụ BOOKING_COMPLETED từ IPN thanh toán).
     */
    public boolean sendToClient(String clientId, Message message) {
        ClientHandler handler = sessions.get(clientId);
        if (handler == null) {
            return false;
        }
        return handler.sendMessageSafely(message);
    }
}
