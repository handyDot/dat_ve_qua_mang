# Hệ Thống Đặt Vé Xem Phim Qua Mạng (Cinema Ticket Booking System)

Dự án Lập trình mạng (Java 24 / Maven Multi-module) áp dụng kiến trúc **Client – Server qua TCP Socket đa luồng**, xử lý đồng bộ hóa tránh tranh chấp ghế (**Race Condition**), lưu trữ trên **SQL Server**, và tích hợp cổng thanh toán trực tuyến, Email vé điện tử mã QR và SMS.

---

## 1. Những gì Project đã có (Hiện trạng)

Dự án được chia thành 3 module Maven trong [pom.xml](pom.xml):

### 1.1. Module `cinema-shared` (`com.cinema.shared`)
Chứa toàn bộ hợp đồng giao tiếp và thực thể dữ liệu dùng chung (`implements Serializable`, `serialVersionUID = 1L`, không phụ thuộc thư viện ngoài):
* **`enums/`**:
  * `MessageType`: `REGISTER`, `LOGIN`, `LOGOUT`, `GET_MOVIES`, `GET_SHOWTIMES`, `GET_SEATS`, `HOLD_SEATS`, `RELEASE_SEATS`, `INIT_PAYMENT`, `CONFIRM_PAYMENT`, `CHECK_PAYMENT_STATUS`, `CANCEL_BOOKING`, `WELCOME`, `SEAT_UPDATED`, `BOOKING_COMPLETED`, `PING`, `PONG`, `DISCONNECT`.
  * `SeatStatus`: `AVAILABLE`, `HOLDING`, `BOOKED`.
  * `SeatType`: `STANDARD` (x1.0), `VIP` (x1.25), `COUPLE` (x2.0).
  * `BookingStatus`: `PENDING_PAYMENT`, `PAID`, `PAID_EXPIRED`, `CANCELLED`, `EXPIRED`, `FAILED`.
  * `PaymentMethod`: `VNPAY`, `MOMO`, `MOCK`.
  * `ErrorCode`: mã lỗi chuẩn hóa (`TICKET_SOLD_OUT`, `SEAT_HOLD_EXPIRED`, `AUTH_FAILED`, `EMAIL_ALREADY_EXISTS`, `UNAUTHORIZED`, `NETWORK_TIMEOUT`, ...).
* **`exception/`**: `CinemaException` (gốc), `TicketSoldOutException`, `SeatHoldExpiredException`, `AuthException`, `InvalidBookingException`, `NetworkTimeoutException`.
* **`model/`**: `User` (có `normalizeEmail`), `Movie`, `CinemaRoom`, `Showtime`, `Seat` (có copy constructor tạo snapshot an toàn), `Ticket`.
* **`protocol/` & `protocol/dto/`**: `Message`, `SerializationFilter` (`ObjectInputFilter` whitelist chống Deserialization gadget chain) + các DTO `WelcomeEvent`, `LoginRequest`, `RegisterRequest`, `AuthResponse`, `HoldSeatRequest`, `HoldSeatResponse`, `ReleaseSeatRequest`, `ConfirmBookingRequest`, `PaymentInitResponse`, `BookingResultResponse`, `SeatUpdateEvent`, `ServerStatsSnapshot`.
* **Test**: `MessageSerializationTest`.

### 1.2. Module `cinema-server` (`com.cinema.server`)
* **Khởi chạy & Cấu hình (`config/`, `resources/`)**:
  * `ServerApplication`: điểm vào `main`, lắp ráp toàn bộ hệ thống và shutdown hook, dùng SLF4J logging.
  * `AppConfig`: nạp `application.properties` kết hợp `.env` qua `dotenv-java` (tự tìm ở thư mục gốc hoặc `cinema-server/.env`), cấu hình `payment.mode`, `seat.max.per.hold`, `security.require.auth.for.booking`, `MOMO_RETURN_URL` / `MOMO_IPN_URL`, mặc định `db.trustServerCertificate=false` trong code.
  * `DatabaseManager`: quản lý HikariCP Connection Pool tới SQL Server và chuẩn hóa thời gian UTC (`DATETIME2`).
  * Script DB: `cinema_booking_db.sql` (khởi tạo `CinemaBookingDB` gồm 8 bảng + dữ liệu mẫu tự sinh 128 ghế), `migration_user_auth.sql` và `migration_bookings_high_fixes.sql`.
