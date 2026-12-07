package com.babbur.waypointer.screen;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.screen.settings.Setting;
import com.babbur.waypointer.screen.settings.SettingsCatalog;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.Objects;

final class SettingsText {

    private SettingsText() {}

    static Component tooltip(Setting setting) {
        Component description = setting.hasTooltip()
                ? Component.translatable(setting.tooltipTranslationKey())
                : Component.empty();
        return tooltipComponent(setting, description);
    }

    static Tooltip tooltip(Setting setting, Component description) {
        return Tooltip.create(tooltipComponent(setting, description));
    }

    static Tooltip tooltipOrNull(Setting setting) {
        Component tooltip = tooltip(setting);
        return tooltip.getString().isEmpty() ? null : Tooltip.create(tooltip);
    }

    static Component label(Setting setting) {
        return Component.translatable(setting.labelTranslationKey());
    }

    /** A category's name; pages the settings screen builds at runtime carry theirs already translated. */
    static Component category(SettingsCatalog.Category category) {
        return category.label() != null ? Component.literal(category.label())
                : Component.translatable(SettingsCatalog.categoryTranslationKey(category));
    }

    static String groupCaption(SettingsCatalog.Category category, SettingsCatalog.Group group) {
        return Component.translatable(SettingsCatalog.groupTranslationKey(category, group)).getString();
    }

    static String categoryLabel(SettingsCatalog.Category category) {
        return category(category).getString();
    }

    static Component localizedValue(Setting setting, Object value) {
        if (value == null) return Component.empty();
        if (setting.kind() == Setting.Kind.BOOL) {
            return Component.translatable(Boolean.TRUE.equals(value) ? "options.on" : "options.off");
        }
        if (setting.kind() == Setting.Kind.ENUM) {
            for (int i = 0; i < setting.enumOptions().size(); i++) {
                if (Objects.equals(setting.enumOptions().get(i).value(), value)) {
                    return enumOption(setting, i);
                }
            }
            if (value instanceof String text && text.startsWith(WaypointerConfig.CUSTOM_ICON_PREFIX)) {
                return Component.translatable("waypointer.settings.value.custom");
            }
        }
        if (setting.hasNumberDisplay(value)) {
            return Component.translatable(setting.numberDisplayTranslationKey());
        }
        return Component.literal(setting.formatValue(value));
    }

    static Component enumOption(Setting setting, int index) {
        return Component.translatable(setting.enumOptionTranslationKey(index));
    }

    /** The text of a single-button action: its only entry in {@link Setting#buttonKeys()}. */
    static Component buttonLabel(Setting setting) {
        return Component.translatable(setting.buttonKeys().getFirst());
    }

    private static Component tooltipComponent(Setting setting, Component text) {
        MutableComponent result = label(setting).copy().withStyle(ChatFormatting.GRAY);
        if (text != null && !text.getString().isEmpty()) {
            result.append(Component.literal("\n"));
            result.append(text.copy().withStyle(ChatFormatting.WHITE));
        }
        return result;
    }
}
