package com.babbur.waypointer.screen.settings;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.util.HexColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;

public final class Setting {

    public enum Store { MAIN, DUNGEON, NONE }

    public enum Kind { BOOL, NUMBER, TEXT, COLOR, ENUM, ACTION, HIDDEN }

    /** How much a setting costs in frame time; shown as a translated chip and word. */
    public enum Impact {
        HIGH,
        MEDIUM,
        LOW;

        public String wordTranslationKey() {
            return "waypointer.settings.impact." + name().toLowerCase(Locale.ROOT) + ".word";
        }

        public String chipTranslationKey() {
            return "waypointer.settings.impact." + name().toLowerCase(Locale.ROOT) + ".chip";
        }
    }

    /** One choice of an enum setting; its text is the translation of {@link #enumOptionTranslationKey}. */
    public record EnumOption(String id, Object value) {
        public EnumOption {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("enum option id must not be blank");
            }
        }
    }

    @FunctionalInterface
    public interface Getter { Object get(WaypointerConfig config, DungeonConfig dungeon); }

    @FunctionalInterface
    public interface Setter { void set(WaypointerConfig config, DungeonConfig dungeon, Object value); }

    @FunctionalInterface
    public interface EnabledWhen { boolean test(WaypointerConfig config, DungeonConfig dungeon); }

    private final String id;
    private final Store store;
    private final Kind kind;
    private final Getter getter;
    private final Setter setter;

    private Impact impact;
    private List<String> aliases = new ArrayList<>();
    private List<EnumOption> enumOptions = List.of();
    private List<String> buttonKeys = List.of();
    private EnabledWhen enabledWhen;
    private boolean localOnly;
    private boolean described;
    private double minimum = Double.NEGATIVE_INFINITY;
    private double maximum = Double.POSITIVE_INFINITY;
    private boolean wholeNumber;
    private NumberDisplay numberDisplay;
    private Predicate<String> textValidator;
    private Getter displayGetter;
    private boolean affectsOtherSettings;

    private record NumberDisplay(double value, String translationKey) {
    }

    private Setting(String id, Store store, Kind kind, Getter getter, Setter setter) {
        this.id = id;
        this.store = store;
        this.kind = kind;
        this.getter = getter;
        this.setter = setter;
        aliases(id.replaceAll("([a-z])([A-Z])", "$1 $2"));
    }

    public static Setting bool(String id, Store store, Getter getter, Setter setter) {
        return new Setting(id, store, Kind.BOOL, getter, setter);
    }

    public static Setting number(String id, Store store, Getter getter, Setter setter) {
        return new Setting(id, store, Kind.NUMBER, getter, setter);
    }

    public static Setting text(String id, Store store, Predicate<String> validator, Getter getter, Setter setter) {
        Setting setting = new Setting(id, store, Kind.TEXT, getter, setter);
        setting.textValidator = validator;
        return setting;
    }

    public boolean acceptsText(String value) {
        return kind == Kind.TEXT && textValidator.test(value);
    }

    /** A colour; its picker is titled by {@link #colorPickerTitleTranslationKey()}. */
    public static Setting color(String id, Store store, Getter getter, Setter setter) {
        return new Setting(id, store, Kind.COLOR, getter, setter).aliases("color", "colour", "hex");
    }

    public static Setting enumCycle(String id, Store store, List<EnumOption> options, Getter getter, Setter setter) {
        Setting out = new Setting(id, store, Kind.ENUM, getter, setter);
        out.enumOptions = List.copyOf(options);
        return out;
    }

    public static Setting action(String id) {
        return new Setting(id, Store.NONE, Kind.ACTION, null, null);
    }

    public static Setting hidden(String id, Getter getter, Setter setter) {
        return new Setting(id, Store.MAIN, Kind.HIDDEN, getter, setter);
    }

    /** The setting has a description, the translation of {@link #tooltipTranslationKey()}. */
    public Setting described() {
        described = true;
        return this;
    }

    public boolean hasTooltip() { return described; }

    public Setting impact(Impact impact) {
        this.impact = impact;
        return aliases("performance", impact.name().toLowerCase(Locale.ROOT));
    }

    public Setting aliases(String... extra) {
        for (String alias : extra) {
            String normalized = alias == null ? "" : alias.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty() && !aliases.contains(normalized)) aliases.add(normalized);
        }
        return this;
    }

    public Setting enabledWhen(EnabledWhen predicate) {
        this.enabledWhen = predicate;
        return this;
    }

    /**
     * The value the control shows when it differs from the stored one, for example a style that the
     * renderer substitutes while the stored choice is unavailable.
     */
    public Setting displayedAs(Getter display) {
        this.displayGetter = display;
        return this;
    }

    /** Changing this setting changes other settings, so every visible control must redraw. */
    public Setting affectsOtherSettings() {
        affectsOtherSettings = true;
        return this;
    }

    public boolean affectsOther() { return affectsOtherSettings; }

    public Setting localOnly() {
        localOnly = true;
        return this;
    }

    public boolean isLocalOnly() { return localOnly; }

    /** An action's buttons, by the translation keys of their labels, in order. */
    public Setting buttons(List<String> translationKeys) {
        buttonKeys = List.copyOf(translationKeys);
        return this;
    }

    public Setting range(double minimum, double maximum) {
        if (kind != Kind.NUMBER || !Double.isFinite(minimum) || Double.isNaN(maximum)
                || maximum < minimum) {
            throw new IllegalArgumentException("invalid numeric range for " + id);
        }
        this.minimum = minimum;
        this.maximum = maximum;
        return this;
    }

    public Setting wholeNumber() {
        if (kind != Kind.NUMBER) throw new IllegalStateException(id + " is not numeric");
        wholeNumber = true;
        return this;
    }

    /** Shows {@code value} as the translation of {@code translationKey}, for example -1 as "All". */
    public Setting numberDisplay(double value, String translationKey) {
        if (kind != Kind.NUMBER || !Double.isFinite(value)
                || translationKey == null || translationKey.isBlank()) {
            throw new IllegalArgumentException("invalid number display for " + id);
        }
        numberDisplay = new NumberDisplay(value, translationKey);
        return this;
    }

    public String id() { return id; }
    public Store store() { return store; }
    public Kind kind() { return kind; }
    public Impact impact() { return impact; }
    public List<String> aliases() { return List.copyOf(aliases); }
    public List<EnumOption> enumOptions() { return enumOptions; }
    public List<String> buttonKeys() { return buttonKeys; }
    public double minimum() { return minimum; }
    public double maximum() { return maximum; }
    public boolean requiresWholeNumber() { return wholeNumber; }

    public boolean hasNumberDisplay(Object value) {
        return kind == Kind.NUMBER && numberDisplay != null && value instanceof Number number
                && Double.compare(number.doubleValue(), numberDisplay.value()) == 0;
    }

    public String numberDisplayTranslationKey() {
        return numberDisplay == null ? "" : numberDisplay.translationKey();
    }

    public Double numberDisplayValue() {
        return numberDisplay == null ? null : numberDisplay.value();
    }

    public boolean acceptsNumber(double value) {
        return kind == Kind.NUMBER
                && Double.isFinite(value)
                && value >= minimum
                && value <= maximum
                && (!wholeNumber || value == Math.rint(value));
    }

    public String labelTranslationKey() {
        return "waypointer.settings.setting." + id + ".label";
    }

    public String tooltipTranslationKey() {
        return "waypointer.settings.setting." + id + ".tooltip";
    }

    public String colorPickerTitleTranslationKey() {
        return "waypointer.settings.setting." + id + ".color_picker_title";
    }

    public String enumOptionTranslationKey(int index) {
        return "waypointer.settings.setting." + id + ".option." + enumOptions.get(index).id();
    }

    public Object get(WaypointerConfig config, DungeonConfig dungeon) {
        return getter == null ? null : getter.get(config, dungeon);
    }

    /**
     * The value in effect: the stored value unless {@link #displayedAs} says what the mod uses in
     * its place. Controls and the debug report show this one.
     */
    public Object displayed(WaypointerConfig config, DungeonConfig dungeon) {
        return displayGetter == null ? get(config, dungeon) : displayGetter.get(config, dungeon);
    }

    public void set(WaypointerConfig config, DungeonConfig dungeon, Object value) {
        if (setter != null) setter.set(config, dungeon, value);
    }

    public boolean isEnabled(WaypointerConfig config, DungeonConfig dungeon) {
        return enabledWhen == null || enabledWhen.test(config, dungeon);
    }

    public Object defaultValue(WaypointerConfig defaults, DungeonConfig dungeonDefaults) {
        return get(defaults, dungeonDefaults);
    }

    public boolean isModified(WaypointerConfig live, DungeonConfig dungeonLive,
                              WaypointerConfig defaults, DungeonConfig dungeonDefaults) {
        if (store == Store.NONE) return false;
        return !Objects.equals(get(live, dungeonLive), get(defaults, dungeonDefaults));
    }

    /**
     * The value in a language-neutral form for logs and the debug report: numbers, {@code #RRGGBB},
     * {@code true}/{@code false} and enum option IDs. Screens show {@code SettingsText.localizedValue}.
     */
    public String formatValue(Object value) {
        return formatValue(kind, value, enumOptions);
    }

    public static String formatValue(Kind kind, Object value, List<EnumOption> options) {
        if (value == null) return "";
        return switch (kind) {
            case BOOL -> String.valueOf(Boolean.TRUE.equals(value));
            case NUMBER -> stripTrailingZeros(((Number) value).doubleValue());
            case COLOR -> HexColor.format(((Number) value).intValue());
            case ENUM -> {
                for (EnumOption option : options) {
                    if (Objects.equals(option.value(), value)) yield option.id();
                }
                yield String.valueOf(value);
            }
            case TEXT, ACTION, HIDDEN -> String.valueOf(value);
        };
    }

    static String stripTrailingZeros(double v) {
        if (v == Math.floor(v)) {
            return String.format(Locale.ROOT, "%.0f", v);
        }
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
