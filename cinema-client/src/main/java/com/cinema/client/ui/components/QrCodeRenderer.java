package com.cinema.client.ui.components;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import javax.swing.ImageIcon;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Tạo ảnh QR PNG hiển thị trực tiếp trên Swing UI từ chuỗi QrContent/qrData bằng ZXing.
 */
public final class QrCodeRenderer {

    private QrCodeRenderer() {
    }

    public static ImageIcon renderQrIcon(String content, int sizePx) {
        if (content == null || content.isBlank()) {
            return null;
        }
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(
                    content,
                    BarcodeFormat.QR_CODE,
                    sizePx,
                    sizePx,
                    Map.of(
                            EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name(),
                            EncodeHintType.MARGIN, 1
                    )
            );
            BufferedImage qrImage = MatrixToImageWriter.toBufferedImage(matrix);
            BufferedImage padded = new BufferedImage(sizePx + 12, sizePx + 12, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = padded.createGraphics();
            try {
                g2.setColor(Color.WHITE);
                g2.fillRect(0, 0, padded.getWidth(), padded.getHeight());
                g2.drawImage(qrImage, 6, 6, null);
            } finally {
                g2.dispose();
            }
            return new ImageIcon(padded);
        } catch (WriterException e) {
            return null;
        }
    }
}
