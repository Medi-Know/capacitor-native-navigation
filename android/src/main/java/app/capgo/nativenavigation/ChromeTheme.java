package app.capgo.nativenavigation;

import android.graphics.Color;

/**
 * Colours of the glass chrome, measured on the iOS app.
 *
 * `glassFallback` replaces the material where the device cannot blur, `scrim` is laid over the
 * blurred page behind the navbar of a detail page, `veil` over the top of a page with only a way back.
 */
record ChromeTheme(
    boolean dark,
    int label,
    int secondaryLabel,
    int tint,
    int destructive,
    int background,
    GlassMaterial glass,
    GlassMaterial menuGlass,
    int glassFallback,
    int scrim,
    int veil,
    int pill,
    int edgeLight,
    int hairline,
    int shadow,
    int separator
) {
    private static final ChromeTheme LIGHT = new ChromeTheme(
        false,
        Color.argb(245, 0, 0, 0),
        Color.argb(115, 0, 10, 30),
        Color.rgb(0, 130, 250),
        Color.rgb(255, 56, 60),
        Color.WHITE,
        GlassMaterial.BAR_LIGHT,
        GlassMaterial.MENU_LIGHT,
        Color.argb(242, 255, 255, 255),
        Color.argb(148, 236, 252, 255),
        Color.argb(138, 235, 235, 235),
        Color.argb(20, 0, 5, 15),
        Color.argb(140, 255, 255, 255),
        Color.argb(72, 0, 20, 50),
        Color.argb(9, 0, 0, 0),
        Color.argb(28, 60, 60, 67)
    );

    private static final ChromeTheme DARK = new ChromeTheme(
        true,
        Color.WHITE,
        Color.argb(140, 235, 235, 245),
        Color.rgb(38, 170, 255),
        Color.rgb(255, 66, 69),
        Color.BLACK,
        GlassMaterial.DARK,
        GlassMaterial.DARK,
        Color.argb(242, 36, 36, 38),
        Color.argb(140, 32, 41, 71),
        Color.argb(138, 49, 49, 49),
        Color.argb(140, 5, 14, 50),
        Color.argb(14, 255, 255, 255),
        Color.argb(140, 0, 0, 0),
        Color.argb(9, 0, 0, 0),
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
