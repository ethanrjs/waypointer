package com.babbur.waypointer.crystal;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.crystal.CrystalHollowsMinimapLayout.Rect;
import com.babbur.waypointer.screen.ui.Theme;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class CrystalHollowsMinimap implements HudElement {
    /** The minimap's colours, ARGB. */
    private static final class Palette {
        static final int FRAME = 0xFF39454D;
        static final int FRAME_HIGHLIGHT = 0xFF52616A;
        static final int PANEL = 0xF213191F;
        static final int DIVIDER = 0xFF2D3C44;
        static final int FOOTER_DIVIDER = 0xFF2B3B42;
        static final int JUNGLE_TOP = 0xFF294D3D;
        static final int JUNGLE_BOTTOM = 0xFF1B302A;
        static final int JUNGLE_LABEL = 0xFFA3CBB0;
        static final int MITHRIL_TOP = 0xFF294751;
        static final int MITHRIL_BOTTOM = 0xFF1C2D38;
        static final int MITHRIL_LABEL = 0xFFA5CED8;
        static final int GOBLIN_TOP = 0xFF493D2D;
        static final int GOBLIN_BOTTOM = 0xFF302921;
        static final int GOBLIN_LABEL = 0xFFD0BD99;
        static final int PRECURSOR_TOP = 0xFF353D56;
        static final int PRECURSOR_BOTTOM = 0xFF252B40;
        static final int PRECURSOR_LABEL = 0xFFB6C0DF;
        static final int MAGMA_TOP = 0xFF493026;
        static final int MAGMA_BOTTOM = 0xFF291F20;
        static final int MAGMA_LABEL = 0xFFE6B493;
        static final int QUADRANT_LINE = 0x304FB3C4;
        static final int GRID_TICK = 0x608CA3AB;
        static final int GRID_DOT = 0x248CA3AB;
        static final int TARGET = 0xFFFFE6A5;
        static final int TARGET_LINE = 0xC0F4D99F;
        static final int MARKER_TINT = 0xFFF2F8EF;
        static final int MARKER_OUTLINE = 0xFF101216;
        static final int LABEL_PLATE = 0xBC111B22;
        static final int GEM_SHADE = 0xFF111B22;
        static final int WHITE = 0xFFFFFFFF;
        static final int HUB_RIM = 0xFF536971;
        static final int HUB_UPPER = 0xFF28383E;
        static final int HUB_LOWER = 0xFF223037;
        static final int HUB_TOP_EDGE = 0xFF82979B;
        static final int HUB_BOTTOM_EDGE = 0xFF172329;
        /** Corner studs, NW NE SW SE, in the quadrant colours. */
        static final int[] HUB_STUDS = {0xFF89AC8E, 0xFF8CB4BB, 0xFFBBA078, 0xFF929FBF};
        static final int[] HUB_STUDS_MAGMA = {0xFFA77858, 0xFFA77858, 0xFFCB9862, 0xFFCB9862};
        static final int CRYSTAL_OUTLINE = 0xFF13242B;
        static final int CRYSTAL_LIGHT = 0xFFB5EFE5;
        static final int CRYSTAL_MID = 0xFF69BFC5;
        static final int CRYSTAL_DARK = 0xFF378FA5;
        static final int CRYSTAL_SHINE = 0xFFE0FAEB;
        static final int ARROW = 0xFFF1F8FA;
        static final int ARROW_OUTLINE = 0xFF101820;

        private Palette() {}
    }


    private static final Map<String, String> TEXT = new HashMap<>();
    private static final Map<CrystalHollowsStructure, String> ABBREVIATIONS =
            new EnumMap<>(CrystalHollowsStructure.class);
    private static final Map<CrystalHollowsStructure, String> STRUCTURE_NAMES =
            new EnumMap<>(CrystalHollowsStructure.class);
    private static Language textLanguage;

    private final CrystalHollowsTracker tracker;
    private final WaypointerConfig config;

    public CrystalHollowsMinimap(CrystalHollowsTracker tracker, WaypointerConfig config) {
        this.tracker = tracker;
        this.config = config;
    }

    public void install() {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "crystal_hollows_minimap"), this);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker tick) {
        Minecraft client = Minecraft.getInstance();
        var screen = MinecraftCompat.screen(client);
        if (!config.crystalHollowsEnabled() || !config.crystalHollowsMinimap() || !tracker.active()
                || client.player == null || client.level == null
                || screen != null && !(screen instanceof ChatScreen)) return;
        var target = tracker.compassNavigationTarget();
        var layout = CrystalHollowsMinimapLayout.fit(g.guiWidth(), g.guiHeight(),
                config.crystalHollowsMinimapSize(), config.crystalHollowsMinimapCorner(), target != null,
                config.minimapScale(), config.minimapCustomPosition(), config.minimapPositionX(), config.minimapPositionY());
        if (layout == null) return;
        var player = client.player;
        List<StructureSighting> sightings = List.of();
        if (tracker.lobby() != null) {
            sightings = new ArrayList<>();
            for (StructureSighting sighting : tracker.lobby().sightings()) {
                if (tracker.detectionEnabled(sighting)) sightings.add(sighting);
            }
        }
        draw(g, layout, player.getX(), player.getY(), player.getZ(), player.getYRot(),
                sightings, target, config.crystalHollowsMinimapLabels(),
                config.crystalHollowsShowRoughMarkers());
    }

    public static void draw(GuiGraphicsExtractor g, CrystalHollowsMinimapLayout layout,
                            double playerX, double playerY, double playerZ, float yaw,
                            List<StructureSighting> sightings, StructureSighting target,
                            boolean labels, boolean showRough) {
        var font = Minecraft.getInstance().font;
        int x = layout.mapX(), y = layout.mapY(), size = layout.size();
        g.nextStratum();
        panel(g, layout.x(), layout.y(), layout.width(), layout.height(), Palette.FRAME);
        panel(g, layout.x() + 1, layout.y() + 1, layout.width() - 2, layout.height() - 2, Palette.PANEL);
        g.fill(layout.x() + 3, layout.y(), layout.x() + layout.width() - 3, layout.y() + 1, Palette.FRAME_HIGHLIGHT);
        gem(g, x + 3, layout.y() + CrystalHollowsMinimapLayout.HEADER / 2, Theme.ACCENT);
        int titleX = x + CrystalHollowsMinimapLayout.PADDING * 2;
        int titleWidth = x + size - titleX;
        String title = font.width(text("title")) <= titleWidth ? text("title") : text("short_title");
        title = font.plainSubstrByWidth(title, titleWidth);
        drawText(g, title, titleX,
                Math.round(layout.y() + 1 + (CrystalHollowsMinimapLayout.HEADER - 1 - inkHeight(title)) / 2f),
                Theme.TEXT);
        g.fill(x, y - 2, x + size, y - 1, Palette.DIVIDER);

        boolean magma = playerY < 64;
        int half = size / 2;
        if (magma) region(g, x, y, size, size, Palette.MAGMA_TOP, Palette.MAGMA_BOTTOM);
        else {
            region(g, x, y, half, half, Palette.JUNGLE_TOP, Palette.JUNGLE_BOTTOM);
            region(g, x + half, y, size - half, half, Palette.MITHRIL_TOP, Palette.MITHRIL_BOTTOM);
            region(g, x, y + half, half, size - half, Palette.GOBLIN_TOP, Palette.GOBLIN_BOTTOM);
            region(g, x + half, y + half, size - half, size - half, Palette.PRECURSOR_TOP, Palette.PRECURSOR_BOTTOM);
            g.pose().pushMatrix();
            g.pose().translate(x + size / 2f - 0.5f, y);
            g.fill(0, 0, 1, size, Palette.QUADRANT_LINE);
            g.pose().popMatrix();
            g.pose().pushMatrix();
            g.pose().translate(x, y + size / 2f - 0.5f);
            g.fill(0, 0, size, 1, Palette.QUADRANT_LINE);
            g.pose().popMatrix();
        }
        for (int coordinate = 256; coordinate < CrystalHollowsGeometry.MAX_XZ; coordinate += 128) {
            int offset = layout.project(coordinate);
            int tickLength = coordinate % 256 == 0 ? 3 : 2;
            g.fill(x + offset, y, x + offset + 1, y + tickLength, Palette.GRID_TICK);
            g.fill(x, y + offset, x + tickLength, y + offset + 1, Palette.GRID_TICK);
            g.fill(x + offset, y + size - tickLength, x + offset + 1, y + size, Palette.GRID_TICK);
            g.fill(x + size - tickLength, y + offset, x + size, y + offset + 1, Palette.GRID_TICK);
            for (int coordinateZ = 256; coordinateZ < CrystalHollowsGeometry.MAX_XZ; coordinateZ += 128) {
                int offsetZ = layout.project(coordinateZ);
                g.fill(x + offset, y + offsetZ, x + offset + 1, y + offsetZ + 1, Palette.GRID_DOT);
            }
        }
        g.nextStratum();
        List<StructureSighting> visible = new ArrayList<>(sightings.size());
        for (StructureSighting sighting : sightings) {
            if (CrystalHollowsMinimapLayout.contains(sighting.x(), sighting.z())
                    && (showRough || !sighting.approximate())
                    && sighting.structure() != CrystalHollowsStructure.CRYSTAL_NUCLEUS) visible.add(sighting);
        }
        List<Rect> occupied = new ArrayList<>();
        if (target != null && CrystalHollowsMinimapLayout.contains(target.x(), target.z())) {
            occupied.add(new Rect(x + layout.marker(target.x()) - 8,
                    y + layout.marker(target.z()) - 8, 17, 17));
        }
        for (StructureSighting sighting : visible) {
            occupied.add(new Rect(x + layout.marker(sighting.x()) - 5,
                    y + layout.marker(sighting.z()) - 5, 11, 11));
        }
        int px = x + layout.marker(playerX), py = y + layout.marker(playerZ);
        occupied.add(new Rect(px - 7, py - 7, 15, 15));
        Rect nucleus = layout.nucleus();
        occupied.add(new Rect(nucleus.x() - 3, nucleus.y() - 3, nucleus.width() + 6, nucleus.height() + 6));
        if (labels) {
            if (magma) {
                occupied.add(centered(g, text("magma"), x + size / 2f, y + 13, size - 12, Palette.MAGMA_LABEL, occupied,
                        new Rect(x, y, size, size)));
            } else {
                occupied.add(centered(g, text("jungle"), x + size / 4f, y + size / 4f, half - 8, Palette.JUNGLE_LABEL, occupied,
                        new Rect(x, y, half, half)));
                occupied.add(centered(g, text("mithril"), x + size * 3 / 4f, y + size / 4f, half - 8, Palette.MITHRIL_LABEL, occupied,
                        new Rect(x + half, y, size - half, half)));
                occupied.add(centered(g, text("goblin"), x + size / 4f, y + size * 3 / 4f, half - 8, Palette.GOBLIN_LABEL, occupied,
                        new Rect(x, y + half, half, size - half)));
                occupied.add(centered(g, text("precursor"), x + size * 3 / 4f, y + size * 3 / 4f, half - 8, Palette.PRECURSOR_LABEL, occupied,
                        new Rect(x + half, y + half, size - half, size - half)));
            }
        }

        g.enableScissor(x, y, x + size, y + size);
        if (target != null && CrystalHollowsMinimapLayout.contains(target.x(), target.z())) {
            line(g, px, py, x + layout.marker(target.x()), y + layout.marker(target.z()), Palette.TARGET_LINE);
        }
        boolean playerOnHub = CrystalHollowsMinimapLayout.contains(playerX, playerZ)
                && Math.abs(px + 0.5 - (nucleus.x() + nucleus.width() / 2.0)) < 5
                && Math.abs(py + 0.5 - (nucleus.y() + nucleus.height() / 2.0)) < 5;
        nucleus(g, nucleus, magma, playerOnHub);
        for (StructureSighting sighting : visible) {
            boolean rough = sighting.approximate();
            int sx = x + layout.marker(sighting.x()), sy = y + layout.marker(sighting.z());
            int color = mix(0xFF000000 | sighting.structure().rgb(), Palette.MARKER_TINT, 0.3);
            diamond(g, sx, sy, 4, Palette.MARKER_OUTLINE, true);
            if (rough) diamond(g, sx, sy, 3, color, false);
            else gem(g, sx, sy, color);
            if (labels) {
                String label = abbreviation(sighting.structure());
                boolean navigating = target != null && sighting.structure() == target.structure()
                        && sighting.position().equals(target.position());
                Rect placed = layout.label(sx, sy, inkWidth(label), occupied, navigating ? 11 : 8);
                if (placed != null) {
                    Rect plate = new Rect(placed.x() - 2, placed.y() - 1, placed.width() + 4, 11);
                    occupied.add(plate);
                    panel(g, plate.x(), plate.y(), plate.width(), plate.height(), Palette.LABEL_PLATE);
                    g.text(font, label, placed.x(), placed.y() + 1, Theme.TEXT, false);
                }
            }
        }
        if (target != null && CrystalHollowsMinimapLayout.contains(target.x(), target.z())) {
            int tx = x + layout.marker(target.x()), ty = y + layout.marker(target.z());
            for (int dx : new int[]{-1, 1}) for (int dy : new int[]{-1, 1}) {
                int cx = tx + dx * 6, cy = ty + dy * 6;
                g.fill(Math.min(cx, cx - dx * 2), cy, Math.max(cx, cx - dx * 2) + 1, cy + 1, Palette.TARGET);
                g.fill(cx, Math.min(cy, cy - dy * 2), cx + 1, Math.max(cy, cy - dy * 2) + 1, Palette.TARGET);
            }
        }
        if (CrystalHollowsMinimapLayout.contains(playerX, playerZ)) {
            g.pose().pushMatrix();
            g.pose().translate(x + layout.markerCenter(playerX), y + layout.markerCenter(playerZ));
            g.pose().rotate((float) Math.toRadians(yaw + 180));
            g.pose().translate(-0.5f, -0.5f);
            arrow(g);
            g.pose().popMatrix();
        }
        g.disableScissor();

        if (target == null || !layout.navigation()) return;
        String area = structureName(target.structure());
        g.fill(x, y + size + 1, x + size, y + size + 2, Palette.FOOTER_DIVIDER);
        String distance = Math.round(Math.hypot(target.y() - playerY,
                Math.hypot(target.x() - playerX, target.z() - playerZ))) + "m";
        int reservedWidth = font.width(distance) + 7;
        area = font.plainSubstrByWidth(area, size - reservedWidth);
        int footerTop = y + size + 2;
        int footerBottom = layout.y() + layout.height() - 1;
        int footerY = Math.round(footerTop + (footerBottom - footerTop - inkHeight(area)) / 2f);
        drawText(g, area, x, footerY, Palette.TARGET);
        drawText(g, distance, x + size - inkWidth(distance),
                Math.round(footerTop + (footerBottom - footerTop - inkHeight(distance)) / 2f), Theme.TEXT_DIM);
    }

    private static void nucleus(GuiGraphicsExtractor g, Rect hub, boolean magma, boolean playerOnHub) {
        int x = hub.x(), y = hub.y(), size = hub.width();
        int bevel = Math.max(2, size / 6);
        for (int row = 0; row < size; row++) {
            int inset = Math.max(0, bevel - Math.min(row, size - 1 - row));
            g.fill(x + inset, y + row, x + size - inset, y + row + 1, Palette.HUB_RIM);
            if (row > 0 && row < size - 1) {
                g.fill(x + inset + 1, y + row, x + size - inset - 1, y + row + 1,
                        row < size / 2 ? Palette.HUB_UPPER : Palette.HUB_LOWER);
            }
        }
        g.fill(x + bevel, y, x + size - bevel, y + 1, Palette.HUB_TOP_EDGE);
        g.fill(x + bevel, y + size - 1, x + size - bevel, y + size, Palette.HUB_BOTTOM_EDGE);
        if (size >= 14) {
            int[] colors = magma ? Palette.HUB_STUDS_MAGMA : Palette.HUB_STUDS;
            for (int corner = 0; corner < 4; corner++) {
                int sx = x + ((corner & 1) == 0 ? 3 : size - 5);
                int sy = y + ((corner & 2) == 0 ? 3 : size - 5);
                g.fill(sx, sy, sx + 2, sy + 2, colors[corner]);
            }
        }
        if (playerOnHub) return;
        int crystalHeight = Math.min(9, size - 4);
        if ((crystalHeight & 1) != (size & 1)) crystalHeight--;
        int top = y + (size - crystalHeight) / 2;
        int middle = x + size / 2;
        int leftCenter = middle - ((size & 1) == 0 ? 1 : 0);
        for (int row = 0; row < crystalHeight; row++) {
            int spread = row == 0 || row == crystalHeight - 1 ? 0 : 1;
            g.fill(leftCenter - spread - 1, top + row, middle + spread + 2, top + row + 1, Palette.CRYSTAL_OUTLINE);
            g.fill(leftCenter - spread, top + row, middle + 1, top + row + 1,
                    row < crystalHeight / 2 ? Palette.CRYSTAL_LIGHT : Palette.CRYSTAL_MID);
            g.fill(middle + 1, top + row, middle + spread + 1, top + row + 1, Palette.CRYSTAL_DARK);
        }
        g.fill(leftCenter, top, middle + 1, top + 2, Palette.CRYSTAL_SHINE);
    }

    private static String text(String key) {
        forgetTextOfAnotherLanguage();
        return TEXT.computeIfAbsent(key,
                k -> Component.translatable("waypointer.crystal.minimap." + k).getString());
    }

    private static String abbreviation(CrystalHollowsStructure structure) {
        forgetTextOfAnotherLanguage();
        return ABBREVIATIONS.computeIfAbsent(structure, s -> Component.translatable(
                "waypointer.crystal.minimap.abbreviation." + s.id()).getString());
    }

    private static String structureName(CrystalHollowsStructure structure) {
        forgetTextOfAnotherLanguage();
        return STRUCTURE_NAMES.computeIfAbsent(structure, s -> Component.translatable(
                "waypointer.crystal.structure." + s.id()).getString());
    }

    private static void forgetTextOfAnotherLanguage() {
        Language language = Language.getInstance();
        if (language == textLanguage) return;
        TEXT.clear();
        ABBREVIATIONS.clear();
        STRUCTURE_NAMES.clear();
        textLanguage = language;
    }

    private static int inkWidth(String text) {
        return Math.max(0, Minecraft.getInstance().font.width(text) - 1);
    }

    private static int inkHeight(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 127 || "gjpqy".indexOf(c) >= 0) return 8;
        }
        return 7;
    }

    private static void drawText(GuiGraphicsExtractor g, String text, float x, float y, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.text(Minecraft.getInstance().font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private static Rect centered(GuiGraphicsExtractor g, String text, float x, float y, int width, int color,
                                 List<Rect> occupied, Rect area) {
        var font = Minecraft.getInstance().font;
        float scale = Math.min(1.0f, (float) width / Math.max(1, inkWidth(text)));
        if (scale < 0.7f) return new Rect((int) x, (int) y, 0, 0);
        float actualWidth = inkWidth(text) * scale;
        float actualHeight = inkHeight(text) * scale;
        for (int offset : new int[]{0, 12, -12, 24, -24, 36, -36}) {
            int left = Math.round(x - actualWidth / 2f), top = Math.round(y - actualHeight / 2f) + offset;
            Rect bounds = new Rect(left - 2, top - 1, (int) Math.ceil(actualWidth) + 4,
                    (int) Math.ceil(actualHeight) + 2);
            if (bounds.y() < area.y() + 2 || bounds.y() + bounds.height() > area.y() + area.height() - 2) continue;
            if (occupied.stream().anyMatch(bounds::overlaps)) continue;
            g.pose().pushMatrix();
            g.pose().translate(left, top);
            g.pose().scale(scale, scale);
            g.text(font, text, 0, 0, color, false);
            g.pose().popMatrix();
            return bounds;
        }
        return new Rect((int) x, (int) y, 0, 0);
    }

    private static void panel(GuiGraphicsExtractor g, int x, int y, int width, int height, int color) {
        g.fill(x + 2, y, x + width - 2, y + height, color);
        g.fill(x + 1, y + 1, x + 2, y + height - 1, color);
        g.fill(x + width - 2, y + 1, x + width - 1, y + height - 1, color);
        g.fill(x, y + 2, x + 1, y + height - 2, color);
        g.fill(x + width - 1, y + 2, x + width, y + height - 2, color);
    }

    private static void region(GuiGraphicsExtractor g, int x, int y, int width, int height, int top, int bottom) {
        g.fillGradient(x, y, x + width, y + height, top, bottom);
    }

    private static int mix(int a, int b, double amount) {
        int color = 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int channel = (a >> shift) & 255;
            color |= (int) Math.round(channel + (((b >> shift) & 255) - channel) * amount) << shift;
        }
        return color;
    }

    private static void gem(GuiGraphicsExtractor g, int x, int y, int color) {
        diamond(g, x, y, 3, color, true);
        g.fill(x - 1, y - 2, x, y + 1, mix(color, Palette.WHITE, 0.5));
        g.fill(x, y + 1, x + 1, y + 3, mix(color, Palette.GEM_SHADE, 0.35));
    }

    private static void diamond(GuiGraphicsExtractor g, int x, int y, int radius, int color, boolean filled) {
        for (int dy = -radius; dy <= radius; dy++) {
            int span = radius - Math.abs(dy);
            if (filled) g.fill(x - span, y + dy, x + span + 1, y + dy + 1, color);
            else {
                g.fill(x - span, y + dy, x - span + 1, y + dy + 1, color);
                g.fill(x + span, y + dy, x + span + 1, y + dy + 1, color);
            }
        }
    }

    private static void arrow(GuiGraphicsExtractor g) {
        for (int row = 0; row < 7; row++) {
            int half = row / 2;
            g.fill(-half - 1, row - 5, half + 2, row - 3, Palette.ARROW_OUTLINE);
        }
        for (int row = 0; row < 7; row++) {
            int half = row / 2;
            if (row < 5) g.fill(-half, row - 5, half + 1, row - 4, Palette.ARROW);
            else {
                g.fill(-half, row - 5, 0, row - 4, Palette.ARROW);
                g.fill(1, row - 5, half + 1, row - 4, Palette.ARROW);
            }
        }
    }

    private static void line(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int step = 0; step <= steps; step += 3) {
            double t = steps == 0 ? 0 : (double) step / steps;
            int x = (int) Math.round(x1 + (x2 - x1) * t);
            int y = (int) Math.round(y1 + (y2 - y1) * t);
            g.fill(x, y, x + 1, y + 1, color);
        }
    }
}
