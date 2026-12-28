package app.capgo.nativenavigation;

/**
 * How glass changes the colour of the blurred page behind it: more saturation, then
 * `colour * gain + offset`. Above `knee` the result rises only by {@link #KNEE_GAIN}, so white
 * labels stay readable over a bright page in the dark theme.
 *
 * The numbers are fitted to screenshots of iOS 27 over white, the page colours and the app's green.
 */
record GlassMaterial(float saturation, float gain, float offset, float knee) {
    static final float KNEE_GAIN = 0.6f;

    static final GlassMaterial BAR_LIGHT = new GlassMaterial(1.7f, 0.51f, 0.485f, 1f);
    static final GlassMaterial MENU_LIGHT = new GlassMaterial(1.7f, 0.38f, 0.605f, 1f);
    static final GlassMaterial DARK = new GlassMaterial(1.7f, 0.7f, 0.157f, 0.396f);
}
