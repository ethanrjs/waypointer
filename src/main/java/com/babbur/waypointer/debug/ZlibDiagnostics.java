package com.babbur.waypointer.debug;

import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Which zlib Java is using, as far as it can be told, for the debug report (issue #199). Java does
 * not expose zlib's version, so this fingerprints what it outputs and compares it with classic zlib.
 */
public final class ZlibDiagnostics {

    /** Classic zlib's level 9 raw deflate of {@link #sample()}. */
    static final String CLASSIC_FINGERPRINT = "2204 bytes, crc 95a3ab56";

    /** {@link #sampleRoute()} as a catalog route written with classic zlib. */
    static final String CLASSIC_CATALOG_ROUTE = "WP:h0^)^()ZP0d-'*3>06o)Zj9S\"GHi%5^=HB//xP1riVSO!*F0k'2?>BuFQJ5yF[&\"&w{3]bi}5i5dnRKj9I4|S0D{N9wdr~~Jj9fn|S0#yP94Ir#qUD/a|'>K(}O0>H{6%H+g-3*|26k~~?{}(zrb&T(zRt:[j}K{$>ta:cCShs9o]Wj}M4m=taNADi>Fy}|j:n}v=Tj}wroc}}!=!!";

    private ZlibDiagnostics() {}

    /** Whether a catalog route decoded; {@code failure} says why not. */
    public record RouteCheck(boolean accepted, String failure) {
        static final RouteCheck ACCEPTED = new RouteCheck(true, "");
    }

    /** How far the zlib libraries the process loaded could be read. */
    public enum LibraryScan {
        /** Only Linux lists them ({@code /proc/self/maps}). */
        NOT_LINUX,
        UNREADABLE,
        LISTED
    }

    /** The zlib libraries loaded, by file name; empty when Java uses its own copy. */
    public record Libraries(LibraryScan scan, List<String> names) {
        public Libraries {
            names = List.copyOf(names);
        }
    }

    /** {@code LD_PRELOAD}, which can swap in another zlib. */
    public enum Preload { NOT_SET, WITH_ZLIB, WITHOUT_ZLIB }

    public record Report(String fingerprint, boolean classic, Libraries libraries, Preload preload,
                         boolean sameCatalogText, RouteCheck classicRouteCheck, RouteCheck ownRouteCheck) {}

    public static Report report() {
        String fingerprint = fingerprint();
        String own = null;
        try {
            own = WaypointCodec.encodeCatalog(List.of(sampleRoute()));
        } catch (RuntimeException ignored) {
            // Reported below as a failed check.
        }
        return new Report(fingerprint, CLASSIC_FINGERPRINT.equals(fingerprint), loadedLibraries(), preload(),
                CLASSIC_CATALOG_ROUTE.equals(own), check(CLASSIC_CATALOG_ROUTE), check(own));
    }

    static String fingerprint() {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(bytes, deflater)) {
            out.write(sample());
        } catch (IOException failure) {
            return "failed: " + failure.getMessage();
        } finally {
            deflater.end();
        }
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray());
        return bytes.size() + " bytes, crc " + Long.toHexString(crc.getValue());
    }

    /** Text with repeats and noise, so match finding and lazy matching both affect the output. */
    private static byte[] sample() {
        byte[] out = new byte[6000];
        int x = 12345;
        for (int i = 0; i < out.length; i++) {
            x = x * 1103515245 + 12345;
            out[i] = (byte) ((i / 64) % 3 != 0 ? 97 + ((x >>> 16) % 9) : (i % 64) + 32);
        }
        return out;
    }

    static WaypointGroup sampleRoute() {
        WaypointGroup group = new WaypointGroup("zlib-check", "Zlib check", "hub");
        for (int i = 0; i < 24; i++) {
            group.add(Waypoint.at(i * 37 % 211 - 90, 60 + i * 13 % 40, i * 53 % 307 - 150)
                    .withName(i % 3 == 0 ? "Stop " + i : ""));
        }
        return group;
    }

    private static RouteCheck check(String code) {
        try {
            WaypointCodec.decodeCanonicalV9(code);
            return RouteCheck.ACCEPTED;
        } catch (RuntimeException failure) {
            return new RouteCheck(false, String.valueOf(failure.getMessage()));
        }
    }

    /** File names only; the folders could name the player. */
    private static Libraries loadedLibraries() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux")) {
            return new Libraries(LibraryScan.NOT_LINUX, List.of());
        }
        try (var lines = Files.lines(Path.of("/proc/self/maps"))) {
            TreeSet<String> names = new TreeSet<>();
            lines.map(ZlibDiagnostics::zlibPath).filter(path -> path != null).distinct()
                    .forEach(path -> names.add(realName(path)));
            return new Libraries(LibraryScan.LISTED, List.copyOf(names));
        } catch (IOException | RuntimeException failure) {
            return new Libraries(LibraryScan.UNREADABLE, List.of());
        }
    }

    static String zlibPath(String mapsLine) {
        int slash = mapsLine.indexOf('/');
        if (slash < 0) return null;
        String path = mapsLine.substring(slash);
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.startsWith("libz.so") || name.startsWith("libz-ng") ? path : null;
    }

    private static String realName(String path) {
        try {
            return Path.of(path).toRealPath().getFileName().toString();
        } catch (IOException | RuntimeException failure) {
            return path.substring(path.lastIndexOf('/') + 1);
        }
    }

    private static Preload preload() {
        String preload = System.getenv("LD_PRELOAD");
        if (preload == null || preload.isBlank()) return Preload.NOT_SET;
        return preload.contains("libz") ? Preload.WITH_ZLIB : Preload.WITHOUT_ZLIB;
    }
}
