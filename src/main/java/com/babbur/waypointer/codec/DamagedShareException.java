package com.babbur.waypointer.codec;

/** A Waypointer code that no longer decodes: cut off, or changed on the way. */
final class DamagedShareException extends IllegalArgumentException {
    DamagedShareException(String message, Throwable cause) {
        super(message, cause);
    }
}
