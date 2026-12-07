package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.RouteIcon;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Theme;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static com.babbur.waypointer.compat.InputCompat.KEY_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_KP_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_LEFT;
import static com.babbur.waypointer.compat.InputCompat.KEY_RIGHT;
import static com.babbur.waypointer.compat.InputCompat.KEY_SPACE;
import static com.babbur.waypointer.compat.InputCompat.KEY_UP;
import static com.babbur.waypointer.compat.InputCompat.MOUSE_BUTTON_LEFT;
import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.GuiTokens.opticalTextY;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.GuiTokens.styledCheckbox;

public final class RouteIconPickerScreen extends Screen {
    private static final int CELL = 20;
    private static final int CELL_INSET = 3;
    private static final int ITEM_INSET = 2;
    private static final int ITEM_SIZE = 16;
    private static final int MAX_W = 372;
    private static final int MAX_H = 320;
    private static final int PREVIEW = 36;
    private static final int PREVIEW_ITEM = 32;
    private static final int SEARCH_MAX_LENGTH = 64;
    private static final int SCROLL_ROWS_PER_NOTCH = 2;
    private static final int BUTTON_MIN_W = 64;
    private static final int LABEL_PAD = 16;
    private static final int GRID_BACKGROUND = 0x28000000;
    private static final int CHOSEN_FILL = Theme.withAlpha(ACCENT, 0x40);

    static final List<String> SUGGESTED = List.of(
            "minecraft:diamond_pickaxe", "minecraft:iron_pickaxe", "minecraft:prismarine_shard",
            "minecraft:amethyst_shard", "minecraft:red_stained_glass", "minecraft:orange_stained_glass",
            "minecraft:lime_stained_glass", "minecraft:light_blue_stained_glass", "minecraft:yellow_stained_glass",
            "minecraft:packed_ice", "minecraft:clay_ball", "minecraft:emerald", "minecraft:diamond",
            "minecraft:gold_ingot", "minecraft:wither_skeleton_skull", "minecraft:bone", "minecraft:ender_eye",
            "minecraft:blaze_rod", "minecraft:fishing_rod", "minecraft:nether_wart", "minecraft:wheat",
            "minecraft:oak_sapling", "minecraft:chest", "minecraft:compass");
    private static final Set<String> SUGGESTED_IDS = Set.copyOf(SUGGESTED);

    /** One item. Its translated name is only built when it is shown in a tooltip or searched. */
    private static final class Entry {
        private final Item item;
        private final String id;
        private Component name;
        private String search;

        Entry(Item item, String id) {
            this.item = item;
            this.id = id;
        }

        String id() {
            return id;
        }

        Component name() {
            if (name == null) name = new ItemStack(item).getHoverName();
            return name;
        }

        String search() {
            if (search == null) {
                String path = id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
                search = (name().getString() + " " + path.replace('_', ' ') + " " + id).toLowerCase(Locale.ROOT);
            }
            return search;
        }
    }

    private final Screen parent;
    private final String zoneId;
    private final Consumer<String> onPicked;
    private final ScrollState scroll = new ScrollState();
    private List<Entry> all = List.of();
    private List<Entry> shown = List.of();
    private String selectedId;
    private boolean glint;
    private int suggestedCount;
    private String lastQuery = "";

    private EditBox searchBox;
    private GuiTokens.StyledCheckbox glintBox;
    private IconGrid grid;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int gridX;
    private int gridY;
    private int gridW;
    private int gridH;
    private int cols = 1;

    public RouteIconPickerScreen(Screen parent, String currentSpec, String zoneId, Consumer<String> onPicked) {
        super(Component.translatable("waypointer.screen.route_icon.title"));
        this.parent = parent;
        this.zoneId = zoneId;
        this.onPicked = onPicked;
        String current = RouteIcon.normalize(currentSpec);
        this.selectedId = current.isEmpty() ? null : RouteIcon.itemId(current);
        this.glint = RouteIcon.glint(current);
    }

    public static void open(Screen parent, String currentSpec, String zoneId, Consumer<String> onPicked) {
        MinecraftCompat.setScreen(Minecraft.getInstance(),
                new RouteIconPickerScreen(parent, currentSpec, zoneId, onPicked));
    }

