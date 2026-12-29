package app.capgo.nativenavigation;

/**
 * Where the tab bar stands. In a wide window it stands in the navbar's row, in the middle and with
 * words only, as on the iPad; otherwise it floats at the lower edge, as on the iPhone.
 */
final class TabPlacement {

    private static final int WIDE_DP = 600;
    /** Keeps phones held sideways out, large ones with a small display size too: up to about 530 dp high. */
    private static final int HIGH_DP = 540;

    private TabPlacement() {}

    static boolean isTop(int windowWidthDp, int windowHeightDp) {
        return windowWidthDp >= WIDE_DP && windowHeightDp >= HIGH_DP;
    }

    /** Left edge of a bar in the middle of `width`, moved aside only as far as the buttons require. */
    static float left(float width, float bar, float leadingEnd, float trailingStart) {
        float middle = (width - bar) / 2f;
        return Math.max(leadingEnd, Math.min(middle, trailingStart - bar));
    }
}
