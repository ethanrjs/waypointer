package com.babbur.waypointer.i18n;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CLDR plural categories for whole counts, for the languages Waypointer ships translations for.
 * A count key is {@code <base>.<category>}, for example {@code waypointer.count.route.few}.
 * Catalogs written before categories existed have only {@code .one} and {@code .many}, where
 * {@code .many} meant "not one"; {@link #keys} falls back to those, so they keep working.
 */
public final class PluralRules {

    public enum Category {
        ZERO, ONE, TWO, FEW, MANY, OTHER;

        public String suffix() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final String COUNT_PREFIX = "waypointer.count.";
    private static final Pattern COUNT_KEY = Pattern.compile(
            Pattern.quote(COUNT_PREFIX) + "([a-z0-9_]+)\\.(zero|one|two|few|many|other)");

    private static final LongFunction<Category> ONE_IS_ONE = n -> n == 1 ? Category.ONE : Category.OTHER;
    private static final LongFunction<Category> ZERO_AND_ONE_ARE_ONE =
            n -> n == 0 || n == 1 ? Category.ONE : Category.OTHER;
    private static final LongFunction<Category> NO_PLURAL = n -> Category.OTHER;

    /** Rules by language (the part of the Minecraft locale code before the underscore). */
    private static final Map<String, LongFunction<Category>> RULES = Map.ofEntries(
            // No plural forms.
            Map.entry("ja", NO_PLURAL), Map.entry("ko", NO_PLURAL), Map.entry("zh", NO_PLURAL),
            Map.entry("lzh", NO_PLURAL), Map.entry("th", NO_PLURAL), Map.entry("lo", NO_PLURAL),
            Map.entry("vi", NO_PLURAL), Map.entry("id", NO_PLURAL), Map.entry("ms", NO_PLURAL),
            Map.entry("zlm", NO_PLURAL), Map.entry("yo", NO_PLURAL), Map.entry("ig", NO_PLURAL),
            Map.entry("jbo", NO_PLURAL), Map.entry("sah", NO_PLURAL), Map.entry("tok", NO_PLURAL),
            // 0 and 1 are singular.
            Map.entry("fr", ZERO_AND_ONE_ARE_ONE), Map.entry("hi", ZERO_AND_ONE_ARE_ONE),
            Map.entry("fa", ZERO_AND_ONE_ARE_ONE), Map.entry("kn", ZERO_AND_ONE_ARE_ONE),
            Map.entry("hy", ZERO_AND_ONE_ARE_ONE),
            // East Slavic.
            Map.entry("ru", PluralRules::eastSlavic), Map.entry("uk", PluralRules::eastSlavic),
            Map.entry("be", PluralRules::eastSlavic), Map.entry("rpr", PluralRules::eastSlavic),
            Map.entry("ry", PluralRules::eastSlavic), Map.entry("hal", PluralRules::eastSlavic),
            // West and South Slavic.
            Map.entry("pl", PluralRules::polish), Map.entry("szl", PluralRules::polish),
            Map.entry("cs", PluralRules::czech), Map.entry("sk", PluralRules::czech),
            Map.entry("hr", PluralRules::bosnianCroatianSerbian),
            Map.entry("bs", PluralRules::bosnianCroatianSerbian),
            Map.entry("sr", PluralRules::bosnianCroatianSerbian),
            Map.entry("sl", PluralRules::slovenian), Map.entry("mk", PluralRules::macedonian),
            // Baltic.
            Map.entry("lt", PluralRules::lithuanian), Map.entry("lv", PluralRules::latvian),
            // Celtic.
            Map.entry("ga", PluralRules::irish), Map.entry("gd", PluralRules::scottishGaelic),
            Map.entry("cy", PluralRules::welsh), Map.entry("br", PluralRules::breton),
            Map.entry("kw", PluralRules::cornish),
            // Others.
            Map.entry("ar", PluralRules::arabic), Map.entry("he", PluralRules::hebrew),
            Map.entry("mt", PluralRules::maltese), Map.entry("ro", PluralRules::romanian),
            Map.entry("is", PluralRules::icelandic), Map.entry("se", PluralRules::northernSami),
            Map.entry("ksh", PluralRules::colognian), Map.entry("fil", PluralRules::filipino),
            Map.entry("tl", PluralRules::filipino));

    private PluralRules() {
    }

    /** The category for {@code count} in the language of a Minecraft locale code such as {@code ru_ru}. */
    public static Category select(String minecraftLocale, long count) {
        long n = Math.abs(count);
        if ("pt_br".equalsIgnoreCase(minecraftLocale)) return ZERO_AND_ONE_ARE_ONE.apply(n);
        return RULES.getOrDefault(language(minecraftLocale), ONE_IS_ONE).apply(n);
    }

    /**
     * Keys to look up, best first: the count's own category, then "other", then the older
     * one/many pair. The caller uses the first key its language has.
     */
    public static String[] keys(String base, Category category, long count) {
        String legacy = base + (count == 1 ? ".one" : ".many");
        String own = base + "." + category.suffix();
        if (category == Category.OTHER) return new String[] {own, legacy};
        return new String[] {own, base + ".other", legacy};
    }

    /**
     * The English key a translated key must match: a count key in any category stands for the
     * {@code .many} key English has, which carries the same placeholder.
     */
    public static String englishKeyFor(String key, Set<String> englishKeys) {
        if (englishKeys.contains(key)) return key;
        Matcher matcher = COUNT_KEY.matcher(key);
        if (!matcher.matches()) return key;
        String many = COUNT_PREFIX + matcher.group(1) + ".many";
        return englishKeys.contains(many) ? many : key;
    }

    private static String language(String minecraftLocale) {
        if (minecraftLocale == null) return "en";
        String code = minecraftLocale.toLowerCase(Locale.ROOT);
        int separator = code.indexOf('_');
        return separator < 0 ? code : code.substring(0, separator);
    }

    private static Category eastSlavic(long n) {
        long mod10 = n % 10;
        long mod100 = n % 100;
        if (mod10 == 1 && mod100 != 11) return Category.ONE;
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return Category.FEW;
        return Category.MANY;
    }

    private static Category polish(long n) {
        if (n == 1) return Category.ONE;
        long mod10 = n % 10;
        long mod100 = n % 100;
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return Category.FEW;
        return Category.MANY;
    }

    private static Category czech(long n) {
        if (n == 1) return Category.ONE;
        if (n >= 2 && n <= 4) return Category.FEW;
        return Category.OTHER;
    }

    private static Category bosnianCroatianSerbian(long n) {
        long mod10 = n % 10;
        long mod100 = n % 100;
        if (mod10 == 1 && mod100 != 11) return Category.ONE;
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return Category.FEW;
        return Category.OTHER;
    }

    private static Category slovenian(long n) {
        long mod100 = n % 100;
        if (mod100 == 1) return Category.ONE;
        if (mod100 == 2) return Category.TWO;
        if (mod100 == 3 || mod100 == 4) return Category.FEW;
        return Category.OTHER;
    }

    private static Category macedonian(long n) {
        return n % 10 == 1 && n % 100 != 11 ? Category.ONE : Category.OTHER;
    }

    private static Category lithuanian(long n) {
        long mod10 = n % 10;
        long mod100 = n % 100;
        boolean teen = mod100 >= 11 && mod100 <= 19;
        if (mod10 == 1 && !teen) return Category.ONE;
        if (mod10 >= 2 && !teen) return Category.FEW;
        return Category.OTHER;
    }

    private static Category latvian(long n) {
        long mod10 = n % 10;
        long mod100 = n % 100;
        if (mod10 == 0 || (mod100 >= 11 && mod100 <= 19)) return Category.ZERO;
        if (mod10 == 1 && mod100 != 11) return Category.ONE;
        return Category.OTHER;
    }

    private static Category irish(long n) {
        if (n == 1) return Category.ONE;
        if (n == 2) return Category.TWO;
        if (n >= 3 && n <= 6) return Category.FEW;
        if (n >= 7 && n <= 10) return Category.MANY;
        return Category.OTHER;
    }

    private static Category scottishGaelic(long n) {
        if (n == 1 || n == 11) return Category.ONE;
        if (n == 2 || n == 12) return Category.TWO;
        if ((n >= 3 && n <= 10) || (n >= 13 && n <= 19)) return Category.FEW;
        return Category.OTHER;
    }

    private static Category welsh(long n) {
        if (n == 0) return Category.ZERO;
        if (n == 1) return Category.ONE;
        if (n == 2) return Category.TWO;
        if (n == 3) return Category.FEW;
        if (n == 6) return Category.MANY;
        return Category.OTHER;
    }

    private static Category breton(long n) {
        long mod10 = n % 10;
        long mod100 = n % 100;
        if (mod10 == 1 && mod100 != 11 && mod100 != 71 && mod100 != 91) return Category.ONE;
        if (mod10 == 2 && mod100 != 12 && mod100 != 72 && mod100 != 92) return Category.TWO;
        boolean excluded = (mod100 >= 10 && mod100 <= 19) || (mod100 >= 70 && mod100 <= 79)
                || (mod100 >= 90 && mod100 <= 99);
        if ((mod10 == 3 || mod10 == 4 || mod10 == 9) && !excluded) return Category.FEW;
        if (n != 0 && n % 1_000_000 == 0) return Category.MANY;
        return Category.OTHER;
    }

    private static Category cornish(long n) {
        long mod100 = n % 100;
        long mod1000 = n % 1000;
        long mod100000 = n % 100_000;
        if (n == 0) return Category.ZERO;
        if (n == 1) return Category.ONE;
        if (mod100 == 2 || mod100 == 22 || mod100 == 42 || mod100 == 62 || mod100 == 82
                || (mod1000 == 0 && ((mod100000 >= 1000 && mod100000 <= 20000)
                || mod100000 == 40000 || mod100000 == 60000 || mod100000 == 80000))
                || (n % 1_000_000 == 100_000)) {
            return Category.TWO;
        }
        if (mod100 == 3 || mod100 == 23 || mod100 == 43 || mod100 == 63 || mod100 == 83) return Category.FEW;
        if (mod100 == 1 || mod100 == 21 || mod100 == 41 || mod100 == 61 || mod100 == 81) return Category.MANY;
        return Category.OTHER;
    }

    private static Category arabic(long n) {
        long mod100 = n % 100;
        if (n == 0) return Category.ZERO;
        if (n == 1) return Category.ONE;
        if (n == 2) return Category.TWO;
        if (mod100 >= 3 && mod100 <= 10) return Category.FEW;
        if (mod100 >= 11) return Category.MANY;
        return Category.OTHER;
    }

    private static Category hebrew(long n) {
        if (n == 1) return Category.ONE;
        if (n == 2) return Category.TWO;
        return Category.OTHER;
    }

    private static Category maltese(long n) {
        long mod100 = n % 100;
        if (n == 1) return Category.ONE;
        if (n == 2) return Category.TWO;
        if (n == 0 || (mod100 >= 3 && mod100 <= 10)) return Category.FEW;
        if (mod100 >= 11 && mod100 <= 19) return Category.MANY;
        return Category.OTHER;
    }

    private static Category romanian(long n) {
        long mod100 = n % 100;
        if (n == 1) return Category.ONE;
        if (n == 0 || (mod100 >= 2 && mod100 <= 19)) return Category.FEW;
        return Category.OTHER;
    }

    private static Category icelandic(long n) {
        return n % 10 == 1 && n % 100 != 11 ? Category.ONE : Category.OTHER;
    }

    private static Category northernSami(long n) {
        if (n == 1) return Category.ONE;
        if (n == 2) return Category.TWO;
        return Category.OTHER;
    }

    private static Category colognian(long n) {
        if (n == 0) return Category.ZERO;
        if (n == 1) return Category.ONE;
        return Category.OTHER;
    }

    private static Category filipino(long n) {
        long mod10 = n % 10;
        return mod10 == 4 || mod10 == 6 || mod10 == 9 ? Category.OTHER : Category.ONE;
    }
}
