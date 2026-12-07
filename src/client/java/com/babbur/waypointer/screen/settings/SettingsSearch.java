package com.babbur.waypointer.screen.settings;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class SettingsSearch {

    static final int MIN_SUBSEQUENCE_TOKEN_LENGTH = 4;
    private static final Pattern WORD_BOUNDARIES = Pattern.compile("[^\\p{L}\\p{N}]+");

    /** How a query matched a setting, best first. Results sort by this order. */
    public enum Tier {
        /** The setting's own label. */
        LABEL,
        /** A search alias or the text of one of the setting's buttons. */
        ALIAS,
        /** The category or group the setting sits in. */
        CATEGORY,
        /** The tooltip text. */
        TOOLTIP,
        /** A typo-tolerant or subsequence match. */
        FUZZY;

        Tier worse(Tier other) {
            return other.ordinal() > ordinal() ? other : this;
        }
    }

    public record Match(Setting setting, String categoryId, String categoryLabel,
                        String groupLabel, Tier tier) {}

    /** The text a translation key shows in the player's language. */
    @FunctionalInterface
    public interface TranslationResolver {
        String resolve(String key);
    }

    private SettingsSearch() {}

    public static List<Match> search(String rawQuery, List<SettingsCatalog.Category> categories,
                                     TranslationResolver resolver) {
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return List.of();
        String[] tokens = query.split("\\s+");

        List<Match> out = new ArrayList<>();
        for (SettingsCatalog.Category category : categories) {
            String categoryLabel = category.label() != null ? category.label()
                    : resolve(resolver, SettingsCatalog.categoryTranslationKey(category));
            for (SettingsCatalog.Group group : category.groups()) {
                String groupLabel = group.captioned()
                        ? resolve(resolver, SettingsCatalog.groupTranslationKey(category, group)) : "";
                for (Setting setting : group.settings()) {
                    if (setting.kind() == Setting.Kind.HIDDEN) continue;
                    String label = resolve(resolver, setting.labelTranslationKey());
                    String tooltip = setting.hasTooltip() ? resolve(resolver, setting.tooltipTranslationKey()) : "";
                    Tier tier = entryTier(tokens, label, setting.aliases(), tooltip,
                            categoryLabel, groupLabel, buttonLabels(setting, resolver));
                    if (tier == null) continue;
                    // Actions rank after settings whose own name matched.
                    if (tier == Tier.LABEL && setting.kind() == Setting.Kind.ACTION) tier = Tier.ALIAS;
                    out.add(new Match(setting, category.id(), categoryLabel, groupLabel, tier));
                }
            }
        }
        out.sort(Comparator.comparing(Match::tier));
        return out;
    }

    /** The match tier, or null when the query does not match. A blank query matches everything. */
    public static Tier matchTier(String rawQuery, Setting setting, String categoryLabel,
                                 String groupLabel, TranslationResolver resolver) {
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return Tier.LABEL;
        String label = resolve(resolver, setting.labelTranslationKey());
        String tooltip = setting.hasTooltip() ? resolve(resolver, setting.tooltipTranslationKey()) : "";
        return entryTier(query.split("\\s+"), label, setting.aliases(), tooltip,
                categoryLabel, groupLabel, buttonLabels(setting, resolver));
    }

    private static Tier entryTier(String[] tokens, String settingLabel, List<String> aliases,
                                  String settingTooltip, String categoryLabel, String groupLabel,
                                  List<String> buttons) {
        String label = settingLabel.toLowerCase(Locale.ROOT);
        String tooltip = settingTooltip.toLowerCase(Locale.ROOT);
        String category = categoryLabel == null ? "" : categoryLabel.toLowerCase(Locale.ROOT);
        String group = groupLabel == null ? "" : groupLabel.toLowerCase(Locale.ROOT);

        Tier worst = Tier.LABEL;
        for (String token : tokens) {
            if (token.isEmpty()) continue;
            Tier tier = tierFor(token, label, aliases, tooltip, category, group);
            if (tier != Tier.LABEL && buttons.stream().anyMatch(button -> button.contains(token))) {
                tier = Tier.ALIAS;
            }
            if (tier == null) return null;
            worst = worst.worse(tier);
        }
        return worst;
    }

    private static List<String> buttonLabels(Setting setting, TranslationResolver resolver) {
        List<String> labels = new ArrayList<>();
        for (String key : setting.buttonKeys()) labels.add(resolve(resolver, key));
        for (int i = 0; i < setting.enumOptions().size(); i++) {
            labels.add(resolve(resolver, setting.enumOptionTranslationKey(i)));
        }
        if (setting.kind() == Setting.Kind.COLOR) {
            labels.add(resolve(resolver, "waypointer.screen.settings.color.pick"));
        }
        return labels.stream().map(label -> label.toLowerCase(Locale.ROOT)).toList();
    }

    private static String resolve(TranslationResolver resolver, String key) {
        String resolved = resolver.resolve(key);
        return resolved == null ? "" : resolved;
    }

    /** The tier one token matches at, or null when it does not match. */
    static Tier tierFor(String token, String label, List<String> aliases, String tooltip,
                        String categoryLabel, String groupLabel) {
        if (label.contains(token)) return Tier.LABEL;
        for (String alias : aliases) {
            if (alias.contains(token)) return Tier.ALIAS;
        }
        if (categoryLabel.contains(token) || groupLabel.contains(token)) return Tier.CATEGORY;
        if (tooltip.contains(token)) return Tier.TOOLTIP;
        if (token.length() >= MIN_SUBSEQUENCE_TOKEN_LENGTH) {
            if (isSubsequence(token, label) || fuzzyWord(token, label)) return Tier.FUZZY;
            for (String alias : aliases) {
                if (isSubsequence(token, alias) || fuzzyWord(token, alias)) return Tier.FUZZY;
            }
            if (fuzzyWord(token, categoryLabel) || fuzzyWord(token, groupLabel)) return Tier.FUZZY;
        }
        return null;
    }

    private static boolean fuzzyWord(String token, String text) {
        for (String word : WORD_BOUNDARIES.split(text)) {
            if (Math.abs(token.length() - word.length()) > 1) continue;
            int i = 0;
            while (i < Math.min(token.length(), word.length()) && token.charAt(i) == word.charAt(i)) i++;
            if (i == Math.min(token.length(), word.length())) return true;
            if (token.length() == word.length()) {
                if (token.regionMatches(i + 1, word, i + 1, token.length() - i - 1)) return true;
                if (i + 1 < token.length() && token.charAt(i) == word.charAt(i + 1)
                        && token.charAt(i + 1) == word.charAt(i)
                        && token.regionMatches(i + 2, word, i + 2, token.length() - i - 2)) return true;
            } else if (token.length() > word.length()) {
                if (token.regionMatches(i + 1, word, i, word.length() - i)) return true;
            } else if (token.regionMatches(i, word, i + 1, token.length() - i)) return true;
        }
        return false;
    }

    static boolean isSubsequence(String needle, String haystack) {
        if (needle == null || needle.isEmpty()) return true;
        if (haystack == null || haystack.isEmpty()) return false;
        int needleIndex = 0;
        for (int i = 0; i < haystack.length() && needleIndex < needle.length(); i++) {
            if (haystack.charAt(i) == needle.charAt(needleIndex)) {
                needleIndex++;
            }
        }
        return needleIndex == needle.length();
    }
}
