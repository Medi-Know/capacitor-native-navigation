package app.capgo.nativenavigation;

import android.graphics.Color;

/**
 * Colours of the glass chrome, chosen to sit close to the iOS 26 system palette. The tints equal
 * those of the glass in the app's own sheets.
 */
record ChromeTheme(
    boolean dark,
    int label,
    int secondaryLabel,
    int tint,
    int destructive,
    int background,
    int glass,
    int glassFallback,
    int menuGlass,
    int pill,
    int edgeLight,
    int hairline,
    int shadow,
    int separator
) {
    private static final ChromeTheme LIGHT = new ChromeTheme(
        false,
        Color.rgb(16, 16, 18),
        Color.argb(153, 60, 60, 67),
        Color.rgb(0, 122, 255),
        Color.rgb(255, 56, 60),
        Color.WHITE,
        Color.argb(161, 255, 255, 255),
        Color.argb(224, 255, 255, 255),
        Color.argb(205, 250, 250, 252),
        Color.argb(20, 0, 0, 0),
        Color.argb(230, 255, 255, 255),
        Color.argb(26, 0, 0, 0),
        Color.argb(46, 0, 0, 0),
        Color.argb(28, 60, 60, 67)
    );

    private static final ChromeTheme DARK = new ChromeTheme(
        true,
        Color.WHITE,
        Color.argb(153, 235, 235, 245),
        Color.rgb(10, 145, 255),
        Color.rgb(255, 66, 69),
        Color.BLACK,
        Color.argb(156, 36, 36, 38),
        Color.argb(217, 36, 36, 38),
        Color.argb(210, 36, 36, 40),
        Color.argb(38, 255, 255, 255),
        Color.argb(92, 255, 255, 255),
        Color.argb(90, 0, 0, 0),
        Color.argb(110, 0, 0, 0),
        Color.argb(40, 235, 235, 245)
    );

    static ChromeTheme of(boolean dark) {
        return dark ? DARK : LIGHT;
    }

    /** The colour with its own alpha scaled by `factor`. */
    static int fade(int color, float factor) {
        return (color & 0x00FFFFFF) | (Math.round(Color.alpha(color) * factor) << 24);
    }

    /** Reads `#RRGGBB` or `#RRGGBBAA`, the CSS order the iOS side uses for item colours. */
    static Integer parseCssColor(String value) {
        if (value == null || !value.matches("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})")) {
            return null;
        }
        long bits = Long.parseLong(value.substring(1), 16);
        return value.length() == 7 ? (int) (bits | 0xFF000000L) : (int) ((bits >> 8) | ((bits & 0xFF) << 24));
    }
}
