package com.babbur.waypointer.catalog;

import com.babbur.waypointer.util.Futures;

/** Failure helpers shared by the catalog classes and the screens that show their results. */
public final class CatalogErrors {
    private CatalogErrors() {
    }

    /** The failure a future wrapped; see {@link Futures#unwrap(Throwable)}. */
    public static Throwable unwrap(Throwable failure) {
        return Futures.unwrap(failure);
    }
}
