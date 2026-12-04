package com.cinema.client;

import com.cinema.client.controller.BookingController;
import com.cinema.shared.enums.SeatStatus;
import com.cinema.shared.exception.CinemaException;
import com.cinema.shared.model.Movie;
import com.cinema.shared.model.Seat;
import com.cinema.shared.model.Showtime;

import java.util.List;

/**
 * Điểm khởi chạy chính (Entry Point) của ứng dụng Cinema Client.
 * Hiện chạy kiểm tra kết nối TCP và đồng bộ dữ liệu trực tiếp với Server trước
 * khi dựng GUI.
 */
public class ClientApplication {

    private static final String DEFAULT_HOST = "127.0.0.1";
    private static final int DEFAULT_PORT = 8888;

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : DEFAULT_HOST;
        int port = args.length > 1 ? Integer.parseInt(args[1]) : DEFAULT_PORT;

        System.out.println("====================================================");
        System.out.println("  CINEMA CLIENT - KIỂM TRA KẾT NỐI SERVER           ");
        System.out.println("====================================================");
        System.out.println("[ClientApplication] Đang kết nối tới " + host + ":" + port + " ...");

        try (BookingController controller = new BookingController()) {
            controller.connect(host, port);
            System.out.println("[ClientApplication] Kết nối thành công! ClientId = " + controller.getClientId());

            boolean pong = controller.ping();
            System.out.println("[ClientApplication] PING -> Server phản hồi: " + (pong ? "PONG" : "FAIL"));

            List<Movie> movies = controller.getMovies();
            System.out.println("[ClientApplication] Số phim nhận từ Server: " + movies.size());
            for (Movie movie : movies) {
                System.out.println("  - [" + movie.getId() + "] " + movie);
            }

            if (!movies.isEmpty()) {
                Movie firstMovie = movies.get(0);
                List<Showtime> showtimes = controller.getShowtimes(firstMovie.getId());
                System.out.println(
                        "[ClientApplication] Suất chiếu của '" + firstMovie.getTitle() + "': " + showtimes.size());
                if (!showtimes.isEmpty()) {
                    Showtime firstShowtime = showtimes.get(0);
                    List<Seat> seats = controller.getSeats(firstShowtime.getId());
                    long availableCount = seats.stream().filter(s -> s.getStatus() == SeatStatus.AVAILABLE).count();
                    System.out.println("[ClientApplication] Suất " + firstShowtime.getId()
                            + " (" + firstShowtime.getRoomName() + "): tổng " + seats.size()
                            + " ghế, còn trống " + availableCount + " ghế.");
                }
            }

            System.out.println("[ClientApplication] Kiểm tra kết nối Client <-> Server <-> SQL Server THÀNH CÔNG!");
        } catch (CinemaException e) {
            System.err.println("[ClientApplication] Kết nối hoặc giao tiếp thất bại (" + e.getErrorCode() + "): "
                    + e.getMessage());
            System.err.println(
                    "[ClientApplication] Hãy đảm bảo ServerApplication đang chạy trên " + host + ":" + port + ".");
            System.exit(1);
        }
    }
}
