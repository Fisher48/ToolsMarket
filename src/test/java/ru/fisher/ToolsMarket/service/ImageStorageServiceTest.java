package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.ProductImage;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;


@SpringBootTest
@TestPropertySource(properties = {
        "app.upload.path=./test-uploads",
        "app.base.url=http://testlocalhost:8080"
})
@ContextConfiguration(initializers = PostgresTestConfig.class)
class ImageStorageServiceTest {

    @Autowired
    private ImageStorageService imageStorageService;

    @TempDir
    static Path tempDir;

    @Test
    void saveImage_WithValidImage_ShouldSaveAndReturnProductImage() throws IOException {
        // Given
        MockMultipartFile file = new MockMultipartFile(
                "test.jpg",
                "test.jpg",
                "image/jpeg",
                createJpeg(320, 240)
        );
        String productTitle = "TestProduct";

        // When
        ProductImage result = imageStorageService.saveImage(file, productTitle);

        // Then
        assertNotNull(result);
        assertNotNull(result.getUrl());
        assertTrue(result.getUrl().startsWith("http://testlocalhost:8080/images/"));
        assertTrue(result.getUrl().toLowerCase().contains("testproduct"));
        assertTrue(result.getUrl().endsWith(".webp"));
        assertEquals("TestProduct", result.getAlt());
        assertEquals(0, result.getSortOrder());
        String fileName = result.getUrl().substring(result.getUrl().lastIndexOf('/') + 1);
        Path saved = Paths.get("./test-uploads", "products", fileName);
        try {
            assertTrue(Files.exists(saved));
            byte[] savedBytes = Files.readAllBytes(saved);
            assertEquals('R', savedBytes[0]);
            assertEquals('I', savedBytes[1]);
            assertEquals('F', savedBytes[2]);
            assertEquals('F', savedBytes[3]);
            imageStorageService.deleteImage(result.getUrl());
            assertFalse(Files.exists(saved));
        } finally {
            Files.deleteIfExists(saved);
        }
    }

    @Test
    void fileNameGeneration_ShouldCreateUniqueNames() throws IOException {
        // Given
        byte[] jpeg = createJpeg(160, 120);
        MockMultipartFile file1 = new MockMultipartFile("test1.jpg", "test1.jpg", "image/jpeg", jpeg);
        MockMultipartFile file2 = new MockMultipartFile("test2.jpg", "test2.jpg", "image/jpeg", jpeg);
        String productTitle = "SameProduct";

        // When
        ProductImage result1 = imageStorageService.saveImage(file1, productTitle);
        ProductImage result2 = imageStorageService.saveImage(file2, productTitle);

        // Then
        assertNotNull(result1.getUrl());
        assertNotNull(result2.getUrl());
        assertNotEquals(result1.getUrl(), result2.getUrl(), "URLs should be different for different files");
        assertTrue(result1.getUrl().contains("sameproduct") || result1.getUrl().contains("SameProduct"));
        assertTrue(result2.getUrl().contains("sameproduct") || result2.getUrl().contains("SameProduct"));
        assertTrue(result1.getUrl().endsWith(".webp"));
        assertTrue(result2.getUrl().endsWith(".webp"));
        imageStorageService.deleteImage(result1.getUrl());
        imageStorageService.deleteImage(result2.getUrl());
    }

    @Test
    void saveBannerImage_WithWebp_ShouldStoreAndDeleteInBannersFolder() throws IOException {
        MockMultipartFile file = new MockMultipartFile(
                "image", "banner.webp", "image/webp", "webp content".getBytes());

        String url = imageStorageService.saveBannerImage(file);

        assertTrue(url.contains("/images/banners/banner_"));
        assertTrue(url.endsWith(".webp"));
        String fileName = url.substring(url.lastIndexOf('/') + 1);
        Path saved = Paths.get("./test-uploads", "banners", fileName);
        try {
            assertTrue(Files.exists(saved));
            imageStorageService.deleteBannerImage(url);
            assertFalse(Files.exists(saved));
        } finally {
            Files.deleteIfExists(saved);
        }
    }

    @Test
    void saveBannerImage_WithGif_ShouldBeRejected() {
        MockMultipartFile file = new MockMultipartFile(
                "image", "banner.gif", "image/gif", "gif content".getBytes());

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> imageStorageService.saveBannerImage(file));

        assertTrue(exception.getMessage().contains("JPG, PNG и WebP"));
    }

    @Test
    void saveBannerImage_WithPng_ShouldConvertToWebp() throws IOException {
        MockMultipartFile file = new MockMultipartFile(
                "image", "banner.png", "image/png", createPng(320, 180));

        String url = imageStorageService.saveBannerImage(file);

        assertTrue(url.contains("/images/banners/banner_"));
        assertTrue(url.endsWith(".webp"));
        String fileName = url.substring(url.lastIndexOf('/') + 1);
        Path saved = Paths.get("./test-uploads", "banners", fileName);
        try {
            assertTrue(Files.exists(saved));
            imageStorageService.deleteBannerImage(url);
            assertFalse(Files.exists(saved));
        } finally {
            Files.deleteIfExists(saved);
        }
    }

    @Test
    void deleteBannerImage_ShouldNotDeleteStaticSeedPath() throws IOException {
        Path staticFile = Paths.get("./test-uploads", "banners", "hero-static.webp");
        Files.createDirectories(staticFile.getParent());
        Files.writeString(staticFile, "static");
        try {
            imageStorageService.deleteBannerImage("/img/banners/hero-static.webp");

            assertTrue(Files.exists(staticFile));
        } finally {
            Files.deleteIfExists(staticFile);
        }
    }

    private static byte[] createJpeg(int width, int height) throws IOException {
        return createImage("jpg", width, height, BufferedImage.TYPE_INT_RGB);
    }

    private static byte[] createPng(int width, int height) throws IOException {
        return createImage("png", width, height, BufferedImage.TYPE_INT_ARGB);
    }

    private static byte[] createImage(String format, int width, int height, int imageType) throws IOException {
        BufferedImage image = new BufferedImage(width, height, imageType);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    int r = x * 255 / Math.max(1, width - 1);
                    int gr = y * 255 / Math.max(1, height - 1);
                    int b = (x + y) * 255 / Math.max(1, width + height - 2);
                    image.setRGB(x, y, (0xFF << 24) | (r << 16) | (gr << 8) | b);
                }
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, out));
        return out.toByteArray();
    }
}