* **Tầng Truy vấn SQL Server (`repository/`)**:
  * `UserRepository`, `MovieRepository`, `ShowtimeRepository` (có `existsById`), `SeatRepository` (cập nhật giữ ghế *All-or-Nothing* trong Transaction, sắp xếp mã ghế chống deadlock DB, đếm ghế đang giữ, gia hạn giữ ghế, thu hồi theo từng suất chiếu), `BookingRepository` (lưu đơn `SeatIds` + `HeldByClientId` để khôi phục khi restart, xuất vé + QR content, `PAID_EXPIRED`, thống kê doanh thu).
* **Lõi Mạng & Đồng bộ (`network/`, `service/`)**:
  * `SocketServer`: mở `ServerSocket` (port `8888`), giới hạn kết nối theo `FixedThreadPool` + `Semaphore`, đặt `setSoTimeout` đọc socket.
  * `ClientHandler`: luồng phục vụ riêng từng Client (`ObjectOutputStream` trước `ObjectInputStream`, `ObjectInputFilter`, hàng đợi `BlockingQueue` + `writerThread` riêng chống slow client, tự nhả ghế khi mất kết nối/timeout, ẩn chi tiết lỗi nội bộ).
  * `ClientSessionRegistry`: quản lý phiên online, suất chiếu đang xem và broadcast Server Push (`SEAT_UPDATED`, `BOOKING_COMPLETED`).
  * `TicketManager`: kiểm tra tồn tại suất chiếu & giới hạn số ghế giữ tối đa (`maxSeatsPerHold`), khóa `synchronized` riêng theo từng `showtimeId`, sau đó mới broadcast ngoài khóa.
  * `SeatHoldExpirationTask`: luồng định kỳ (mỗi 5s) thu hồi ghế `HOLDING` quá hạn TTL theo từng suất chiếu độc lập.
  * `PasswordHasher` & `AuthService`: băm/kiểm tra mật khẩu chuẩn `PBKDF2WithHmacSHA256`, rate-limit đăng nhập sai theo email & IP, chặn đăng ký đè email cũ.
  * `BookingService`: kiểm tra `payment.mode`, đối chiếu phương thức & số tiền callback, xử lý callback idempotent trong `synchronized(showtimeLock)`, ghi `PAID_EXPIRED` nếu thanh toán trễ sau hết hạn, khôi phục đơn từ DB khi restart, giới hạn LRU cache 500 đơn, kích hoạt thông báo bất đồng bộ.
  * `NotificationDispatcher`: chạy thread pool riêng (4 worker) để gửi Email & SMS không làm nghẽn luồng Socket.
* **Tích hợp ngoài (`integration/`)**:
  * `payment/`: `PaymentGateway`, `MockPaymentGateway`, `VnPayGateway` (HMAC-SHA512 constant-time `MessageDigest.isEqual` + `querydr` qua `HttpClient`), `MoMoGateway` (HMAC-SHA256 constant-time + REST POST), `PaymentCallbackServer` (`HttpServer` nhúng cổng `8080`, có `/api/payment/vnpay-ipn`, escape HTML chống XSS & security headers).
  * `mail/`: `QrCodeGenerator` (ZXing PNG), `EmailService` (Jakarta Mail SMTP TLS gửi hóa đơn HTML kèm ảnh QR inline).
  * `sms/`: `SmsService`, `TwilioSmsService` (Twilio REST API qua `HttpClient`, tự fallback ghi log nếu chưa cấu hình).
* **Tests**: `AppConfigTest`, `ConcurrencyBookingLoadTest` (100 luồng TCP đồng thời tranh 1 ghế, đặt chéo, ngắt kết nối, hết hạn TTL), `CoreAuthAndBookingFlowTest`, `PaymentAndNotificationIntegrationTest`, `CriticalSecurityFixesTest` (NT-01..04), `HighSeverityFixesTest` (C-01..07), `MediumSeverityFixesTest` (TB-01..06), `LowSeverityFixesTest` (T-01..04).

### 1.3. Module `cinema-client` (`com.cinema.client`)
* **`network/`**:
  * `ServerConnection`: kết nối TCP Socket, chờ gói `WELCOME`, gửi lệnh có timeout, dịch `ErrorCode` thành `CinemaException` chuẩn hóa.
  * `ServerListenerThread`: luồng đọc nền tách gói Push (`WELCOME`, `SEAT_UPDATED`, `BOOKING_COMPLETED`) khỏi phản hồi Request-Response.
  * `RequestCallbackRegistry`: ghép cặp `requestId` ↔ `CompletableFuture<Message>`.
