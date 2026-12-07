package com.babbur.waypointer.screen;

import com.babbur.waypointer.screen.ui.Rect;

import static com.babbur.waypointer.screen.GroupEditGeometry.ROUTE_LIST_INSET;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.GuiTokens.SIDEBAR_W;

/**
 * Where the route editor's sidebar and waypoint list sit. It only depends on the screen size and
 * the footer, so the screen computes it once per {@code init} instead of on every query.
 */
record GroupEditLayout(int top, int bottom, int sidebarLeft, int sidebarRight, int mainLeft, int mainRight) {

    /** Height reserved above the panels for the title line and the notice line under it. */
    static final int HEADER_H = 10 + GAP_SECTION;

    static GroupEditLayout of(int screenWidth, int screenHeight, int footerSpace) {
        int top = PAD_OUTER + HEADER_H;
        int bottom = GroupEditGeometry.contentBottom(screenHeight, footerSpace);
        int sidebarLeft = PAD_OUTER;
        int sidebarRight = sidebarLeft + SIDEBAR_W;
        return new GroupEditLayout(top, bottom, sidebarLeft, sidebarRight,
                sidebarRight + GAP_SECTION, screenWidth - PAD_OUTER);
    }

    int listTop() {
        return top + ROUTE_LIST_INSET;
    }

    int listBottom() {
        return bottom - ROUTE_LIST_INSET;
    }

    int listHeight() {
        return Math.max(0, listBottom() - listTop());
    }

    int rowLeft() {
        return mainLeft + ROUTE_LIST_INSET;
    }

    int rowRight() {
        return mainRight - ROUTE_LIST_INSET;
    }

    int sidebarViewportTop() {
        return top + GAP;
    }

    int sidebarViewportBottom() {
        return Math.max(sidebarViewportTop(), bottom - GAP);
    }

    int sidebarViewportHeight() {
        return sidebarViewportBottom() - sidebarViewportTop();
    }

    boolean inMain(double x, double y) {
        return Rect.containsEdges(mainLeft, top, mainRight, bottom, x, y);
    }

    boolean inSidebar(double x, double y) {
        return Rect.containsEdges(sidebarLeft, top, sidebarRight, bottom, x, y);
    }
}
