package com.babbur.waypointer.screen;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.debug.ConfigChangeHistory;
import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.screen.settings.SettingsCatalog;
import com.babbur.waypointer.screen.settings.SettingsPresets;
import com.babbur.waypointer.screen.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The settings screen's whole-config actions: copying and importing a settings code, and the
 * presets (disable all, defaults, minimal), each behind a confirmation.
 */
final class SettingsBulkActions {
    private final Screen screen;
    private final WaypointerConfig config;
    private final DungeonConfig dungeonConfig;
    private final Runnable afterBulkChange;
    private final Runnable refresh;
    private Component configCodeStatus;

    /**
     * {@code afterBulkChange} runs after settings were replaced; {@code refresh} redraws the rows
     * when the status line changes.
     */
    SettingsBulkActions(Screen screen, WaypointerConfig config, DungeonConfig dungeonConfig,
                        Runnable afterBulkChange, Runnable refresh) {
        this.screen = screen;
        this.config = config;
        this.dungeonConfig = dungeonConfig;
        this.afterBulkChange = afterBulkChange;
        this.refresh = refresh;
    }

    static Component presetLabel(SettingsPresets.Preset preset) {
        return Component.translatable(preset.translationKey());
    }

    private void confirmedResetDefaults() {
        config.resetToDefaults();
        dungeonConfig.resetToDefaults();
        ConfigChangeHistory.recordBulk("Reset settings to defaults");
        afterBulkChange.run();
    }

    void copyConfigCode() {
        try {
            String code = UniversalShareCodec.encodeConfig(config);
            if (!SafeClipboard.set(code)) throw new IllegalStateException("Clipboard write failed");
            setConfigCodeStatus(GuiTokens.colored(Component.translatable(
                    "waypointer.screen.settings.config.copied"), Theme.SUCCESS));
        } catch (RuntimeException t) {
            Waypointer.LOGGER.warn("Could not copy the settings code", t);
            setConfigCodeStatus(GuiTokens.colored(Component.translatable(
                    "waypointer.screen.settings.config.copy_failed"), Theme.DANGER));
        }
    }

    void importConfigCode() {
        String text;
        try {
            text = Minecraft.getInstance().keyboardHandler.getClipboard();
        } catch (RuntimeException t) {
            setConfigCodeStatus(GuiTokens.colored(Component.translatable(
                    "waypointer.screen.settings.config.clipboard_failed"), Theme.DANGER));
            return;
        }
        if (text == null || text.isBlank()) {
            setConfigCodeStatus(GuiTokens.colored(Component.translatable(
                    "waypointer.screen.settings.config.clipboard_empty"), Theme.DANGER));
            return;
        }

        try {
            UniversalShareCodec.Decoded share = UniversalShareCodec.decode(text);
            if (!(share instanceof UniversalShareCodec.Configuration configuration)) {
                throw new IllegalArgumentException("clipboard share is not a configuration");
            }
            WaypointerConfig decoded = configuration.config();
            showImportConfigConfirmation(decoded);
        } catch (RuntimeException e) {
            setConfigCodeStatus(GuiTokens.colored(Component.translatable(
                    "waypointer.screen.settings.config.invalid"), Theme.DANGER));
        }
    }

    private void showImportConfigConfirmation(WaypointerConfig decoded) {
        if (decoded == null) {
            setConfigCodeStatus(GuiTokens.colored(Component.translatable(
                    "waypointer.screen.settings.config.invalid"), Theme.DANGER));
            return;
        }

        ConfigImportConfirmation.open(screen, config, decoded, outcome -> {
                    if (outcome.confirmed()) {
                        applyConfirmedConfigImport(outcome.changedSettings());
                    } else {
                        setConfigCodeStatus(GuiTokens.colored(Component.translatable(
                                "waypointer.screen.settings.config.cancelled"),
                                Theme.TEXT_DIM));
                    }
                });
    }

    private void applyConfirmedConfigImport(int changedSettings) {
        ConfigChangeHistory.recordBulk("Imported config code (" + changedSettings + " changed)");
        afterBulkChange.run();
        setConfigCodeStatus(GuiTokens.colored(Component.translatable(changedSettings == 1
                ? "waypointer.screen.settings.config.imported.one"
                : "waypointer.screen.settings.config.imported.many", changedSettings),
                Theme.SUCCESS));
    }

    private void setConfigCodeStatus(Component status) {
        configCodeStatus = status;
        refresh.run();
    }

    /** The last copy or import result, or null before the first. */
    Component configCodeStatus() {
        return configCodeStatus;
    }

    void applyPreset(SettingsPresets.Preset preset) {
        switch (preset) {
            case DISABLE_ALL -> {
                // A codec round trip would drop local-only settings, so the count would miss them.
                WaypointerConfig preview = config.exportSnapshot();
                preview.disableAllSettings();
                int changed = SettingsCatalog.countChangedSettings(config, preview)
                        + changedDungeonSettingsWhenDisabled(dungeonConfig);
                confirmPreset(preset, changed, () -> {
                    SettingsPresets.applyDisableAll(config, dungeonConfig);
                    ConfigChangeHistory.recordBulk("Applied disable-all preset");
                    afterBulkChange.run();
                });
            }
            case DEFAULT -> {
                int changed = SettingsCatalog.countChangedSettings(
                        config, dungeonConfig, new WaypointerConfig(), new DungeonConfig());
                confirmPreset(preset, changed, this::confirmedResetDefaults);
            }
            case MINIMAL -> {
                WaypointerConfig minimal = SettingsPresets.minimal(config);
                confirmPreset(preset, SettingsCatalog.countImportedSettings(config, minimal), () -> {
                    config.replaceWith(minimal);
                    ConfigChangeHistory.recordBulk("Applied minimal preset");
                    afterBulkChange.run();
                });
            }
        }
    }

    static int changedDungeonSettingsWhenDisabled(DungeonConfig dungeonConfig) {
        if (dungeonConfig == null) return 0;
        int changed = 0;
        if (dungeonConfig.enabled()) changed++;
        if (dungeonConfig.debugLogRoomChanges()) changed++;
        if (dungeonConfig.hideCompletedRooms()) changed++;
        if (dungeonConfig.showDungeonRouteLines()) changed++;
        if (dungeonConfig.showDungeonTracers()) changed++;
        if (dungeonConfig.secretCompletionSound()) changed++;
        if (dungeonConfig.roomTimes()) changed++;
        return changed;
    }

    private void confirmPreset(SettingsPresets.Preset preset, int changed, Runnable onConfirmed) {
        ConfirmDialogScreen.ask(screen,
                Component.translatable("waypointer.screen.settings.preset.confirm.title",
                        presetLabel(preset)),
                Component.translatable(changed == 1
                        ? "waypointer.screen.settings.changed.one"
                        : "waypointer.screen.settings.changed.many", changed),
                Component.translatable("waypointer.screen.settings.preset.apply"),
                Icons.Icon.CHECK, false, onConfirmed);
    }
}
