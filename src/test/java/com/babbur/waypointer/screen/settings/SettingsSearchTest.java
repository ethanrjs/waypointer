package com.babbur.waypointer.screen.settings;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsSearchTest {

    @Test
    void fuzzySearchHandlesTyposAndAppearanceKeywords() {
        for (String query : List.of("trcaer", "tracerr", "tracer", "tracer opcity")) {
            assertTrue(SettingsSearch.search(query, SettingsCatalog.categories(), EnglishText.RESOLVER).stream()
                    .anyMatch(match -> match.setting().id().equals("tracerOpacity")), query);
        }
        assertNotNull(SettingsSearch.matchTier("painter", SettingsCatalog.byId("waypointPaint"),
                "Extras", "Painter", EnglishText.RESOLVER));
        assertNull(SettingsSearch.matchTier("zzzz", SettingsCatalog.byId("boxStyle"),
                "Appearance", "Marker", EnglishText.RESOLVER));
    }

    @Test
    void blankQueryReturnsNothing() {
        assertTrue(SettingsSearch.search(null, SettingsCatalog.categories(), EnglishText.RESOLVER).isEmpty());
        assertTrue(SettingsSearch.search("", SettingsCatalog.categories(), EnglishText.RESOLVER).isEmpty());
        assertTrue(SettingsSearch.search("   ", SettingsCatalog.categories(), EnglishText.RESOLVER).isEmpty());
    }

    @Test
    void tierOrderingLabelBeatsAliasBeatsCategoryBeatsTooltipBeatsSubsequence() {
        List<String> aliases = List.of("esp");
        assertEquals(SettingsSearch.Tier.LABEL, SettingsSearch.tierFor("tracer", "show tracers", aliases, "", "tracers", ""));
        assertEquals(SettingsSearch.Tier.ALIAS, SettingsSearch.tierFor("esp", "show tracers", aliases, "", "tracers", ""));
        assertEquals(SettingsSearch.Tier.CATEGORY, SettingsSearch.tierFor("tracers", "opacity", List.of(), "", "tracers", ""));
        assertEquals(SettingsSearch.Tier.TOOLTIP, SettingsSearch.tierFor("crosshair", "show tracers", List.of(),
                "draw lines from crosshair to active waypoints.", "", ""));
        assertEquals(SettingsSearch.Tier.FUZZY, SettingsSearch.tierFor("trcr", "tracer color", List.of(), "", "", ""));
        assertNull(SettingsSearch.tierFor("zzz", "show tracers", aliases, "", "tracers", ""));
    }

    @Test
    void subsequenceMatchingIsGatedToFourCharacterTokens() {
        assertNull(SettingsSearch.tierFor("shw", "show tracers", List.of(), "", "", ""));
        assertEquals(SettingsSearch.Tier.FUZZY, SettingsSearch.tierFor("shwt", "show tracers", List.of(), "", "", ""));
    }

    @Test
    void multiTokenQueriesAndTogetherAndRankByWorstToken() {
        Setting tracerOpacity = SettingsCatalog.byId("tracerOpacity");
        assertEquals(SettingsSearch.Tier.ALIAS, SettingsSearch.matchTier("tracer fade",
                tracerOpacity, "Tracers", null, EnglishText.RESOLVER),
                "fade only matches via alias, so the worst tier wins");
        assertNull(SettingsSearch.matchTier("tracer zzz", tracerOpacity, "Tracers", null, EnglishText.RESOLVER));
    }

    @Test
    void performanceQuerySurfacesImpactRatedSettings() {
        List<SettingsSearch.Match> matches = SettingsSearch.search("performance", SettingsCatalog.categories(), EnglishText.RESOLVER);
        List<String> ids = matches.stream().map(m -> m.setting().id()).toList();
        assertTrue(ids.contains("maxWaypointLabels"));
        assertTrue(ids.contains("maxStaticWaypointRenderDistance"));
        assertTrue(ids.contains("showWaypointNames"));
        assertTrue(ids.contains("useBeaconBeamTextures"));
    }

    @Test
    void categoryNameSurfacesTheWholeFamily() {
        List<SettingsSearch.Match> matches = SettingsSearch.search("chat", SettingsCatalog.categories(), EnglishText.RESOLVER);
        List<String> ids = matches.stream().map(m -> m.setting().id()).toList();
        assertTrue(ids.contains("chatCoordDetection"));
        assertTrue(ids.contains("autoAddChatTempWaypoints"));
        assertTrue(ids.contains("showContributorBadges"), "category-label tier catches label-less matches");
    }

    @Test
    void resultsAreSortedByTierThenCatalogOrder() {
        List<SettingsSearch.Match> matches = SettingsSearch.search("tracer", SettingsCatalog.categories(), EnglishText.RESOLVER);
        assertFalse(matches.isEmpty());
        assertEquals("showTracer", matches.get(0).setting().id(),
                "first tier-0 label match in catalog order");
        SettingsSearch.Tier previousTier = SettingsSearch.Tier.LABEL;
        for (SettingsSearch.Match match : matches) {
            assertTrue(match.tier().compareTo(previousTier) >= 0, "tiers must be non-decreasing");
            previousTier = match.tier();
        }
    }

    @Test
    void hiddenEntriesNeverMatch() {
        List<SettingsSearch.Match> matches =
                SettingsSearch.search("blacklist dungeonWaypointsFeatureEnabled", SettingsCatalog.categories(), EnglishText.RESOLVER);
        for (SettingsSearch.Match match : matches) {
            assertTrue(match.setting().kind() != Setting.Kind.HIDDEN);
        }
    }

    @Test
    void localizedLabelsCategoriesAndGroupsAreSearchable() {
        Map<String, String> french = Map.of(
                "waypointer.settings.setting.showTracer.label", "Afficher les traceurs",
                "waypointer.settings.category.appearance", "Apparence",
                "waypointer.settings.group.appearance.tracers", "Traceurs");
        SettingsSearch.TranslationResolver resolver =
                key -> french.getOrDefault(key, EnglishText.RESOLVER.resolve(key));

        List<SettingsSearch.Match> labelMatches = SettingsSearch.search(
                "afficher", SettingsCatalog.categories(), resolver);
        assertEquals("showTracer", labelMatches.getFirst().setting().id());

        SettingsSearch.Match groupMatch = SettingsSearch.search(
                        "traceurs", SettingsCatalog.categories(), resolver).stream()
                .filter(match -> match.setting().id().equals("tracerOpacity"))
                .findFirst().orElseThrow();
        assertEquals("Apparence", groupMatch.categoryLabel());
        assertEquals("Traceurs", groupMatch.groupLabel());
    }

    @Test
    void actionButtonsAreSearchableByTheirTranslatedText() {
        Map<String, String> french = Map.of(
                "waypointer.screen.settings.config.copy", "Copier le code",
                "waypointer.screen.settings.config.import", "Importer le code",
                "waypointer.screen.settings.preset.nothing", "Tout désactiver");
        SettingsSearch.TranslationResolver resolver =
                key -> french.getOrDefault(key, EnglishText.RESOLVER.resolve(key));

        for (String query : List.of("copier", "importer")) {
            assertEquals(SettingsCatalog.ACTION_CONFIG_CODE,
                    SettingsSearch.search(query, SettingsCatalog.categories(), resolver)
                            .getFirst().setting().id());
        }
        assertEquals(SettingsCatalog.ACTION_PRESETS,
                SettingsSearch.search("tout désactiver", SettingsCatalog.categories(), resolver)
                        .getFirst().setting().id());
    }

    @Test
    void settingNamesRankBeforeActionNamesAndButtonText() {
        Setting action = Setting.action("action").buttons(List.of("button"));
        Setting option = Setting.enumCycle("option", Setting.Store.MAIN,
                List.of(new Setting.EnumOption("smooth", "smooth")), null, null);
        Setting named = Setting.bool("named", Setting.Store.MAIN, null, null);
        List<SettingsCatalog.Category> categories = List.of(SettingsCatalog.Category.of(
                "test", SettingsCatalog.Group.plain(action, option, named)));
        Map<String, String> text = Map.of(
                action.labelTranslationKey(), "Smooth action",
                "button", "Smooth button",
                option.labelTranslationKey(), "Style",
                option.enumOptionTranslationKey(0), "Smooth",
                named.labelTranslationKey(), "Smooth lines",
                SettingsCatalog.categoryTranslationKey(categories.getFirst()), "Test");
        SettingsSearch.TranslationResolver resolver = key -> text.getOrDefault(key, key);

        assertEquals(List.of("named", "action", "option"), SettingsSearch.search("smooth", categories, resolver)
                .stream().map(match -> match.setting().id()).toList());
    }

    @Test
    void enumButtonLabelsAreSearchableByTheirTranslatedText() {
        String key = SettingsCatalog.byId("boxStyle").enumOptionTranslationKey(0);
        List<SettingsSearch.Match> matches = SettingsSearch.search("kontur",
                SettingsCatalog.categories(),
                translationKey -> translationKey.equals(key) ? "Kontur" : EnglishText.RESOLVER.resolve(translationKey));
        assertEquals("boxStyle", matches.getFirst().setting().id());
        assertEquals(SettingsSearch.Tier.ALIAS, matches.getFirst().tier());
    }
}
