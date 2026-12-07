package com.babbur.waypointer.crystal;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CrystalHollowsSidebar {

    /**
     * The location line: the ⏣ icon (or its resource-pack glyph) then the area's name. The name
     * must start with a letter and stops at the next private-use glyph: Hypixel draws other
     * sidebar lines (vote bars) out of the same glyph range, and those are not places.
     */
    private static final Pattern AREA = Pattern.compile("(?m)[⏣\uE067][\\t ]*(\\p{L}[^\\r\\n\\p{Co}]*)");
    private static final Pattern COORDINATE_SUFFIX = Pattern.compile(
            "\\s*(?:\\(|\\[)?-?\\d+\\s*[, ]\\s*-?\\d+\\s*[, ]\\s*-?\\d+(?:\\)|\\])?\\s*$");
    /** A Hypixel server id as the sidebar prints it, e.g. {@code m14AP} or {@code mini123ab}. */
    public static final String SERVER_ID_PATTERN = "m(?:ini)?\\d{1,6}[A-Za-z]{0,3}";
    private static final Pattern DATE_SERVER = Pattern.compile(
            "(?m)^\\s*\\d{2}/\\d{2}/\\d{2}\\s+(" + SERVER_ID_PATTERN + ")\\b");
    private static final Pattern CLOSING_SERVER = Pattern.compile(
            "(?m)Server closing:\\s*\\d+:\\d+\\s+(\\S+)");
    private static final Pattern CLOSING_COUNTDOWN = Pattern.compile(
            "(?m)^\\s*Server closing:\\s*([0-5]?\\d):([0-5]\\d)(?=\\s|$)");
    private static final Pattern FORMATTING = Pattern.compile("§.");
    private static final Pattern COMBINING_MARK = Pattern.compile("\\p{M}+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Map<String, CrystalHollowsStructure> STRUCTURES_BY_AREA = structuresByArea();

    private CrystalHollowsSidebar() {}

    public static String areaName(String blob) {
        if (blob == null) return null;
        Matcher matcher = AREA.matcher(stripFormatting(blob));
        if (!matcher.find()) return null;
        return COORDINATE_SUFFIX.matcher(matcher.group(1)).replaceFirst("").trim();
    }

    public static CrystalHollowsStructure structureForArea(String area) {
        String normalized = normalizeName(area);
        CrystalHollowsStructure structure = STRUCTURES_BY_AREA.get(normalized);
        if (structure != null) return structure;
        return "khazad-dm".equals(normalized) ? CrystalHollowsStructure.KHAZAD_DUM : null;
    }

    private static Map<String, CrystalHollowsStructure> structuresByArea() {
        Map<String, CrystalHollowsStructure> byArea = new HashMap<>();
        for (CrystalHollowsStructure structure : CrystalHollowsStructure.values()) {
            if (structure.sidebarName() != null) {
                byArea.putIfAbsent(normalizeName(structure.sidebarName()), structure);
            }
        }
        return Map.copyOf(byArea);
    }

    public static CrystalHollowsZone zoneForArea(String area) {
        return switch (normalizeName(area)) {
            case "crystal nucleus" -> CrystalHollowsZone.CRYSTAL_NUCLEUS;
            case "jungle" -> CrystalHollowsZone.JUNGLE;
            case "mithril deposits" -> CrystalHollowsZone.MITHRIL_DEPOSITS;
            case "goblin holdout" -> CrystalHollowsZone.GOBLIN_HOLDOUT;
            case "precursor remnants" -> CrystalHollowsZone.PRECURSOR_REMNANTS;
            case "magma fields" -> CrystalHollowsZone.MAGMA_FIELDS;
            default -> null;
        };
    }

    public static String serverId(String blob) {
        if (blob == null) return null;
        String stripped = stripFormatting(blob);
        Matcher date = DATE_SERVER.matcher(stripped);
        if (date.find()) return date.group(1);
        Matcher closing = CLOSING_SERVER.matcher(stripped);
        return closing.find() ? closing.group(1) : null;
    }

    public static int closingInSeconds(String blob) {
        if (blob == null) return -1;
        Matcher closing = CLOSING_COUNTDOWN.matcher(stripFormatting(blob));
        return closing.find() ? Integer.parseInt(closing.group(1)) * 60
                + Integer.parseInt(closing.group(2)) : -1;
    }

    public static String normalizeName(String value) {
        if (value == null) return "";
        String decomposed = Normalizer.normalize(stripFormatting(value), Normalizer.Form.NFD);
        String unmarked = COMBINING_MARK.matcher(decomposed).replaceAll("");
        return WHITESPACE.matcher(unmarked.toLowerCase(Locale.ROOT).trim()).replaceAll(" ");
    }

    static String stripFormatting(String value) {
        return FORMATTING.matcher(value).replaceAll("");
    }
}
