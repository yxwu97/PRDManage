package com.prdmanage.module.file;

import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Component;

@Component
class ImagePreview {

    private static final int MAX_SIDE = 8192;
    private static final int MAX_PIXELS = 8_000_000;

    byte[] reencode(InputStream source) {
        return encode(readImage(source));
    }

    Dimensions dimensions(InputStream source) {
        BufferedImage image = readImage(source);
        try {
            return new Dimensions(image.getWidth(), image.getHeight());
        } finally {
            image.flush();
        }
    }

    private static BufferedImage readImage(InputStream source) {
        try (source; var input = new MemoryCacheImageInputStream(new BufferedInputStream(source))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw FileErrors.unsupportedPreview();
            }
            return decode(readers.next(), input);
        } catch (IOException | RuntimeException failure) {
            throw FileErrors.unsupportedPreview();
        }
    }

    private static BufferedImage decode(ImageReader reader, MemoryCacheImageInputStream input) throws IOException {
        try {
            reader.setInput(input, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE
                    || (long) width * height > MAX_PIXELS) {
                throw FileErrors.unsupportedPreview();
            }
            BufferedImage decoded = reader.read(0);
            var result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            var graphics = result.createGraphics();
            try {
                graphics.drawImage(decoded, 0, 0, null);
            } finally {
                graphics.dispose();
                decoded.flush();
            }
            return result;
        } finally {
            reader.dispose();
        }
    }

    private static byte[] encode(BufferedImage image) {
        try (var output = new ByteArrayOutputStream()) {
            if (!ImageIO.write(image, "png", output)) {
                throw FileErrors.unsupportedPreview();
            }
            return output.toByteArray();
        } catch (IOException | RuntimeException failure) {
            throw FileErrors.unsupportedPreview();
        } finally {
            image.flush();
        }
    }

    record Dimensions(int width, int height) {}
}