* **`controller/`**:
  * `BookingController`: quản lý trạng thái đăng nhập, tra cứu phim/suất/ghế, giữ ghế + đồng hồ đếm ngược TTL, thanh toán, nhận diện ghế do chính mình giữ (`isMyHeldSeat`).
  * `ClientEventListener`: interface sự kiện sẵn sàng gắn vào GUI.
* **`ClientApplication`**: bản console kiểm chứng kết nối trực tiếp Client ↔ Server ↔ SQL Server.
* **Test**: `ClientNetworkControllerTest`.

### 1.4. Phần chưa dựng (Giai đoạn tiếp theo)
* Giao diện người dùng Client GUI (`cinema-client/ui`: Swing + FlatLaf).
* Giao diện quản trị Server Dashboard (`cinema-server/ui`: theo dõi phòng vé, Client online, doanh thu thời gian thực).

---

## 2. Sơ đồ Giao tiếp Giữa các File trong Hệ thống

### 2.1. Kiến trúc tổng thể & Luồng phụ thuộc giữa các lớp

```mermaid
flowchart LR
    subgraph CLIENT["cinema-client"]
        CA["ClientApplication (Entry / GUI sau này)"]
        BC["BookingController + ClientEventListener"]
        SC["ServerConnection"]
        SLT["ServerListenerThread"]
        RCR["RequestCallbackRegistry"]

        CA --> BC
        BC --> SC
        SC --> RCR
        SC <--> SLT
        SLT --> RCR
    end

    subgraph SHARED["cinema-shared (Serializable Protocol)"]
        MSG["Message + DTOs + Models + Enums + Exceptions"]
    end

    subgraph SERVER["cinema-server"]
        SA["ServerApplication"]
        SS["SocketServer"]
        CH["ClientHandler (1 Thread / Client)"]
        CSR["ClientSessionRegistry"]
        AUTH["AuthService + PasswordHasher"]
        TM["TicketManager (synchronized theo showtimeId)"]
        TASK["SeatHoldExpirationTask"]
        BS["BookingService"]
        ND["NotificationDispatcher"]
        PCS["PaymentCallbackServer (HTTP :8080)"]
        PG["PaymentGateway (Mock / VNPay / MoMo)"]
        MAIL["EmailService + QrCodeGenerator"]
        SMS["TwilioSmsService"]
        REPO["Repositories (User, Movie, Showtime, Seat, Booking)"]
        DBM["DatabaseManager (HikariCP)"]
        CFG["AppConfig (.properties + .env)"]

        SA --> CFG
        SA --> DBM
        SA --> SS
        SA --> TASK
        SA --> PCS
        SS --> CH
        CH --> CSR
        CH --> AUTH
        CH --> TM
        CH --> BS
        TASK --> TM
        BS --> TM
        BS --> CSR
        BS --> PG
        BS --> ND
        PCS --> PG
        PCS --> BS
        ND --> MAIL
        ND --> SMS
        AUTH --> REPO
        TM --> REPO
        BS --> REPO
        REPO --> DBM
    end

    DB[("SQL Server: CinemaBookingDB")]
    EXT["Cổng Thanh toán / SMTP / Twilio"]

    SC <== "TCP Socket :8888 (ObjectInput/OutputStream)" ==> CH
    CLIENT -. "dùng chung" .-> SHARED
    SERVER -. "dùng chung" .-> SHARED
    DBM <--> DB
    PG <--> EXT
    MAIL --> EXT
    SMS --> EXT
```

### 2.2. Luồng hoạt động Đặt vé 2 bước & Đồng bộ Real-time

