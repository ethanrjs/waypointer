package com.babbur.waypointer.feedback;

import com.babbur.waypointer.update.WaypointerUserAgent;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class FeedbackClient {
    public static final URI ENDPOINT = URI.create("https://waypointermod.com/api/feedback");

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    /** Up to 10 MiB of images on a slow upload. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER).build();

    @FunctionalInterface
    interface Transport { CompletableFuture<Integer> send(HttpRequest request); }
    private final Transport transport;

    public FeedbackClient() {
        this(request -> HTTP.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .thenApply(HttpResponse::statusCode));
    }

    FeedbackClient(Transport transport) { this.transport = transport; }

    public CompletableFuture<Void> send(FeedbackSubmission submission) {
        return CompletableFuture.supplyAsync(() -> request(submission))
                .thenCompose(transport::send).thenAccept(status -> {
                    if (status != 201) throw new IllegalStateException(FeedbackText.of(switch (status) {
                        case 429 -> "error.rate_limited";
                        case 413 -> "error.too_large";
                        case 400, 422 -> "error.rejected";
                        default -> "error.unconfirmed";
                    }));
                });
    }

    static HttpRequest request(FeedbackSubmission submission) {
        String boundary = "Waypointer-" + UUID.randomUUID();
        // Sized up front: growing from the default by doubling copies megabytes of images several times.
        long expected = 4096L + 3L * submission.message().length() + 3L * submission.debugReport().length();
        for (FeedbackImage image : submission.images()) expected += image.bytes().length + 512L;
        Body body = new Body((int) Math.min(expected, Integer.MAX_VALUE - 8));
        field(body, boundary, "type", submission.type());
        field(body, boundary, "message", submission.message());
        field(body, boundary, "anonymous", Boolean.toString(submission.anonymous()));
        field(body, boundary, "anonymized", Boolean.toString(submission.anonymized()));
        if (!submission.anonymous() && !submission.contact().isEmpty())
            field(body, boundary, "contact", submission.contact());
        if (!submission.debugReport().isEmpty())
            field(body, boundary, "debugReport", submission.debugReport());
        for (int i = 0; i < submission.images().size(); i++) {
            FeedbackImage image = submission.images().get(i);
            file(body, boundary, "images", "image-" + (i + 1) + "." + image.extension(),
                    image.mimeType(), image.bytes());
        }
        text(body, "--" + boundary + "--\r\n");
        return HttpRequest.newBuilder(ENDPOINT).timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Accept", "application/json")
                .header("User-Agent", WaypointerUserAgent.value())
                .POST(body.publisher()).build();
    }

    /** A buffer that is sent as it is, without the copy {@code toByteArray} makes. */
    private static final class Body extends ByteArrayOutputStream {
        Body(int size) {
            super(size);
        }

        HttpRequest.BodyPublisher publisher() {
            return HttpRequest.BodyPublishers.ofByteArray(buf, 0, count);
        }
    }

    private static void field(ByteArrayOutputStream body, String boundary, String name, String value) {
        text(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n");
        text(body, value);
        text(body, "\r\n");
    }

    private static void file(ByteArrayOutputStream body, String boundary, String name,
                             String filename, String contentType, byte[] bytes) {
        text(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name
                + "\"; filename=\"" + filename + "\"\r\nContent-Type: " + contentType + "\r\n\r\n");
        body.writeBytes(bytes);
        text(body, "\r\n");
    }

    private static void text(ByteArrayOutputStream body, String value) {
        body.writeBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
