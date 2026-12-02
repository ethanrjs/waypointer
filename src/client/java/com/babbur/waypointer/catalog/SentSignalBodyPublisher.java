package com.babbur.waypointer.catalog;

import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Passes the delegate's bytes through untouched and runs {@code onSent} once, after the HTTP
 * client has taken the last byte of the body. A request the client re-sends subscribes again;
 * the signal still fires only for the first complete hand-off.
 */
final class SentSignalBodyPublisher implements HttpRequest.BodyPublisher {
    private final HttpRequest.BodyPublisher delegate;
    private final Runnable onSent;
    private final AtomicBoolean signalled = new AtomicBoolean();

    SentSignalBodyPublisher(HttpRequest.BodyPublisher delegate, Runnable onSent) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.onSent = Objects.requireNonNull(onSent, "onSent");
    }

    @Override
    public long contentLength() {
        return delegate.contentLength();
    }

    @Override
    public void subscribe(Flow.Subscriber<? super ByteBuffer> subscriber) {
        delegate.subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscriber.onSubscribe(subscription);
            }

            @Override
            public void onNext(ByteBuffer item) {
                subscriber.onNext(item);
            }

            @Override
            public void onError(Throwable throwable) {
                subscriber.onError(throwable);
            }

            @Override
            public void onComplete() {
                subscriber.onComplete();
                if (!signalled.compareAndSet(false, true)) return;
                try {
                    onSent.run();
                } catch (RuntimeException ignored) {
                    // Progress display only; it must never disturb the request itself.
                }
            }
        });
    }
}
