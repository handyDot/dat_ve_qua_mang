package com.cinema.server.integration.payment;

import com.cinema.shared.enums.PaymentMethod;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * HTTP Server nhúng (com.sun.net.httpserver) lắng nghe ReturnURL / IPN từ cổng thanh toán.
 */
public class PaymentCallbackServer implements AutoCloseable {

    public interface CallbackProcessor {
        void onPaymentCallback(PaymentMethod method, PaymentGateway.PaymentCallbackResult result, String rawPayload)
                throws Exception;
    }

    private final int port;
    private final Map<PaymentMethod, PaymentGateway> gateways;
    private final CallbackProcessor callbackProcessor;
    private HttpServer httpServer;

    public PaymentCallbackServer(int port,
                                 Map<PaymentMethod, PaymentGateway> gateways,
                                 CallbackProcessor callbackProcessor) {
        this.port = port;
        this.gateways = gateways;
        this.callbackProcessor = callbackProcessor;
    }

    public void start() throws IOException {
        this.httpServer = HttpServer.create(new InetSocketAddress(port), 0);
        httpServer.createContext("/api/payment/vnpay-return", this::handleVnPayReturn);
        httpServer.createContext("/api/payment/momo-return", this::handleMoMoReturn);
        httpServer.createContext("/api/payment/momo-ipn", this::handleMoMoIpn);
        httpServer.createContext("/api/payment/mock-confirm", this::handleMockConfirm);
        httpServer.setExecutor(Executors.newCachedThreadPool());
        httpServer.start();
        System.out.println("[PaymentCallbackServer] Đang lắng nghe HTTP callback tại cổng " + getActualPort());
    }

    public int getActualPort() {
        return httpServer != null ? httpServer.getAddress().getPort() : port;
    }

    private void handleVnPayReturn(HttpExchange exchange) throws IOException {
        Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
        PaymentGateway gateway = gateways.get(PaymentMethod.VNPAY);
        PaymentGateway.PaymentCallbackResult result = gateway.verifyCallback(params);
        processAndRespondHtml(exchange, PaymentMethod.VNPAY, result, params.toString());
    }

    private void handleMoMoReturn(HttpExchange exchange) throws IOException {
        Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
        PaymentGateway gateway = gateways.get(PaymentMethod.MOMO);
        PaymentGateway.PaymentCallbackResult result = gateway.verifyCallback(params);
        processAndRespondHtml(exchange, PaymentMethod.MOMO, result, params.toString());
    }

    private void handleMoMoIpn(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> params = parseJsonToMap(body);
        PaymentGateway gateway = gateways.get(PaymentMethod.MOMO);
        PaymentGateway.PaymentCallbackResult result = gateway.verifyCallback(params);
        try {
            callbackProcessor.onPaymentCallback(PaymentMethod.MOMO, result, body);
            sendResponse(exchange, 204, "application/json", "");
        } catch (Exception e) {
            sendResponse(exchange, 500, "application/json", "{\"message\":\"" + e.getMessage() + "\"}");
        }
    }

    private void handleMockConfirm(HttpExchange exchange) throws IOException {
        Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
        PaymentGateway gateway = gateways.get(PaymentMethod.MOCK);
        PaymentGateway.PaymentCallbackResult result = gateway.verifyCallback(params);
        processAndRespondHtml(exchange, PaymentMethod.MOCK, result, params.toString());
    }

    private void processAndRespondHtml(HttpExchange exchange,
                                       PaymentMethod method,
                                       PaymentGateway.PaymentCallbackResult result,
                                       String rawPayload) throws IOException {
        try {
            callbackProcessor.onPaymentCallback(method, result, rawPayload);
            String title = result.success() ? "Thanh toán thành công!" : "Thanh toán chưa hoàn tất";
            String color = result.success() ? "#16a34a" : "#dc2626";
            String html = """
                    <!DOCTYPE html>
                    <html lang="vi">
                    <head><meta charset="UTF-8"><title>%s</title></head>
                    <body style="font-family:Arial,sans-serif;text-align:center;padding:40px;">
                        <h2 style="color:%s;">%s</h2>
                        <p>Mã đơn hàng: <b>%s</b></p>
                        <p>%s</p>
                        <p style="color:#666;">Bạn có thể đóng cửa sổ này và quay lại ứng dụng đặt vé.</p>
                    </body>
                    </html>
                    """.formatted(title, color, title,
                    result.bookingId() != null ? result.bookingId() : "N/A",
                    result.message());
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        } catch (Exception e) {
            String errHtml = "<h3>Lỗi xử lý đơn hàng: " + e.getMessage() + "</h3>";
            sendResponse(exchange, 400, "text/html; charset=UTF-8", errHtml);
        }
    }

    private Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return map;
        }
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String val = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                map.put(key, val);
            }
        }
        return map;
    }

    private Map<String, String> parseJsonToMap(String body) {
        Map<String, String> map = new LinkedHashMap<>();
        if (body == null || body.isBlank()) {
            return map;
        }
        JsonObject obj = JsonParser.parseString(body).getAsJsonObject();
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            JsonElement val = entry.getValue();
            map.put(entry.getKey(), val.isJsonNull() ? "" : val.getAsString());
        }
        return map;
    }

    private void sendResponse(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        } else {
            exchange.close();
        }
    }

    @Override
    public void close() {
        if (httpServer != null) {
            httpServer.stop(0);
        }
    }
}