    @Override
    protected void init() {
        if (all.isEmpty()) all = entries();
        panelW = Math.min(MAX_W, width - PAD_OUTER * 2);
        panelH = Math.min(MAX_H, height - PAD_OUTER * 2);
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        int inner = panelX + PAD_OUTER;
        int innerW = panelW - PAD_OUTER * 2;

        int searchY = panelY + PAD_OUTER + PREVIEW + GAP;
        String query = searchBox == null ? "" : searchBox.getValue();
        searchBox = new EditBox(font, inner, searchY, innerW, BTN_H,
                Component.translatable("waypointer.screen.route_icon.search"));
        searchBox.setHint(Component.translatable("waypointer.screen.route_icon.search"));
        searchBox.setMaxLength(SEARCH_MAX_LENGTH);
        searchBox.setValue(query);
        searchBox.setResponder(value -> filter());
        addRenderableWidget(searchBox);

        int footerY = panelY + panelH - PAD_OUTER - BTN_H;
        gridX = inner;
        gridY = searchY + BTN_H + GAP;
        gridW = innerW;
        gridH = Math.max(CELL, footerY - GAP - gridY);
        // The last column stops short of the scrollbar's grab area, like the divider line.
        cols = Math.max(1, (gridW - CELL_INSET * 2 - ScrollState.BAR_HIT_W) / CELL);
        grid = addRenderableWidget(new IconGrid());

        Component shimmer = Component.translatable("waypointer.screen.route_icon.glint");
        glintBox = styledCheckbox(inner, footerY, BTN_H, shimmer, glint, on -> glint = on, null);
        addRenderableWidget(glintBox);

        Component saveLabel = Component.translatable("waypointer.screen.color_picker.save");
        Component cancelLabel = Component.translatable("gui.cancel");
        Component zoneLabel = Component.translatable("waypointer.screen.route_icon.zone_default");
        int buttonW = Math.max(BUTTON_MIN_W, Math.max(font.width(saveLabel), font.width(cancelLabel)) + LABEL_PAD);
        int zoneW = font.width(zoneLabel) + LABEL_PAD;
        int right = panelX + panelW - PAD_OUTER;
        addRenderableWidget(styledButton(right - buttonW, footerY, buttonW, BTN_H, saveLabel, b -> save(), null));
        addRenderableWidget(styledButton(right - buttonW * 2 - GAP_TIGHT, footerY, buttonW, BTN_H,
                cancelLabel, b -> onClose(), null));
        addRenderableWidget(styledButton(right - buttonW * 2 - GAP_TIGHT * 2 - zoneW, footerY, zoneW, BTN_H,
                zoneLabel, b -> {
                    onPicked.accept(RouteIcon.NONE);
                    onClose();
                }, null));
        filter();
        setInitialFocus(searchBox);
    }

    private static List<Entry> entries() {
        List<Entry> list = new ArrayList<>();
        for (Item item : RouteIcons.allItems()) list.add(new Entry(item, RouteIcons.id(item)));
        return List.copyOf(list);
    }

    private void filter() {
        String query = searchBox == null ? "" : searchBox.getValue().strip().toLowerCase(Locale.ROOT);
        if (!query.equals(lastQuery)) scroll.reset();
        lastQuery = query;
        List<Entry> result = new ArrayList<>();
        suggestedCount = 0;
        if (query.isEmpty()) {
            Map<String, Entry> byId = new HashMap<>();
            for (Entry entry : all) {
                if (SUGGESTED_IDS.contains(entry.id())) byId.put(entry.id(), entry);
            }
            Set<String> added = new HashSet<>();
            for (String id : SUGGESTED) {
                Entry entry = byId.get(id);
                if (entry != null && added.add(id)) result.add(entry);
            }
            suggestedCount = result.size();
            for (Entry entry : all) {
                if (!SUGGESTED_IDS.contains(entry.id())) result.add(entry);
            }
        } else {
            String[] words = query.split("\\s+");
            for (Entry entry : all) {
                boolean match = true;
                for (String word : words) {
                    if (!entry.search().contains(word)) {
                        match = false;
                        break;
                    }
                }
                if (match) result.add(entry);
            }
        }
        shown = result;
        scroll.setBounds(gridH, contentHeight());
    }

    private int suggestedRows() {
        return lastQuery.isEmpty() && suggestedCount > 0 ? (suggestedCount + cols - 1) / cols : 0;
    }

    /** Grid cell of the i-th shown entry; suggestions fill whole rows before the rest start. */
    private int cell(int i) {
        int rows = suggestedRows();
        int suggested = rows > 0 ? suggestedCount : 0;
        return i < suggested ? i : i + rows * cols - suggested;
    }

