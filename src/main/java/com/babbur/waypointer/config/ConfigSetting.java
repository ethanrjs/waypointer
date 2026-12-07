package com.babbur.waypointer.config;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * One persisted field of {@link WaypointerConfig} and everything that treats settings in bulk:
 * copying, Reset to defaults, Disable all, config codes and appearance styles. The table in
 * {@link WaypointerConfig#SETTINGS} lists every field once, so none of those can miss a setting.
 *
 * @param <T> the value type; primitives are boxed
 */
final class ConfigSetting<T> {

    /** How a value is stored and how it travels in config codes. */
    enum Kind {
        BOOLEAN,
        /** A signed 32-bit integer. */
        INT,
        /** A 24-bit RGB colour; V10 config bodies carry three bytes. */
        RGB,
        /** A non-negative integer; V10 config bodies carry a varint. */
        UINT,
        DOUBLE,
        ENUM,
        STRING,
        /** Collections and arrays: copied and reset, never coded or styled. */
        OTHER
    }

    final String name;
    final Kind kind;
    private final Class<T> type;
    private final Function<WaypointerConfig, T> field;
    private final BiConsumer<WaypointerConfig, T> setField;
    private final Copier copier;
    private Function<WaypointerConfig, T> getter;
    private BiConsumer<WaypointerConfig, T> setter;
    private Predicate<String> styleValueCheck = value -> true;
    private int codeTag = -1;
    private boolean style;
    private Consumer<WaypointerConfig> disabler;
    private boolean keptOnReset;
    private T enumFallback;

    /** Copies one field from {@code from} into {@code to}, as deep as the value needs. */
    interface Copier {
        void copy(WaypointerConfig to, WaypointerConfig from);
    }

    private ConfigSetting(String name, Kind kind, Class<T> type, Function<WaypointerConfig, T> field,
                          BiConsumer<WaypointerConfig, T> setField, Copier copier) {
        this.name = name;
        this.kind = kind;
        this.type = type;
        this.field = field;
        this.setField = setField;
        this.copier = copier != null ? copier
                : field == null ? null : (to, from) -> setField.accept(to, field.apply(from));
        this.getter = field;
        // Disable all turns every toggle off unless a setting says otherwise.
        if (kind == Kind.BOOLEAN) disableTo(type.cast(Boolean.FALSE));
    }

    static <T> ConfigSetting<T> of(String name, Kind kind, Class<T> type,
                                   Function<WaypointerConfig, T> field, BiConsumer<WaypointerConfig, T> setField) {
        return new ConfigSetting<>(name, kind, type, field, setField, null);
    }

    /** A field whose value is a collection or array: {@code copier} copies it deeply. */
    static ConfigSetting<Object> other(String name, Function<WaypointerConfig, Object> field,
                                       BiConsumer<WaypointerConfig, Object> setField, Copier copier) {
        return new ConfigSetting<>(name, Kind.OTHER, Object.class, field, setField, copier);
    }

    /** A setting reached only through its getter and setter, such as the default paint, which spans several fields. */
    static <T> ConfigSetting<T> derived(String name, Kind kind, Class<T> type) {
        return new ConfigSetting<>(name, kind, type, null, null, null);
    }

    /** The public getter (which normalises what was loaded) and setter (which clamps and saves). */
    ConfigSetting<T> api(Function<WaypointerConfig, T> getter, BiConsumer<WaypointerConfig, T> setter) {
        this.getter = Objects.requireNonNull(getter);
        this.setter = Objects.requireNonNull(setter);
        return this;
    }

    /** Travels in config codes under {@code tag}; shared settings are exactly the coded ones. */
    ConfigSetting<T> code(int tag) {
        this.codeTag = tag;
        return this;
    }

    /** Can be set per zone, route or waypoint as an appearance style property. */
    ConfigSetting<T> style() {
        this.style = true;
        return this;
    }

    /** Style values this setter would accept but that must be refused anyway. */
    ConfigSetting<T> styleValues(Predicate<String> check) {
        this.styleValueCheck = check;
        return this;
    }

    /** What Disable all sets. */
    ConfigSetting<T> disableTo(T value) {
        this.disabler = config -> setField.accept(config, value);
        return this;
    }

    /** What Disable all does, for a setting it cannot simply assign. */
    ConfigSetting<T> disableWith(Consumer<WaypointerConfig> action) {
        this.disabler = Objects.requireNonNull(action);
        return this;
    }

    /** Disable all leaves it alone (a placement, not a feature toggle). */
    ConfigSetting<T> keptOnDisableAll() {
        this.disabler = null;
        return this;
    }

    /** Reset to defaults leaves it alone. */
    ConfigSetting<T> keptOnReset() {
        this.keptOnReset = true;
        return this;
    }

    /** The value a config code's out-of-range enum ordinal reads as. */
    ConfigSetting<T> enumFallback(T value) {
        this.enumFallback = value;
        return this;
    }

    int codeTag() {
        return codeTag;
    }

    boolean coded() {
        return codeTag >= 0;
    }

    boolean styled() {
        return style;
    }

    boolean copied() {
        return copier != null;
    }

    boolean resets() {
        return copier != null && !keptOnReset;
    }

    /** The field as stored, before the getter normalises it; null for settings without one field. */
    T stored(WaypointerConfig config) {
        return field == null ? null : field.apply(config);
    }

    /** Writes the field as loading a saved file does: no clamping and no save. */
    void store(WaypointerConfig config, T value) {
        if (setField == null) throw new UnsupportedOperationException(name + " has no single field");
        setField.accept(config, value);
    }

    T get(WaypointerConfig config) {
        return getter.apply(config);
    }

    void set(WaypointerConfig config, T value) {
        setter.accept(config, value);
    }

    void copy(WaypointerConfig to, WaypointerConfig from) {
        if (copier != null) copier.copy(to, from);
    }

    void disable(WaypointerConfig config) {
        if (disabler != null) disabler.accept(config);
    }

    boolean disables() {
        return disabler != null;
    }

    T enumFallback() {
        return enumFallback;
    }

    @SuppressWarnings("unchecked")
    T[] enumValues() {
        return type.getEnumConstants();
    }

    /** The canonical text of a value: {@code 0.5}, never {@code 0.50}. */
    String format(T value) {
        return value instanceof Enum<?> constant ? constant.name() : String.valueOf(value);
    }

    /** Reads style text; throws {@link IllegalArgumentException} for text this setting cannot hold. */
    T parse(String text) {
        if (text == null || !styleValueCheck.test(text)) throw new IllegalArgumentException(name);
        Object value = switch (kind) {
            case BOOLEAN -> {
                if (!text.equals("true") && !text.equals("false")) throw new IllegalArgumentException(name);
                yield Boolean.parseBoolean(text);
            }
            case INT, RGB, UINT -> Integer.parseInt(text);
            case DOUBLE -> {
                double number = Double.parseDouble(text);
                if (!Double.isFinite(number)) throw new IllegalArgumentException(name);
                yield number;
            }
            case ENUM -> enumConstant(text);
            case STRING -> text;
            case OTHER -> throw new IllegalArgumentException(name);
        };
        return type.cast(value);
    }

    private Object enumConstant(String text) {
        for (T constant : enumValues()) {
            if (((Enum<?>) constant).name().equals(text)) return constant;
        }
        throw new IllegalArgumentException(name);
    }

    @Override
    public String toString() {
        return name;
    }
}