```mermaid
sequenceDiagram
    actor U as Khách hàng
    participant C as BookingController & ServerConnection
    participant L as ServerListenerThread
    participant H as ClientHandler (Server)
    participant T as TicketManager
    participant B as BookingService
    participant R as ClientSessionRegistry
    participant DB as SQL Server
    participant N as NotificationDispatcher

    U->>C: Kết nối TCP (127.0.0.1:8888)
    C->>H: Mở Socket (OOS flush trước OIS)
    H-->>L: Push WELCOME (clientId, holdTTL=300s)
    L-->>C: Lưu clientId

    U->>C: LOGIN (email, password)
    C->>H: Request LOGIN
    H->>DB: UserRepository.findByEmail + PBKDF2 verify
    H-->>L: Response AuthResponse (User)
    L-->>C: Hoàn thành Future -> trả User

    U->>C: Chọn suất chiếu -> GET_SEATS(showtimeId)
    C->>H: Request GET_SEATS
    H->>R: setViewingShowtime(clientId, showtimeId)
    H->>DB: SeatRepository.findByShowtimeId
    H-->>C: Danh sách Seat

    U->>C: Chọn ghế B4, B5 -> HOLD_SEATS
    C->>H: Request HOLD_SEATS
    H->>T: holdSeats(showtimeId, [B4, B5], clientId)
    Note over T: synchronized(showtimeLock) - Chống Race Condition
    T->>DB: UPDATE ShowtimeSeats SET Status='HOLDING' WHERE Status='AVAILABLE'
    T->>R: broadcastSeatUpdate (ngoài lock)
    R-->>L: Push SEAT_UPDATED tới mọi Client đang xem suất đó
    H-->>C: Response HoldSeatResponse + bật đếm ngược 300s

    U->>C: Thanh toán -> INIT_PAYMENT + CONFIRM_PAYMENT / HTTP Callback
    C->>H: Request INIT_PAYMENT -> BookingService
    B->>DB: Tạo Bookings(PENDING_PAYMENT) & Payments(PENDING)
    B-->>C: PaymentInitResponse (URL / QR)
    C->>H: CONFIRM_PAYMENT (hoặc PaymentCallbackServer nhận Return/IPN)
    Note over B,T: synchronized(showtimeLock)
    B->>DB: Chốt Seat='BOOKED', Booking='PAID', sinh Tickets + QrContent
    B->>R: broadcastSeatUpdate(BOOKED)
    B->>N: dispatchBookingConfirmation (Async Thread Pool)
    N-->>U: Gửi Email HTML + ảnh QR & SMS Twilio
    B-->>C: Trả BookingResultResponse (List Ticket)
```

---

## 3. Cơ chế Luồng hoạt động Chi tiết

1. **Khởi tạo Kết nối, Bảo mật Stream & Heartbeat:**
   * Cả `ClientHandler` (Server) và `ServerConnection` (Client) đều tạo `ObjectOutputStream` và gọi `flush()` **trước** khi tạo `ObjectInputStream`, sau đó gắn `ObjectInputFilter` (`SerializationFilter`) để chặn Deserialization gadget chain.
   * Mọi lệnh gửi `Message` đều đi qua hàng đợi riêng từng Client + `writerThread` (non-blocking khi broadcast) và gọi `oos.reset()` trước `oos.writeObject(...)`.
   * Phía Server đặt `setSoTimeout` đọc socket (60s) và giới hạn số kết nối theo `server.thread.pool.size`; phía Client gửi heartbeat `PING` mỗi 20s để giữ kết nối sống.
   * Ngay khi kết nối xong, Server đẩy gói `WELCOME` chứa `clientId` (`CLI-XXXXXXXX`), giúp Client dùng `BookingController.isMyHeldSeat(seat)` phân biệt ghế do chính mình giữ với ghế của người khác.
2. **Xử lý Đa luồng & Ghép Request–Response bất đồng bộ:**
   * Phía Server, mỗi Client có `ClientHandler` (trong `FixedThreadPool` giới hạn bởi `Semaphore`) + `writerThread` riêng.
   * Phía Client, `ServerListenerThread` đọc liên tục luồng dữ liệu từ Server: gói Push (`WELCOME`, `SEAT_UPDATED`, `BOOKING_COMPLETED`) được chuyển tới `ClientEventListener`, còn gói Response có `requestId` được khớp với `CompletableFuture` trong `RequestCallbackRegistry`.
3. **Khắc phục Tranh chấp (Race Condition) khi Đặt vé 2 bước:**
   * **Bước 1 (`HOLD_SEATS`):** `TicketManager` khóa `synchronized` riêng theo từng `showtimeId` (suất chiếu khác nhau không chặn nhau). `SeatRepository` sắp xếp `seatIds` trước khi cập nhật trong SQL Transaction theo nguyên tắc *All-or-Nothing* (`WHERE Status = 'AVAILABLE'`). Nếu 1 ghế bị người khác nhanh tay hơn, toàn bộ giao dịch rollback và ném `TicketSoldOutException`.
   * **Bước 2 (`INIT_PAYMENT` → `CONFIRM_PAYMENT` / Callback):** `BookingService` kiểm tra ghế vẫn đang `HOLDING` bởi đúng `clientId` và chưa quá hạn, tạo đơn `PENDING_PAYMENT`, sau đó chốt `BOOKED` dưới khóa `showtimeLock` rồi phát sóng `SEAT_UPDATED` ra ngoài khóa.