    /** Inverse of {@link #cell}: the shown entry in a grid cell, or -1 for an empty cell. */
    private int indexAtCell(int cell) {
        if (cell < 0) return -1;
        int rows = suggestedRows();
        int suggested = rows > 0 ? suggestedCount : 0;
        int index;
        if (cell < suggested) {
            index = cell;
        } else if (cell < rows * cols) {
            return -1;
        } else {
            index = cell - rows * cols + suggested;
        }
        return index < shown.size() ? index : -1;
    }

    private int rowCount() {
        return shown.isEmpty() ? 0 : cell(shown.size() - 1) / cols + 1;
    }

    private int contentHeight() {
        return rowCount() * CELL + (suggestedRows() > 0 ? GAP : 0) + CELL_INSET * 2;
    }

    /** Top of a row in content coordinates (before scrolling). */
    private int rowTop(int row) {
        int gap = suggestedRows() > 0 && row >= suggestedRows() ? GAP : 0;
        return CELL_INSET + row * CELL + gap;
    }

    private int indexAt(double mouseX, double mouseY) {
        if (!Rect.contains(gridX, gridY, gridW, gridH, mouseX, mouseY)) return -1;
        int column = (int) Math.floor((mouseX - gridX - CELL_INSET) / CELL);
        if (column < 0 || column >= cols) return -1;
        double contentY = mouseY - gridY + scroll.offset();
        int suggested = suggestedRows();
        int row;
        if (suggested > 0 && contentY >= rowTop(suggested)) {
            row = suggested + (int) Math.floor((contentY - rowTop(suggested)) / CELL);
        } else {
            double local = contentY - CELL_INSET;
            if (local < 0) return -1;
            row = (int) Math.floor(local / CELL);
            if (suggested > 0 && row >= suggested) return -1;
        }
        return indexAtCell(row * cols + column);
    }

    private int selectedIndex() {
        if (selectedId == null) return -1;
        for (int i = 0; i < shown.size(); i++) {
            if (shown.get(i).id().equals(selectedId)) return i;
        }
        return -1;
    }

    private void select(int index) {
        if (index < 0 || index >= shown.size()) return;
        selectedId = shown.get(index).id();
        int row = cell(index) / cols;
        scroll.ensureVisible(rowTop(row), rowTop(row) + CELL);
    }

    /** Moves the selection by whole columns or rows; rows skip the empty tail of the suggestions. */
    private void moveSelection(int dx, int dy) {
        if (shown.isEmpty()) return;
        int current = selectedIndex();
        if (current < 0) {
            select(0);
            return;
        }
        if (dx != 0) {
            select(MathUtil.clampLowWins(current + dx, 0, shown.size() - 1));
            return;
        }
        int cell = cell(current);
        int column = cell % cols;
        int row = cell / cols + dy;
        int rows = rowCount();
        while (row >= 0 && row < rows) {
            for (int c = column; c >= 0; c--) {
                int index = indexAtCell(row * cols + c);
                if (index >= 0) {
                    select(index);
                    return;
                }
            }
            row += dy;
        }
    }

    private String currentSpec() {
        return selectedId == null ? RouteIcon.NONE : RouteIcon.of(selectedId, glint);
    }

    private void save() {
        onPicked.accept(currentSpec());
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + panelW, panelY + panelH);

        int inner = panelX + PAD_OUTER;
        int top = panelY + PAD_OUTER;
        String spec = selectedId == null ? RouteIcon.zoneDefault(zoneId) : currentSpec();
        RouteIcons.slotted(g, spec, inner, top, PREVIEW, PREVIEW_ITEM);
        int textX = inner + PREVIEW + GAP;
        int textW = panelX + panelW - PAD_OUTER - textX;
        g.text(font, TextFit.ellipsize(font, title.getString(), textW), textX, top + 5, TEXT, false);
        Component name = selectedId == null
                ? Component.translatable("waypointer.screen.route_icon.using_zone")
                : RouteIcons.stack(currentSpec()).getHoverName();
        g.text(font, TextFit.ellipsize(font, name.getString(), textW), textX, top + 19, TEXT_DIM, false);

        int hovered = indexAt(mouseX, mouseY);
        drawGrid(g, hovered);
        if (glintBox != null) {
            g.text(font, Component.translatable("waypointer.screen.route_icon.glint"),
                    glintBox.getX() + BTN_H + GAP_TIGHT, opticalTextY(glintBox.getY(), BTN_H), TEXT, false);
        }

