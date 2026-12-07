package com.babbur.waypointer.core;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A typed per-route cache slot for layers above core (resolved styles, skip fades). Each owner
 * declares one constant; the route only stores the value.
 */
public final class GroupAttachment<T> {
    private static final AtomicInteger NEXT_SLOT = new AtomicInteger();

    private final int slot = NEXT_SLOT.getAndIncrement();
    private final Class<T> type;

    public GroupAttachment(Class<T> type) {
        this.type = Objects.requireNonNull(type);
    }

    /** What is attached to {@code group}, or null. */
    public T get(WaypointGroup group) {
        return type.cast(group.attachment(slot));
    }

    public void set(WaypointGroup group, T value) {
        group.attach(slot, value);
    }
}
