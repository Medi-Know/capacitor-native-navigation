package app.capgo.nativenavigation;

/** The forms the page's upper edge takes, after the iOS app. */
enum EdgeStyle {
    /** A tab's own page: blurred behind the status bar and tinted in the page's colour. */
    SOFT,
    /** A page under a dialog or sheet: blurred only, since a tint would undo the page's dimming. */
    CLEAR,
    /** A page with a title in the navbar: a blurred band that ends sharply below it. */
    BAND,
    /** A page with nothing but a way back, such as the login: a grey veil that fades out. */
    VEIL;

    static EdgeStyle of(boolean hasTabbar, boolean isSearch, boolean hasTitle, boolean hasLeading) {
        if (isSearch) {
            return SOFT;
        }
        if (hasTitle) {
            return BAND;
        }
        if (hasTabbar) {
            return SOFT;
        }
        return hasLeading ? VEIL : CLEAR;
    }
}
