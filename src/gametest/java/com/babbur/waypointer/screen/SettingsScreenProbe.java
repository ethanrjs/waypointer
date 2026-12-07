package com.babbur.waypointer.screen;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;

/** What game tests outside this package read from a {@link SettingsScreen}. */
public final class SettingsScreenProbe {
    private SettingsScreenProbe() {}

    public static EditBox searchBox(SettingsScreen screen) {
        return screen.searchBox();
    }

    public static int rowCount(SettingsScreen screen) {
        return screen.shownRows().size();
    }

    /** The first control of the row for {@code settingId}. */
    public static AbstractWidget control(SettingsScreen screen, String settingId) {
        return row(screen, settingId).widgets.getFirst().widget();
    }

    /** The reset or inherit dot of the row for {@code settingId}. */
    public static AbstractWidget dot(SettingsScreen screen, String settingId) {
        return row(screen, settingId).dot.widget();
    }

    /** Where the caption row reading {@code caption} sits, before scrolling. */
    public static int captionY(SettingsScreen screen, String caption) {
        return screen.shownRows().stream().filter(row -> caption.equals(row.caption)).findFirst()
                .orElseThrow(() -> new AssertionError("No caption row " + caption)).y;
    }

    private static SettingsRows.Row row(SettingsScreen screen, String settingId) {
        return screen.shownRows().stream()
                .filter(row -> row.setting != null && row.setting.id().equals(settingId))
                .findFirst().orElseThrow(() -> new AssertionError("No row for " + settingId));
    }
}
