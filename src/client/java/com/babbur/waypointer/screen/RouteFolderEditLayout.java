package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;

final class RouteFolderEditLayout {
    private static final int PANEL_WIDTH = 360;
    private static final int PANEL_HEIGHT = 180;
    private static final int DETAIL_SPACE = 17;
    private static final int LABEL_H = 11;
    private static final int RESET_MAX_W = 64;

    /** Preferred footer button widths; the screen measures its translated labels into these. */
    record ActionWidths(int cancel, int save, int delete) {
        static final ActionWidths DEFAULT = new ActionWidths(60, 64, 64);

        /** Each width grows to fit its measured label, never below the default. */
        ActionWidths atLeast(int cancelLabel, int saveLabel, int deleteLabel) {
            return new ActionWidths(Math.max(cancel, cancelLabel), Math.max(save, saveLabel),
                    Math.max(delete, deleteLabel));
        }
    }

    private RouteFolderEditLayout() {
    }

    static Layout calculate(
            int screenWidth, int screenHeight,
            boolean existingFolder, boolean hasSelection) {
        return calculate(screenWidth, screenHeight, existingFolder, hasSelection, ActionWidths.DEFAULT);
    }

    static Layout calculate(
            int screenWidth, int screenHeight,
            boolean existingFolder, boolean hasSelection, ActionWidths widths) {
        int panelWidth = Math.min(PANEL_WIDTH, Math.max(1, screenWidth - GAP * 2));
        boolean detailVisible = existingFolder || hasSelection;
        int detailSpace = detailVisible ? 0 : DETAIL_SPACE;
        int panelHeight = Math.min(PANEL_HEIGHT - detailSpace, Math.max(1, screenHeight - GAP * 2));
        int panelX = Math.max(0, (screenWidth - panelWidth) / 2);
        int panelY = Math.max(0, (screenHeight - panelHeight) / 2);
        int horizontalPadding = panelWidth < 300 ? GAP : PAD_OUTER;
        int verticalPadding = panelHeight < 160 ? GAP : PAD_OUTER;
        int contentX = panelX + horizontalPadding;
        int contentWidth = Math.max(1, panelWidth - horizontalPadding * 2);

        int footerY = panelY + panelHeight - verticalPadding - BTN_H;

        int oneRowWidth = widths.cancel() + widths.save() + GAP;
        if (existingFolder) oneRowWidth += widths.delete() + GAP;
        boolean wrappedActions = existingFolder && oneRowWidth > contentWidth;

        List<ActionPlacement> actions = new ArrayList<>(4);
        if (wrappedActions) {
            addPair(actions, contentX, contentWidth, footerY,
                    Action.CANCEL, widths.cancel(), Action.SAVE, widths.save());
            int secondaryY = footerY - GAP - BTN_H;
            int deleteWidth = Math.min(widths.delete(), contentWidth);
            actions.add(new ActionPlacement(
                    Action.DELETE, contentX + contentWidth - deleteWidth,
                    secondaryY, deleteWidth));
        } else if (existingFolder) {
            int cursor = contentX + contentWidth;
            cursor -= widths.delete();
            actions.add(new ActionPlacement(Action.DELETE, cursor, footerY, widths.delete()));
            cursor -= GAP + widths.save();
            actions.add(new ActionPlacement(Action.SAVE, cursor, footerY, widths.save()));
            actions.add(new ActionPlacement(
                    Action.CANCEL, contentX, footerY, widths.cancel()));
        } else {
            addPair(actions, contentX, contentWidth, footerY,
                    Action.CANCEL, widths.cancel(), Action.SAVE, widths.save());
        }
        actions.sort(Comparator.comparingInt(ActionPlacement::y)
                .thenComparingInt(ActionPlacement::x));

        int firstActionY = actions.stream()
                .mapToInt(ActionPlacement::y)
                .min()
                .orElse(footerY);
        int titleY = panelY + verticalPadding;
        int detailY = titleY + 14;
        int sectionDividerY = detailY + 13 - detailSpace;
        int nameLabelY = sectionDividerY + GAP;
        int nameFieldY = nameLabelY + LABEL_H;
        int colorLabelY = nameFieldY + BTN_H + GAP;
        int colorControlY = colorLabelY + LABEL_H;
        boolean fieldLabelsVisible = true;
        if (colorControlY + BTN_H + 2 > firstActionY) {
            detailVisible = false;
            fieldLabelsVisible = false;
            sectionDividerY = titleY + 10;
            nameLabelY = titleY + 10;
            nameFieldY = titleY + 12;
            colorLabelY = nameFieldY + BTN_H + GAP_TIGHT;
            colorControlY = colorLabelY;
        }
        int validationY = colorControlY + BTN_H + GAP_TIGHT;
        boolean validationVisible = validationY + 8 + GAP <= firstActionY;

        int previewSize = BTN_H;
        int previewX = contentX;
        int resetWidth = MathUtil.clamp(contentWidth / 4, 1, RESET_MAX_W);
        int resetX = contentX + contentWidth - resetWidth;
        int colorFieldX = previewX + previewSize + GAP_TIGHT;
        int colorFieldWidth = Math.max(1, resetX - GAP_TIGHT - colorFieldX);
        return new Layout(
                panelX, panelY, panelWidth, panelHeight,
                contentX, contentWidth,
                titleY, detailY, sectionDividerY, detailVisible,
                nameLabelY, nameFieldY,
                colorLabelY, colorControlY, fieldLabelsVisible,
                validationY, validationVisible,
                previewX, previewSize, colorFieldX, colorFieldWidth,
                resetX, resetWidth,
                footerY, wrappedActions, List.copyOf(actions));
    }

    private static void addPair(
            List<ActionPlacement> actions, int contentX, int contentWidth, int y,
            Action leftAction, int preferredLeftWidth,
            Action rightAction, int preferredRightWidth) {
        int gap = Math.min(GAP, Math.max(0, contentWidth - 2));
        int available = Math.max(2, contentWidth - gap);
        int leftWidth = preferredLeftWidth;
        int rightWidth = preferredRightWidth;
        if (leftWidth + rightWidth > available) {
            leftWidth = available / 2;
            rightWidth = available - leftWidth;
        }
        actions.add(new ActionPlacement(leftAction, contentX, y, leftWidth));
        actions.add(new ActionPlacement(
                rightAction, contentX + contentWidth - rightWidth, y, rightWidth));
    }

    enum Action {
        CANCEL,
        SAVE,
        DELETE
    }

    record ActionPlacement(Action action, int x, int y, int width) {
        int right() {
            return x + width;
        }
    }

    record Layout(
            int panelX, int panelY, int panelWidth, int panelHeight,
            int contentX, int contentWidth,
            int titleY, int detailY, int sectionDividerY, boolean detailVisible,
            int nameLabelY, int nameFieldY,
            int colorLabelY, int colorControlY, boolean fieldLabelsVisible,
            int validationY, boolean validationVisible,
            int previewX, int previewSize,
            int colorFieldX, int colorFieldWidth,
            int resetX, int resetWidth,
            int footerY, boolean wrappedActions,
            List<ActionPlacement> actions) {

        int panelBottom() {
            return panelY + panelHeight;
        }

        int contentRight() {
            return contentX + contentWidth;
        }

        ActionPlacement action(Action action) {
            return actions.stream()
                    .filter(placement -> placement.action() == action)
                    .findFirst()
                    .orElse(null);
        }
    }
}
