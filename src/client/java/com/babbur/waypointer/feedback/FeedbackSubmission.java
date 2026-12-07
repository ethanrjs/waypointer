package com.babbur.waypointer.feedback;

import java.nio.charset.StandardCharsets;
import java.util.List;

public record FeedbackSubmission(String type, String message, boolean anonymous,
                                 String contact, String debugReport, boolean anonymized,
                                 List<FeedbackImage> images) {
    public static final int MAX_MESSAGE = 10_000;
    public static final int MAX_IMAGES = 4;
    public static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    public static final int MAX_TOTAL_IMAGE_BYTES = 10 * 1024 * 1024;
    public static final int MAX_REPORT_BYTES = 2 * 1024 * 1024;
    public static final int MAX_CONTACT = 200;

    public FeedbackSubmission {
        if (!"bug".equals(type) && !"general".equals(type))
            throw new IllegalArgumentException(FeedbackText.of("error.type"));
        if (message == null || message.isBlank() || message.length() > MAX_MESSAGE)
            throw new IllegalArgumentException(FeedbackText.of("error.message_length",
                    FeedbackText.number(MAX_MESSAGE)));
        contact = anonymous ? "" : contact == null ? "" : contact.strip();
        if (contact.length() > MAX_CONTACT || contact.contains("\r") || contact.contains("\n"))
            throw new IllegalArgumentException(FeedbackText.of("error.contact", FeedbackText.number(MAX_CONTACT)));
        debugReport = debugReport == null ? "" : debugReport;
        if (!"bug".equals(type) && !debugReport.isEmpty())
            throw new IllegalArgumentException(FeedbackText.of("error.report_type"));
        anonymized = !debugReport.isEmpty() && anonymized;
        if (debugReport.getBytes(StandardCharsets.UTF_8).length > MAX_REPORT_BYTES)
            throw new IllegalArgumentException(FeedbackText.of("error.report_size"));
        images = List.copyOf(images);
        if (images.size() > MAX_IMAGES || images.stream().mapToLong(FeedbackImage::size).sum() > MAX_TOTAL_IMAGE_BYTES)
            throw new IllegalArgumentException(FeedbackText.of("error.images",
                    FeedbackText.number(MAX_IMAGES), FeedbackText.mebibytes(MAX_TOTAL_IMAGE_BYTES)));
    }
}
