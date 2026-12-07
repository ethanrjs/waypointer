package com.babbur.waypointer.config;

import com.babbur.waypointer.util.AsciiStreamCodec;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

public final class WaypointerConfigCodec {

    public static final String MAGIC = "WPC:";
    static final int VERSION = 6;
    private static final int LEGACY_VERSION_5 = 5;
    private static final int LEGACY_VERSION_4 = 4;
    private static final int LEGACY_VERSION_3 = 3;
    private static final int LEGACY_VERSION_2 = 2;
    private static final int LEGACY_VERSION_1 = 1;
    private static final int END = 0;
    private static final int MAX_INFLATED_BYTES = 32 * 1024;

    // Tags without a setting of their own: retired fields that old codes still carry, and the
    // other two encodings of the etherwarp cue. Every live setting's tag is in WaypointerConfig.SETTINGS.
    private static final int SHOW_COMPLETED = 17;
    private static final int CHAT_COORD_SENDER_BLACKLIST = 37;
    private static final int LEGACY_CHECK_FOR_UPDATES = 51;
    private static final int TEMP_DEFAULT_DURATION_MIN = 54;
    private static final int LEGACY_SHARP_WAYPOINT_EDGES = 55;
    private static final int LEGACY_ROUTE_TIMES_ENABLED = 66;
    private static final int LEGACY_SHOW_EXPORT_ROUTE_PREVIEW = 71;
    private static final int ETHERWARP_ALIGNMENT_SOUND = 79;
    private static final int ETHERWARP_ALIGNMENT_SOUND_TYPE = 80;
    private static final int ETHERWARP_ALIGNMENT_SOUND_ID = 96;
    private static final int LEGACY_ENABLE_FEATURE_BLOAT = 99;
    private static final int LEGACY_DIANA_WAYPOINTS_ENABLED = 108;
    private static final Set<Integer> RETIRED_TAGS = Set.of(SHOW_COMPLETED, LEGACY_CHECK_FOR_UPDATES,
            TEMP_DEFAULT_DURATION_MIN, LEGACY_SHARP_WAYPOINT_EDGES, LEGACY_ROUTE_TIMES_ENABLED,
            LEGACY_SHOW_EXPORT_ROUTE_PREVIEW, LEGACY_ENABLE_FEATURE_BLOAT, LEGACY_DIANA_WAYPOINTS_ENABLED);

    /** Settings by tag, in config-code write order. */
    private static final Map<Integer, ConfigSetting<?>> CODED = codedSettings();
    private static final int HIGHEST_TAG = CODED.keySet().stream().mapToInt(Integer::intValue).max().orElseThrow();

    private static Map<Integer, ConfigSetting<?>> codedSettings() {
        Map<Integer, ConfigSetting<?>> coded = new LinkedHashMap<>();
        for (ConfigSetting<?> setting : WaypointerConfig.SETTINGS) {
            if (!setting.coded()) continue;
            int tag = setting.codeTag();
            if (tag <= END || tag > 0xFF || RETIRED_TAGS.contains(tag) || tag == CHAT_COORD_SENDER_BLACKLIST
                    || tag == ETHERWARP_ALIGNMENT_SOUND || tag == ETHERWARP_ALIGNMENT_SOUND_TYPE
                    || coded.put(tag, setting) != null) {
                throw new ExceptionInInitializerError("config code tag " + tag + " of " + setting + " is taken");
            }
        }
        return Collections.unmodifiableMap(coded);
    }

    private WaypointerConfigCodec() {
    }

    public static String encode(WaypointerConfig config) {
        if (config == null) throw new IllegalArgumentException("config is required");
        WaypointerConfig defaults = WaypointerConfig.configCodeBaseline();
        try {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(raw);
            out.writeByte(VERSION);
            writeFields(out, config, defaults);
            out.writeByte(END);
            out.flush();
            return MAGIC + AsciiStreamCodec.encode(deflate(raw.toByteArray()));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to encode Waypointer config", e);
        }
    }

