package dev.canopii.kdisguises.skin;

import dev.canopii.kdisguises.model.SkinModel;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkinImageTest {

    private static final long LIMIT = 512 * 1024;

    static BufferedImage opaque(int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                image.setRGB(x, y, 0xFF000000 | (x * 4 << 16) | (y * 4 << 8));
            }
        }
        return image;
    }

    static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    void acceptsClassicSkin() throws Exception {
        SkinImage.Validated result = SkinImage.validate(png(opaque(64, 64)), LIMIT, true);
        assertEquals(SkinModel.CLASSIC, result.detectedModel());
        assertFalse(result.convertedLegacy());
    }

    @Test
    void detectsSlimSkin() throws Exception {
        BufferedImage image = opaque(64, 64);
        for (int x = 54; x <= 55; x++) {
            for (int y = 20; y <= 31; y++) {
                image.setRGB(x, y, 0);
            }
        }
        assertEquals(SkinModel.SLIM, SkinImage.validate(png(image), LIMIT, true).detectedModel());
    }

    @Test
    void convertsLegacySkinByMirroringLimbs() throws Exception {
        BufferedImage legacy = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        // Mark the left-most column of the right leg's front face (x=4, y=20).
        legacy.setRGB(4, 20, 0xFFFF0000);
        SkinImage.Validated result = SkinImage.validate(png(legacy), LIMIT, true);
        assertTrue(result.convertedLegacy());
        BufferedImage converted = ImageIO.read(new ByteArrayInputStream(result.png()));
        assertEquals(64, converted.getHeight());
        // Mirrored onto the left leg front face (origin 16,48; front at +4,+4; flipped horizontally).
        assertEquals(0xFFFF0000, converted.getRGB(16 + 4 + 3, 48 + 4));
        // The original pixel is kept.
        assertEquals(0xFFFF0000, converted.getRGB(4, 20));
    }

    @Test
    void rejectsLegacyWhenDisabled() throws Exception {
        SkinException e = assertThrows(SkinException.class,
                () -> SkinImage.validate(png(opaque(64, 32)), LIMIT, false));
        assertEquals(SkinException.Reason.BAD_DIMENSIONS, e.reason());
    }

    @Test
    void rejectsWrongDimensions() throws Exception {
        SkinException e = assertThrows(SkinException.class,
                () -> SkinImage.validate(png(opaque(128, 128)), LIMIT, true));
        assertEquals(SkinException.Reason.BAD_DIMENSIONS, e.reason());
    }

    @Test
    void rejectsNonPng() {
        SkinException e = assertThrows(SkinException.class,
                () -> SkinImage.validate("GIF89a not a png".getBytes(), LIMIT, true));
        assertEquals(SkinException.Reason.INVALID_IMAGE, e.reason());
    }

    @Test
    void rejectsTruncatedPng() throws Exception {
        byte[] valid = png(opaque(64, 64));
        byte[] truncated = java.util.Arrays.copyOf(valid, 40);
        SkinException e = assertThrows(SkinException.class, () -> SkinImage.validate(truncated, LIMIT, true));
        assertEquals(SkinException.Reason.INVALID_IMAGE, e.reason());
    }

    @Test
    void rejectsOversizedFiles() throws Exception {
        byte[] valid = png(opaque(64, 64));
        SkinException e = assertThrows(SkinException.class, () -> SkinImage.validate(valid, 10, true));
        assertEquals(SkinException.Reason.TOO_LARGE, e.reason());
    }
}
