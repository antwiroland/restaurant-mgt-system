package com.restaurantmanager.core.store.waybill;

import com.restaurantmanager.core.common.ApiException;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Checks and normalises a captured signature: a PNG (data URL or plain base64) of sensible size that actually contains
 * ink. It is redrawn onto a white canvas and re-encoded, which drops any metadata or extra chunks in the upload.
 */
public final class SignatureImages {
    static final int MAX_BYTES = 300 * 1024;
    static final int MAX_WIDTH = 2000;
    static final int MAX_HEIGHT = 1000;
    private static final int MIN_INK_PIXELS = 60;

    private SignatureImages() {
    }

    public static byte[] normalise(String dataUrl) {
        if (dataUrl == null || dataUrl.isBlank()) {
            throw new ApiException(400, "A signature is required");
        }
        String base64 = dataUrl.trim();
        if (base64.startsWith("data:")) {
            int comma = base64.indexOf(',');
            if (comma < 0 || !base64.substring(0, comma).toLowerCase().startsWith("data:image/png;base64")) {
                throw new ApiException(400, "The signature must be a PNG image");
            }
            base64 = base64.substring(comma + 1);
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new ApiException(400, "The signature image could not be read");
        }
        if (raw.length > MAX_BYTES) {
            throw new ApiException(400, "The signature image is too large");
        }
        if (raw.length < 8 || (raw[0] & 0xFF) != 0x89 || raw[1] != 'P' || raw[2] != 'N' || raw[3] != 'G') {
            throw new ApiException(400, "The signature must be a PNG image");
        }
        BufferedImage source;
        try {
            source = ImageIO.read(new ByteArrayInputStream(raw));
        } catch (IOException | RuntimeException e) {
            source = null;
        }
        if (source == null) {
            throw new ApiException(400, "The signature image could not be read");
        }
        if (source.getWidth() > MAX_WIDTH || source.getHeight() > MAX_HEIGHT || source.getWidth() < 40 || source.getHeight() < 20) {
            throw new ApiException(400, "The signature image has an unexpected size");
        }
        BufferedImage flat = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = flat.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, flat.getWidth(), flat.getHeight());
        g.drawImage(source, 0, 0, null);
        g.dispose();
        if (inkPixels(flat) < MIN_INK_PIXELS) {
            throw new ApiException(400, "The signature is empty: please sign in the box");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(flat, "png", out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static int inkPixels(BufferedImage image) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF, gr = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                if ((r + gr + b) / 3 < 160 && ++count >= MIN_INK_PIXELS) {
                    return count;
                }
            }
        }
        return count;
    }

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
