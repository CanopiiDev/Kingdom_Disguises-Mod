package dev.canopii.kdisguises.skin;

import dev.canopii.kdisguises.model.SkinModel;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Iterator;

/**
 * Validation, model detection and legacy conversion for skin PNG files.
 */
public final class SkinImage {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /**
     * Result of validating a skin.
     *
     * @param png            the PNG bytes to upload (converted to 64x64 if the input was legacy 64x32)
     * @param detectedModel  model inferred from the pixels
     * @param convertedLegacy whether the input was a legacy 64x32 skin
     */
    public record Validated(byte[] png, SkinModel detectedModel, boolean convertedLegacy) {
    }

    private SkinImage() {
    }

    /**
     * Validates raw bytes as a Minecraft skin.
     *
     * @param data        raw file contents
     * @param maxBytes    size limit
     * @param allowLegacy whether 64x32 skins are accepted (and converted)
     */
    public static Validated validate(byte[] data, long maxBytes, boolean allowLegacy) throws SkinException {
        if (data == null || data.length == 0) {
            throw new SkinException(SkinException.Reason.INVALID_IMAGE, "empty file");
        }
        if (data.length > maxBytes) {
            throw new SkinException(SkinException.Reason.TOO_LARGE, (data.length / 1024) + " KB");
        }
        if (data.length < PNG_SIGNATURE.length
                || !Arrays.equals(Arrays.copyOf(data, PNG_SIGNATURE.length), PNG_SIGNATURE)) {
            throw new SkinException(SkinException.Reason.INVALID_IMAGE, "not a PNG file");
        }
        BufferedImage image = readPng(data);
        int w = image.getWidth();
        int h = image.getHeight();
        if (w == 64 && h == 64) {
            return new Validated(data, detectModel(image), false);
        }
        if (w == 64 && h == 32) {
            if (!allowLegacy) {
                throw new SkinException(SkinException.Reason.BAD_DIMENSIONS, w + "x" + h);
            }
            BufferedImage converted = convertLegacy(image);
            return new Validated(writePng(converted), SkinModel.CLASSIC, true);
        }
        throw new SkinException(SkinException.Reason.BAD_DIMENSIONS, w + "x" + h);
    }

    private static BufferedImage readPng(byte[] data) throws SkinException {
        // Read the header first so that huge declared dimensions are rejected before decoding.
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("png");
            if (!readers.hasNext() || in == null) {
                throw new SkinException(SkinException.Reason.INVALID_IMAGE, "no PNG decoder available");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if (w != 64 || (h != 64 && h != 32)) {
                    throw new SkinException(SkinException.Reason.BAD_DIMENSIONS, w + "x" + h);
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw new SkinException(SkinException.Reason.INVALID_IMAGE, "could not decode image");
                }
                return image;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            throw new SkinException(SkinException.Reason.INVALID_IMAGE, "malformed PNG: " + e.getMessage(), e);
        }
    }

    /**
     * Detects the slim (Alex) model: slim skins leave the outermost 2 pixel columns of the right
     * arm's back face (x 54-55, y 20-31) fully transparent.
     */
    public static SkinModel detectModel(BufferedImage image) {
        if (image.getWidth() != 64 || image.getHeight() != 64 || !image.getColorModel().hasAlpha()) {
            return SkinModel.CLASSIC;
        }
        for (int x = 54; x <= 55; x++) {
            for (int y = 20; y <= 31; y++) {
                if ((image.getRGB(x, y) >>> 24) != 0) {
                    return SkinModel.CLASSIC;
                }
            }
        }
        return SkinModel.SLIM;
    }

    /**
     * Converts a legacy 64x32 skin to the 64x64 layout by mirroring the right leg and arm onto the
     * left leg and arm, exactly as the vanilla client does.
     */
    public static BufferedImage convertLegacy(BufferedImage legacy) {
        BufferedImage out = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 64; x++) {
                out.setRGB(x, y, legacy.getRGB(x, y));
            }
        }
        mirrorLimb(legacy, out, 0, 16, 16, 48); // right leg -> left leg
        mirrorLimb(legacy, out, 40, 16, 32, 48); // right arm -> left arm
        return out;
    }

    private static void mirrorLimb(BufferedImage src, BufferedImage dst, int sx, int sy, int dx, int dy) {
        // Faces of a 4x4x12 limb, relative to the limb texture origin: {x, y, w, h}.
        int[][] faces = {
                {4, 0, 4, 4},   // top
                {8, 0, 4, 4},   // bottom
                {0, 4, 4, 12},  // right side
                {4, 4, 4, 12},  // front
                {8, 4, 4, 12},  // left side
                {12, 4, 4, 12}, // back
        };
        // Destination face for each source face: sides swap, everything is flipped horizontally.
        int[] target = {0, 1, 4, 3, 2, 5};
        for (int i = 0; i < faces.length; i++) {
            int[] from = faces[i];
            int[] to = faces[target[i]];
            for (int y = 0; y < from[3]; y++) {
                for (int x = 0; x < from[2]; x++) {
                    int argb = src.getRGB(sx + from[0] + x, sy + from[1] + y);
                    dst.setRGB(dx + to[0] + (from[2] - 1 - x), dy + to[1] + y, argb);
                }
            }
        }
    }

    private static byte[] writePng(BufferedImage image) throws SkinException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new SkinException(SkinException.Reason.INVALID_IMAGE, "could not encode converted skin", e);
        }
    }
}
