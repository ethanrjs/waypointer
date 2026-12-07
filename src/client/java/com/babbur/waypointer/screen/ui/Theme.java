package com.babbur.waypointer.screen.ui;

/**
 * Spacing and colour tokens shared by every Waypointer screen. {@code GuiTokens} re-exports these
 * under the names the screens already use; new code can import them from here.
 */
public final class Theme {

    public static final int GAP_TIGHT = 4;
    public static final int GAP = 8;
    public static final int GAP_SECTION = 16;
    public static final int PAD_OUTER = 16;
    public static final int BTN_H = 20;
    public static final int ROW_H = 22;

    /** Height of one line of body text, including leading. */
    public static final int LINE_H = 10;

    /** Looser line pitch for detail panes, reports and multi-line notices. */
    public static final int LINE_H_LOOSE = 11;

    public static final int SURFACE        = 0xC0101216;
    public static final int SURFACE_SUBTLE = 0x60000000;
    public static final int OVERLAY        = 0xFF101216;
    public static final int BORDER         = 0x30FFFFFF;
    public static final int BORDER_STRONG  = 0xB0FFFFFF;
    public static final int HOVER          = 0x18FFFFFF;
    public static final int SELECTED       = 0x30FFFFFF;
    public static final int ACCENT         = 0xFF4FB3C4;

    /** Dims everything behind a dialog. */
    public static final int SCRIM          = 0x80000000;

    public static final int TEXT       = 0xFFE6E9EC;
    public static final int TEXT_DIM   = 0xFFB0B6BE;
    public static final int TEXT_MUTED = 0xFF80868E;

    /** Pale yellow used for keyboard hints and highlighted numbers. */
    public static final int TEXT_HIGHLIGHT = 0xFFFFF080;

    public static final int SUCCESS = 0xFF7ACB89;
    public static final int WARNING = 0xFFFFB060;
    public static final int DANGER  = 0xFFE47B7B;

    private Theme() {}

    public static int withAlpha(int argb, int alpha) {
        return (alpha << 24) | (argb & 0xFFFFFF);
    }
}
