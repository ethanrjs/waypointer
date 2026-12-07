package com.babbur.waypointer.screen;

import com.babbur.waypointer.screen.settings.SettingsCatalog;
import com.babbur.waypointer.screen.settings.SettingsSearch;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;

/**
 * The settings screen's search: the query, its box and clear button, and how many results each
 * category has. Matching and ranking are {@link SettingsSearch}'s. The query outlives the box, which
 * every full rebuild replaces; the new box gets the old one's focus and caret back.
 */
final class SettingsSearchBar {
    private static final int MAX_WIDTH = 240;
    private static final int MIN_WIDTH = 60;
    private static final int CLEAR_WIDTH = 52;

    private final SettingsScreenHost host;
    private String query = "";
    private EditBox box;
    private Button clearButton;
    private boolean refocusAfterRebuild;
    private int pendingCaret = -1;
    private Map<String, Integer> categoryCounts = Map.of();

    SettingsSearchBar(SettingsScreenHost host) {
        this.host = host;
    }

    String query() {
        return query;
    }

    boolean active() {
        return !query.trim().isEmpty();
    }

    /** The box, or null when the screen is too narrow for one or has not built it yet. */
    EditBox box() {
        return box;
    }

    Button clearButton() {
        return clearButton;
    }

    /** Results per category id, for the sidebar; empty unless the last rows built were results. */
    Map<String, Integer> categoryCounts() {
        return categoryCounts;
    }

    /** A full rebuild is about to replace the box: the new one gets its focus and caret. */
    void beforeRebuild() {
        if (box != null && box.isFocused()) {
            refocusAfterRebuild = true;
            pendingCaret = box.getCursorPosition();
        }
    }

    /** The screen dropped every widget; {@link #add} makes new ones. */
    void detach() {
        box = null;
        clearButton = null;
    }

    /** Adds the box and its clear button at {@code (x, y)}, ending before {@code right}. */
    void add(int x, int y, int right) {
        int available = right - GAP - x;
        int width = Math.min(MAX_WIDTH, available - CLEAR_WIDTH - GAP_TIGHT);
        if (width < MIN_WIDTH) {
            refocusAfterRebuild = false;
            return;
        }
        box = new EditBox(host.font(), x, y, width, BTN_H,
                Component.translatable("waypointer.screen.settings.search"));
        box.setMaxLength(80);
        box.setValue(query);
        box.setHint(Component.translatable("waypointer.screen.settings.search"));
        box.setTooltip(Tooltip.create(Component.translatable(
                "waypointer.screen.settings.search.tooltip")));
        box.setResponder(this::onChanged);
        host.addFixedWidget(box);

        clearButton = styledButton(x + width + GAP_TIGHT, y, CLEAR_WIDTH, BTN_H,
                Component.translatable("waypointer.common.clear"), b -> clear(), null);
        updateClearButton();
        host.addFixedWidget(clearButton);
    }

    /** Gives a rebuilt box the focus and caret it had; false when there was none to give back. */
    boolean restoreFocus() {
        if (!refocusAfterRebuild || box == null) return false;
        refocusAfterRebuild = false;
        host.focusInitially(box);
        if (pendingCaret >= 0) {
            box.setCursorPosition(pendingCaret);
            box.setHighlightPos(pendingCaret);
        }
        return true;
    }

    private void onChanged(String raw) {
        String next = raw == null ? "" : raw;
        if (next.equals(query)) return;
        query = next;
        updateClearButton();
        // Only the results change; the box keeps its caret and focus.
        host.searchChanged();
    }

    private void clear() {
        if (box != null) box.setValue("");
        onChanged("");
    }

    /** Empties the query and the box without asking for new results: the caller rebuilds anyway. */
    void reset() {
        query = "";
        if (box != null) box.setValue("");
        updateClearButton();
    }

    /** Forgets the query; the next rebuild shows an empty box. */
    void forget() {
        query = "";
    }

    private void updateClearButton() {
        if (clearButton != null) clearButton.active = SettingsValuePolicy.searchClearActive(query);
    }

    /** The settings matching the query, best first; also counts them per category. */
    List<SettingsSearch.Match> results(List<SettingsCatalog.Category> categories) {
        List<SettingsSearch.Match> matches =
                SettingsSearch.search(query, categories, key -> Component.translatable(key).getString());
        Map<String, Integer> counts = new HashMap<>();
        for (SettingsSearch.Match match : matches) counts.merge(match.categoryId(), 1, Integer::sum);
        categoryCounts = counts;
        return matches;
    }

    void clearCounts() {
        categoryCounts = Map.of();
    }

    /** The header's "n matches" line. */
    static Component matchCount(int count) {
        return Component.translatable(count == 0
                ? "waypointer.screen.settings.matches.none"
                : count == 1
                ? "waypointer.screen.settings.matches.one"
                : "waypointer.screen.settings.matches.many", count);
    }
}