        super.extractRenderState(g, mouseX, mouseY, partial);
        if (hovered >= 0) {
            Entry entry = shown.get(hovered);
            g.setTooltipForNextFrame(font, List.of(
                    entry.name().getVisualOrderText(),
                    Component.literal(entry.id()).withStyle(ChatFormatting.DARK_GRAY).getVisualOrderText()),
                    mouseX, mouseY);
        }
    }

    private void drawGrid(GuiGraphicsExtractor g, int hovered) {
        g.fill(gridX, gridY, gridX + gridW, gridY + gridH, GRID_BACKGROUND);
        g.enableScissor(gridX, gridY, gridX + gridW, gridY + gridH);
        int suggested = suggestedRows();
        if (suggested > 0) {
            int lineY = gridY + rowTop(suggested) - scroll.offset() - GAP / 2 - 1;
            g.fill(gridX + CELL_INSET, lineY, gridX + gridW - CELL_INSET - ScrollState.BAR_HIT_W, lineY + 1, BORDER);
        }
        boolean keyboard = grid != null && grid.isFocused();
        int firstRow = Math.max(0, (scroll.offset() - CELL_INSET - GAP) / CELL);
        for (int row = firstRow; row < rowCount(); row++) {
            int y = gridY + rowTop(row) - scroll.offset();
            if (y >= gridY + gridH) break;
            for (int column = 0; column < cols; column++) {
                int index = indexAtCell(row * cols + column);
                if (index < 0) continue;
                Entry entry = shown.get(index);
                int x = gridX + CELL_INSET + column * CELL;
                boolean chosen = entry.id().equals(selectedId);
                if (chosen) {
                    g.fill(x, y, x + CELL, y + CELL, CHOSEN_FILL);
                    Surfaces.outline(g, x, y, x + CELL, y + CELL, keyboard ? TEXT : ACCENT);
                } else if (index == hovered) {
                    g.fill(x, y, x + CELL, y + CELL, HOVER);
                }
                RouteIcons.draw(g, chosen && glint ? entry.id() + "*" : entry.id(),
                        x + ITEM_INSET, y + ITEM_INSET, ITEM_SIZE);
            }
        }
        g.disableScissor();
        if (shown.isEmpty()) {
            Component none = Component.translatable("waypointer.screen.route_icon.no_results");
            g.text(font, none, gridX + (gridW - font.width(none)) / 2, gridY + gridH / 2 - font.lineHeight / 2,
                    TEXT_MUTED, false);
        }
        scroll.drawBar(g, gridX + gridW - 1, gridY + 2, gridH - 4, false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == MOUSE_BUTTON_LEFT && scroll.pressBar(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (scroll.dragBar(event.y())) return true;
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (scroll.releaseBar()) return true;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (Rect.contains(gridX, gridY, gridW, gridH, mouseX, mouseY)) {
            scroll.scroll(vertical, CELL * SCROLL_ROWS_PER_NOTCH);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (Surfaces.seeThroughBackground(g, width, height)) return;
        super.extractBackground(g, mouseX, mouseY, partial);
    }

    /**
     * The icon grid as a focusable widget: clicking selects (double-click saves), and with focus the
     * arrow keys move the selection and Enter or Space saves it. The screen draws its contents.
     */
    private final class IconGrid extends AbstractWidget {
        IconGrid() {
            super(gridX, gridY, gridW, gridH, Component.translatable("waypointer.screen.route_icon.title"));
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            int index = indexAt(event.x(), event.y());
            if (index < 0) return;
            boolean same = shown.get(index).id().equals(selectedId);
            selectedId = shown.get(index).id();
            if (doubleClick && same) save();
        }

        @Override
        protected boolean isValidClickButton(MouseButtonInfo info) {
            return info.button() == MOUSE_BUTTON_LEFT;
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            switch (event.key()) {
                case KEY_LEFT -> moveSelection(-1, 0);
                case KEY_RIGHT -> moveSelection(1, 0);
                case KEY_UP -> moveSelection(0, -1);
                case KEY_DOWN -> moveSelection(0, 1);
                case KEY_ENTER, KEY_KP_ENTER, KEY_SPACE -> {
                    if (selectedId != null) save();
                }
                default -> {
                    return false;
                }
            }
            return true;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
