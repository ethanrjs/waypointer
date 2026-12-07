package com.babbur.waypointer.screen;

import com.babbur.waypointer.screen.settings.Setting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

/** What the settings rows and the settings search box need from the screen that shows them. */
interface SettingsScreenHost {

    Font font();

    /** The screen itself, as the parent of the dialogs a row opens. */
    Screen screen();

    void open(Screen screen);

    /** Adds a row control: the screen moves and draws it with its row, inside the scrolled area. */
    void addRowWidget(AbstractWidget widget);

    /** Adds a widget that stays put and draws itself, such as the search box. */
    void addFixedWidget(AbstractWidget widget);

    /** Focuses {@code widget} as the screen's initial focus after a rebuild. */
    void focusInitially(AbstractWidget widget);

    /** A row control changed a setting. */
    void applySetting(Setting setting, Object value);

    /** A row's inherit dot was pressed: the setting goes back to what the level above sets. */
    void inherit(Setting setting);

    /** Rebuilds the rows on the next tick. */
    void requestRefresh();

    /** The search text changed; the rows show the new results. */
    void searchChanged();
}
