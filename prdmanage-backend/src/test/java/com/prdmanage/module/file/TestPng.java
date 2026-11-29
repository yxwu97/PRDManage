package com.prdmanage.module.file;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;

final class TestPng {

    private TestPng() {
    }

    static Path withSize(Path path, int desiredSize) throws IOException {
        var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        var serialized = new ByteArrayOutputStream();
        ImageIO.write(image, "png", serialized);
        byte[] png = serialized.toByteArray();
        int dataSize = desiredSize - png.length - 12;
        try (var output = new DataOutputStream(Files.newOutputStream(path))) {
            output.write(png, 0, 33);
            addAncillaryChunk(output, dataSize);
            output.write(png, 33, png.length - 33);
        }
        return path;
    }

    private static void addAncillaryChunk(DataOutputStream output, int dataSize) throws IOException {
        byte[] name = "prDs".getBytes(StandardCharsets.US_ASCII);
        var crc = new CRC32();
        crc.update(name);
        output.writeInt(dataSize);
        output.write(name);
        byte[] payload = new byte[8192];
        for (int remaining = dataSize; remaining > 0; remaining -= payload.length) {
            int length = Math.min(remaining, payload.length);
            crc.update(payload, 0, length);
            output.write(payload, 0, length);
        }
        output.writeInt((int) crc.getValue());
    }
}
