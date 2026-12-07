package com.babbur.waypointer.feedback;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Locale;

public final class FeedbackImage {
    private static final int THUMBNAIL_WIDTH = 160;
    private static final int THUMBNAIL_HEIGHT = 100;
    private static final long MAX_PIXELS = 20_000_000;
    private final byte[] bytes;
    private final String mimeType;
    private final int thumbnailWidth;
    private final int thumbnailHeight;
    private final int[] thumbnailPixels;

    /** An image this form does not take; its message is translated and says what to change. */
    public static final class RejectedImageException extends IOException {
        RejectedImageException(String message) {
            super(message);
        }
    }

    private FeedbackImage(byte[] bytes, String mimeType, BufferedImage image) {
        this.bytes = bytes;
        this.mimeType = mimeType;
        double scale = Math.min(1.0, Math.min((double) THUMBNAIL_WIDTH / image.getWidth(), (double) THUMBNAIL_HEIGHT / image.getHeight()));
        thumbnailWidth = Math.max(1, (int) Math.round(image.getWidth() * scale));
        thumbnailHeight = Math.max(1, (int) Math.round(image.getHeight() * scale));
        BufferedImage thumbnail = new BufferedImage(thumbnailWidth, thumbnailHeight, BufferedImage.TYPE_INT_ARGB);
        var graphics = thumbnail.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, thumbnailWidth, thumbnailHeight, null);
        } finally {
            graphics.dispose();
        }
        thumbnailPixels = thumbnail.getRGB(0, 0, thumbnailWidth, thumbnailHeight, null, 0, thumbnailWidth);
    }

    public static FeedbackImage read(Path path) throws IOException {
        if (!Files.isRegularFile(path) || Files.size(path) > FeedbackSubmission.MAX_IMAGE_BYTES)
            throw new RejectedImageException(fileSize());
        try (var stream = Files.newInputStream(path)) {
            byte[] source = stream.readNBytes(FeedbackSubmission.MAX_IMAGE_BYTES + 1);
            if (source.length > FeedbackSubmission.MAX_IMAGE_BYTES)
                throw new RejectedImageException(fileSize());
            try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(source))) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) throw new RejectedImageException(FeedbackText.of("image.not_image"));
                ImageReader reader = readers.next();
                try {
                    String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                    if (!format.equals("png") && !format.equals("jpeg"))
                        throw new RejectedImageException(FeedbackText.of("image.format"));
                    reader.setInput(input, true, true);
                    long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                    if (pixels <= 0 || pixels > MAX_PIXELS)
                        throw new RejectedImageException(FeedbackText.of("image.pixels", FeedbackText.number(MAX_PIXELS)));
                    var image = reader.read(0);
                    ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                    if (!ImageIO.write(image, format, encoded)) throw new RejectedImageException(FeedbackText.of("image.unreadable"));
                    if (encoded.size() > FeedbackSubmission.MAX_IMAGE_BYTES)
                        throw new RejectedImageException(FeedbackText.of("image.processed_size",
                                FeedbackText.mebibytes(FeedbackSubmission.MAX_IMAGE_BYTES)));
                    return new FeedbackImage(encoded.toByteArray(), "image/" + format, image);
                } finally {
                    reader.dispose();
                }
            }
        }
    }

    private static String fileSize() {
        return FeedbackText.of("image.file_size", FeedbackText.mebibytes(FeedbackSubmission.MAX_IMAGE_BYTES));
    }

    public int size() { return bytes.length; }
    public String mimeType() { return mimeType; }
    public String extension() { return mimeType.equals("image/png") ? "png" : "jpg"; }
    public int thumbnailWidth() { return thumbnailWidth; }
    public int thumbnailHeight() { return thumbnailHeight; }
    public int[] thumbnailPixels() { return thumbnailPixels.clone(); }
    byte[] bytes() { return bytes; }
}
