package ru.fisher.ToolsMarket.service;

import com.sksamuel.scrimage.ImmutableImage;
import com.sksamuel.scrimage.nio.PngWriter;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class WebpImageConverterTest {

    private final WebpImageConverter converter = new WebpImageConverter(82);

    @Test
    void jpegIsConvertedToSmallerWebp() throws IOException {
        byte[] jpeg = createImage("jpg", 640, 480, false);

        WebpImageConverter.Result result = converter.convert(jpeg, ".jpg", "image/jpeg");

        assertTrue(result.converted());
        assertEquals(".webp", result.extension());
        assertTrue(result.bytes().length < jpeg.length);
        assertWebpMagic(result.bytes());
    }

    @Test
    void pngWithAlphaKeepsTransparency() throws IOException {
        byte[] png = createImage("png", 64, 64, true);

        WebpImageConverter.Result result = converter.convert(png, ".png", "image/png");

        assertTrue(result.converted());
        byte[] decodedPng = ImmutableImage.loader().fromBytes(result.bytes())
                .forWriter(PngWriter.MaxCompression).bytes();
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(decodedPng));
        assertNotNull(decoded);
        int alpha = (decoded.getRGB(0, 0) >>> 24) & 0xFF;
        assertTrue(alpha < 16, "Прозрачный пиксель должен остаться прозрачным, alpha=" + alpha);
        assertEquals(255, (decoded.getRGB(32, 32) >>> 24) & 0xFF);
    }

    @Test
    void brokenImageFallsBackToOriginal() {
        byte[] broken = "not an image".getBytes();

        WebpImageConverter.Result result = converter.convert(broken, ".jpg", "image/jpeg");

        assertFalse(result.converted());
        assertEquals(".jpg", result.extension());
        assertArrayEquals(broken, result.bytes());
    }

    @Test
    void webpAndGifAreNotReencoded() {
        byte[] webp = "already webp".getBytes();
        WebpImageConverter.Result webpResult = converter.convert(webp, ".webp", "image/webp");
        assertFalse(webpResult.converted());
        assertEquals(".webp", webpResult.extension());
        assertArrayEquals(webp, webpResult.bytes());

        byte[] gif = "gif89a".getBytes();
        WebpImageConverter.Result gifResult = converter.convert(gif, ".gif", "image/gif");
        assertFalse(gifResult.converted());
        assertEquals(".gif", gifResult.extension());
        assertArrayEquals(gif, gifResult.bytes());
    }

    private static byte[] createImage(String format, int width, int height, boolean alpha) throws IOException {
        int type = alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage image = new BufferedImage(width, height, type);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    if (alpha && x < 16 && y < 16) {
                        image.setRGB(x, y, 0x00000000);
                    } else {
                        int r = (x * 255 / Math.max(1, width - 1));
                        int gr = (y * 255 / Math.max(1, height - 1));
                        int b = ((x + y) * 255 / Math.max(1, width + height - 2));
                        image.setRGB(x, y, (0xFF << 24) | (r << 16) | (gr << 8) | b);
                    }
                }
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, out));
        return out.toByteArray();
    }

    private static void assertWebpMagic(byte[] bytes) {
        assertTrue(bytes.length > 12);
        assertEquals('R', bytes[0]);
        assertEquals('I', bytes[1]);
        assertEquals('F', bytes[2]);
        assertEquals('F', bytes[3]);
        assertEquals('W', bytes[8]);
        assertEquals('E', bytes[9]);
        assertEquals('B', bytes[10]);
        assertEquals('P', bytes[11]);
    }
}
