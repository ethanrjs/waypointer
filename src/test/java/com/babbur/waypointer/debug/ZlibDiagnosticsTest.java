package com.babbur.waypointer.debug;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZlibDiagnosticsTest {

    @Test
    void bothCatalogChecksPassWhateverZlibRunsThem() {
        ZlibDiagnostics.Report report = ZlibDiagnostics.report();
        assertTrue(report.classicRouteCheck().accepted(), report.classicRouteCheck().failure());
        assertTrue(report.ownRouteCheck().accepted(), report.ownRouteCheck().failure());
        assertFalse(report.fingerprint().startsWith("failed"));
    }

    @Test
    void findsZlibInProcessMaps() {
        assertEquals("/usr/lib/libz.so.1.3.1.zlib-ng", ZlibDiagnostics.zlibPath(
                "7f0-7f1 r-xp 00000000 00:1b 123   /usr/lib/libz.so.1.3.1.zlib-ng"));
        assertNull(ZlibDiagnostics.zlibPath("7f0-7f1 r-xp 00000000 00:1b 123   /usr/lib/libzip.so"));
        assertNull(ZlibDiagnostics.zlibPath("7f0-7f1 rw-p 00000000 00:00 0"));
    }
}
