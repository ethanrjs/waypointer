package com.babbur.waypointer.codec;

/** Text that is not a route code of any format Waypointer reads. */
final class UnrecognizedShareException extends IllegalArgumentException {
    UnrecognizedShareException(String message) {
        super(message);
    }
}