    public static WaypointerConfig decode(String code) {
        String trimmed = code == null ? "" : code.trim();
        if (!trimmed.startsWith(MAGIC)) {
            throw new IllegalArgumentException("Config code must start with " + MAGIC);
        }
        String body = trimmed.substring(MAGIC.length());
        if (body.isEmpty()) {
            throw new IllegalArgumentException("Config code body is empty");
        }
        try {
            byte[] inflated = inflate(AsciiStreamCodec.decode(body));
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(inflated));
            int version = in.readUnsignedByte();
            if (version != LEGACY_VERSION_1
                    && version != LEGACY_VERSION_2
                    && version != LEGACY_VERSION_3
                    && version != LEGACY_VERSION_4
                    && version != LEGACY_VERSION_5
                    && version != VERSION) {
                throw new IllegalArgumentException("Unsupported config code version: " + version);
            }
            WaypointerConfig config = version <= LEGACY_VERSION_4
                    ? WaypointerConfig.legacyConfigCodeDefaults()
                    : WaypointerConfig.configCodeBaseline();
            if (version == LEGACY_VERSION_1) {
                config.setBeaconOpacity(0.8);
            }
            readFields(in, config);
            return config;
        } catch (IOException e) {
            throw new IllegalArgumentException("Malformed config code", e);
        }
    }
    /** Writes every coded setting that differs from {@code defaults}, in table order. */
    private static void writeFields(DataOutputStream out, WaypointerConfig config,
                                    WaypointerConfig defaults) throws IOException {
        for (ConfigSetting<?> setting : CODED.values()) writeField(out, setting, config, defaults);
    }

    private static <T> void writeField(DataOutputStream out, ConfigSetting<T> setting, WaypointerConfig config,
                                       WaypointerConfig defaults) throws IOException {
        T actual = setting.get(config);
        if (setting.codeTag() == ETHERWARP_ALIGNMENT_SOUND_ID) {
            writeEtherwarpSound(out, (String) actual);
            return;
        }
        T fallback = setting.get(defaults);
        int tag = setting.codeTag();
        switch (setting.kind) {
            case BOOLEAN -> writeBoolean(out, tag, (Boolean) actual, (Boolean) fallback);
            case INT, RGB, UINT -> writeInt(out, tag, (Integer) actual, (Integer) fallback);
            case DOUBLE -> writeDouble(out, tag, (Double) actual, (Double) fallback);
            case ENUM -> writeEnum(out, tag, (Enum<?>) actual, (Enum<?>) fallback);
            case STRING, OTHER -> throw new IllegalStateException("no config-code encoding for " + setting);
        }
    }

    /** A preset cue travels as its enum ordinal, any other sound as its ID; no cue is left out. */
    private static void writeEtherwarpSound(DataOutputStream out, String soundId) throws IOException {
        if (soundId.isEmpty()) return;
        WaypointerConfig.EtherwarpAlignmentSound preset = Arrays.stream(
                        WaypointerConfig.EtherwarpAlignmentSound.values())
                .filter(sound -> sound.id().equals(soundId)).findFirst().orElse(null);
        if (preset != null) {
            writeEnum(out, ETHERWARP_ALIGNMENT_SOUND_TYPE, preset, WaypointerConfig.EtherwarpAlignmentSound.OFF);
        } else {
            out.writeByte(ETHERWARP_ALIGNMENT_SOUND_ID);
            out.writeUTF(soundId);
        }
    }

    private static void readFields(DataInputStream in, WaypointerConfig config) throws IOException {
        while (true) {
            int tag = in.readUnsignedByte();
            if (tag == END) return;
            ConfigSetting<?> setting = CODED.get(tag);
            if (setting != null) {
                readField(in, setting, config);
                continue;
            }
            switch (tag) {
                case LEGACY_ROUTE_TIMES_ENABLED, LEGACY_ENABLE_FEATURE_BLOAT, LEGACY_SHARP_WAYPOINT_EDGES,
                     LEGACY_SHOW_EXPORT_ROUTE_PREVIEW, LEGACY_CHECK_FOR_UPDATES,
                     LEGACY_DIANA_WAYPOINTS_ENABLED -> in.readBoolean();
                case SHOW_COMPLETED -> config.setShowCompleted(in.readBoolean());
                case TEMP_DEFAULT_DURATION_MIN -> config.setTempDefaultDurationMin(in.readInt());
                // Codes from before 1.16.0 carried the sender's blocked players; read past them.
                case CHAT_COORD_SENDER_BLACKLIST -> readStringList(in);
                case ETHERWARP_ALIGNMENT_SOUND -> config.setEtherwarpAlignmentSound(
                        in.readBoolean() ? WaypointerConfig.EtherwarpAlignmentSound.EXPERIENCE
                                : WaypointerConfig.EtherwarpAlignmentSound.OFF);
                case ETHERWARP_ALIGNMENT_SOUND_TYPE -> config.setEtherwarpAlignmentSound(readEnum(in,
                        WaypointerConfig.EtherwarpAlignmentSound.values(),
                        WaypointerConfig.EtherwarpAlignmentSound.OFF));
                default -> throw new IllegalArgumentException("Unknown config field tag: " + tag);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void readField(DataInputStream in, ConfigSetting<T> setting, WaypointerConfig config)
            throws IOException {
        Object value = switch (setting.kind) {
            case BOOLEAN -> in.readBoolean();
            case INT, RGB, UINT -> in.readInt();
            case DOUBLE -> in.readDouble();
            case ENUM -> readEnum(in, setting.enumValues(), setting.enumFallback());
            case STRING -> in.readUTF();
            case OTHER -> throw new IllegalStateException("no config-code encoding for " + setting);
        };
        setting.set(config, (T) value);
    }

    private static void writeBoolean(DataOutputStream out, int tag, boolean actual,
                                     boolean defaultValue) throws IOException {
        if (actual == defaultValue) return;
        out.writeByte(tag);
        out.writeBoolean(actual);
    }

    private static void writeInt(DataOutputStream out, int tag, int actual,
                                 int defaultValue) throws IOException {
        if (actual == defaultValue) return;
        out.writeByte(tag);
        out.writeInt(actual);
    }

    private static void writeDouble(DataOutputStream out, int tag, double actual,
                                    double defaultValue) throws IOException {
        if (Double.compare(actual, defaultValue) == 0) return;
        out.writeByte(tag);
        out.writeDouble(actual);
    }

    private static void writeEnum(DataOutputStream out, int tag, Enum<?> actual,
                                  Enum<?> defaultValue) throws IOException {
        if (actual == defaultValue) return;
        out.writeByte(tag);
        out.writeByte(actual.ordinal());
    }

    private static List<String> readStringList(DataInputStream in) throws IOException {
        int size = in.readUnsignedShort();
        ArrayList<String> out = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            out.add(in.readUTF());
        }
        return out;
    }

    private static <E> E readEnum(DataInputStream in, E[] values, E fallback) throws IOException {
        int ordinal = in.readUnsignedByte();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : fallback;
    }

    static List<TaggedField> encodeTaggedFields(WaypointerConfig config) throws IOException {
        if (config == null) throw new IllegalArgumentException("config is required");
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        writeFields(new DataOutputStream(raw), config, WaypointerConfig.configCodeBaseline());
        byte[] bytes = raw.toByteArray();
        TreeMap<Integer, byte[]> sorted = new TreeMap<>();
        int offset = 0;
        while (offset < bytes.length) {
            int tag = bytes[offset++] & 0xFF;
            int length = taggedFieldPayloadLength(tag, bytes, offset);
            if (sorted.put(tag, Arrays.copyOfRange(bytes, offset, offset + length)) != null) {
                throw new IOException("duplicate config field tag " + tag);
            }
            offset += length;
        }
        List<TaggedField> fields = new ArrayList<>(sorted.size());
        for (Map.Entry<Integer, byte[]> entry : sorted.entrySet()) {
            fields.add(new TaggedField(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(fields);
    }

    static WaypointerConfig decodeTaggedFields(List<TaggedField> fields) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        int previous = 0;
        for (TaggedField field : fields) {
            if (field.tag() <= previous || !isActiveFieldTag(field.tag())) {
                throw new IOException("invalid config field ordering or tag " + field.tag());
            }
            validateTaggedFieldPayload(field.tag(), field.value());
            raw.write(field.tag());
            raw.write(field.value());
            previous = field.tag();
        }
        raw.write(END);
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(raw.toByteArray()));
        WaypointerConfig config = WaypointerConfig.configCodeBaseline();
        readFields(input, config);
        if (input.available() != 0) throw new IOException("trailing config field bytes");
        return config;
    }

    /** A tag current builds still write or accept in a V10 config body (retired tags excepted). */
    static boolean isActiveFieldTag(int tag) {
        return tag > END && tag <= HIGHEST_TAG && !RETIRED_TAGS.contains(tag);
    }

    static boolean isRgbFieldTag(int tag) {
        return kindOf(tag) == ConfigSetting.Kind.RGB;
    }

    static boolean isUnsignedIntegerFieldTag(int tag) {
        return kindOf(tag) == ConfigSetting.Kind.UINT;
    }

    static boolean isStringListFieldTag(int tag) {
        return tag == CHAT_COORD_SENDER_BLACKLIST;
    }

    private static ConfigSetting.Kind kindOf(int tag) {
        ConfigSetting<?> setting = CODED.get(tag);
        return setting == null ? null : setting.kind;
    }

    static void validateTaggedFieldPayload(int tag, byte[] value) throws IOException {
        if (!isActiveFieldTag(tag)) throw new IOException("unknown current config field tag " + tag);
        int fixedLength = taggedFieldFixedLength(tag);
        if (fixedLength >= 0) {
            if (value.length != fixedLength) {
                throw new IOException("config field " + tag + " has length " + value.length
                        + ", expected " + fixedLength);
            }
            if (fixedLength == 1 && isBooleanFieldTag(tag)
                    && value[0] != 0 && value[0] != 1) {
                throw new IOException("config field " + tag + " has non-canonical boolean");
            }
            return;
        }
        if ((tag != CHAT_COORD_SENDER_BLACKLIST && tag != ETHERWARP_ALIGNMENT_SOUND_ID)
                || taggedFieldPayloadLength(tag, value, 0) != value.length) {
            throw new IOException("malformed variable-length config field " + tag);
        }
    }

    private static int taggedFieldPayloadLength(int tag, byte[] bytes, int offset)
            throws IOException {
        int fixedLength = taggedFieldFixedLength(tag);
        if (fixedLength >= 0) {
            requireAvailable(bytes, offset, fixedLength);
            return fixedLength;
        }
        if (tag == ETHERWARP_ALIGNMENT_SOUND_ID) {
            int length = readUnsignedShort(bytes, offset);
            requireAvailable(bytes, offset + Short.BYTES, length);
            return Short.BYTES + length;
        }
        if (tag != CHAT_COORD_SENDER_BLACKLIST) {
            throw new IOException("unsupported config field tag " + tag);
        }
        int cursor = offset;
        int count = readUnsignedShort(bytes, cursor);
        cursor += Short.BYTES;
        for (int index = 0; index < count; index++) {
            int length = readUnsignedShort(bytes, cursor);
            cursor += Short.BYTES;
            requireAvailable(bytes, cursor, length);
            cursor += length;
        }
        return cursor - offset;
    }

    /** Payload length of a fixed-size field, -1 for variable-length ones, -2 for unknown tags. */
    private static int taggedFieldFixedLength(int tag) {
        if (tag == CHAT_COORD_SENDER_BLACKLIST || tag == ETHERWARP_ALIGNMENT_SOUND_ID) return -1;
        if (tag == ETHERWARP_ALIGNMENT_SOUND || tag == ETHERWARP_ALIGNMENT_SOUND_TYPE) return 1;
        ConfigSetting.Kind kind = kindOf(tag);
        if (kind == null) return isActiveFieldTag(tag) ? 1 : -2;
        return switch (kind) {
            case DOUBLE -> Double.BYTES;
            case INT, RGB, UINT -> Integer.BYTES;
            case BOOLEAN, ENUM -> 1;
            case STRING, OTHER -> -1;
        };
    }

    private static boolean isBooleanFieldTag(int tag) {
        return tag == ETHERWARP_ALIGNMENT_SOUND || kindOf(tag) == ConfigSetting.Kind.BOOLEAN;
    }

    private static int readUnsignedShort(byte[] bytes, int offset) throws IOException {
        requireAvailable(bytes, offset, Short.BYTES);
        return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
    }

    private static void requireAvailable(byte[] bytes, int offset, int length) throws IOException {
        if (offset < 0 || length < 0 || offset > bytes.length - length) {
            throw new IOException("truncated config field payload");
        }
    }

    static record TaggedField(int tag, byte[] value) {
        TaggedField {
            if (value == null) throw new IllegalArgumentException("null config field value");
            value = value.clone();
        }

        @Override
        public byte[] value() {
            return value.clone();
        }
    }

    private static byte[] deflate(byte[] input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length);
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
        try (DeflaterOutputStream deflaterOut = new DeflaterOutputStream(out, deflater)) {
            deflaterOut.write(input);
        } finally {
            deflater.end();
        }
        return out.toByteArray();
    }

    private static byte[] inflate(byte[] input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length * 2);
        Inflater inflater = new Inflater(true);
        try (InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(input), inflater)) {
            byte[] buffer = new byte[512];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
                if (out.size() > MAX_INFLATED_BYTES) {
                    throw new IllegalArgumentException("Config code is too large");
                }
            }
        } finally {
            inflater.end();
        }
        return out.toByteArray();
    }
}