4. **Tự động Thu hồi Ghế (`TTL` & Rớt mạng):**
   * `SeatHoldExpirationTask` chạy định kỳ mỗi 5 giây quét `HoldExpiresAt <= now` để trả ghế về `AVAILABLE`, chuyển đơn `PENDING_PAYMENT` tương ứng sang `EXPIRED` và broadcast cho các Client đang xem.
   * Khi Client tắt app đột ngột (`EOFException`/`SocketException`), `ClientHandler.cleanup()` tự động hủy đăng ký phiên và nhả toàn bộ ghế Client đó đang giữ.
5. **Tách Bất đồng bộ Thanh toán ngoài, Email QR & SMS:**
   * `PaymentCallbackServer` lắng nghe cổng `8080` để nhận ReturnURL/IPN từ VNPay/MoMo hoặc Mock URL.
   * Sau khi DB đã commit vé thành công, `NotificationDispatcher` đẩy tác vụ sinh QR (`ZXing`), gửi email (`Jakarta Mail`) và SMS (`Twilio`) sang thread pool riêng để không làm chậm phản hồi TCP.

---

## 4. Các Thư viện và Công nghệ Áp dụng

| Thành phần / Thư viện | Phiên bản | Module sử dụng | Mục đích |
| :--- | :--- | :--- | :--- |
| **Java (JDK)** | `24` | Toàn bộ | Ngôn ngữ nền tảng; tận dụng sẵn `ServerSocket`/`Socket`, `java.net.http.HttpClient`, `com.sun.net.httpserver.HttpServer`, `PBKDF2WithHmacSHA256`, `javax.crypto.Mac` (HMAC-SHA512/256) |
| **Maven Multi-module** | `3.9+` | Toàn bộ | Quản lý build và tách biệt phụ thuộc 3 module |
| **Microsoft SQL Server JDBC** (`mssql-jdbc`) | `13.2.1.jre11` | `cinema-server` | Trình điều khiển kết nối SQL Server (`CinemaBookingDB`) |
| **HikariCP** | `5.1.0` | `cinema-server` | Connection Pool hiệu năng cao cho đa luồng truy vấn DB |
| **SLF4J (`slf4j-api`, `slf4j-simple`)** | `2.0.13` | `cinema-server` | Logging chuẩn cho HikariCP và Server |
| **Gson** | `2.10.1` | `cinema-server` | Parse & tạo payload JSON khi giao tiếp REST API VNPay / MoMo |
| **Eclipse Angus Mail** (`angus-mail` / Jakarta Mail 2.x) | `2.0.2` | `cinema-server` | Gửi email hóa đơn HTML qua SMTP TLS (cổng `587`) |
| **ZXing** (`core`, `javase`) | `3.5.3` | `cinema-server`, `cinema-client` | Sinh ảnh mã QR PNG cho vé điện tử và thanh toán |
| **Dotenv Java** (`dotenv-java`) | `3.0.0` | `cinema-server` | Nạp bí mật từ file `.env` (DB password, SMTP, API Keys) |
| **FlatLaf** | `3.4.1` | `cinema-server`, `cinema-client` | Giao diện Swing phẳng hiện đại (đã khai báo sẵn cho giai đoạn GUI) |
| **JUnit Jupiter** (`junit-jupiter`) | `5.10.2` | Toàn bộ (`test`) | Kiểm thử Serialization, Auth, tích hợp Payment/QR và Load Test 100 luồng TCP |

---

## 5. Hướng dẫn Chạy Nhanh
1. Chạy script [cinema_booking_db.sql](cinema-server/src/main/resources/db/cinema_booking_db.sql) trên SQL Server (`localhost:1433`).
2. Copy [.env.example](.env.example) thành `.env` (ở thư mục gốc hoặc `cinema-server/.env`) và điền `DB_USERNAME`, `DB_PASSWORD` (và thông tin SMTP/VNPay/MoMo/Twilio nếu dùng).
3. Chạy kiểm thử toàn bộ project:
   ```powershell
   mvn test
   ```
4. Chạy `ServerApplication` trước, sau đó chạy `ClientApplication` để kiểm tra kết nối trực tiếp Client ↔ Server ↔ SQL Server.
