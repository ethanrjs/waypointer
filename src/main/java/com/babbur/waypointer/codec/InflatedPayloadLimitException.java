package com.babbur.waypointer.codec;

import java.io.IOException;

/** A compressed payload that unpacks to more bytes than its format allows. */
final class InflatedPayloadLimitException extends IOException {
    InflatedPayloadLimitException(int maxOutputBytes) {
        super("inflated payload exceeds " + maxOutputBytes + " bytes");
    }
}
