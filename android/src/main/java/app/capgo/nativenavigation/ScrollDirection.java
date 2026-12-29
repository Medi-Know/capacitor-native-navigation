package app.capgo.nativenavigation;

/**
 * Tells from the page's scroll position whether the reader is moving down. A bar hides or shrinks
 * then and comes back on the way up; small movements do not count. A jump is a new page taking over
 * the scroll position, not a reader, so it brings the bar back.
 */
final class ScrollDirection {

    private final int threshold;
    private final int jump;
    private int lastY = 0;
    private boolean isDown = false;

    ScrollDirection(int threshold, int jump) {
        this.threshold = threshold;
        this.jump = jump;
    }

    /** Measures the next movement from here and forgets the direction. */
    void reset(int scrollY) {
        lastY = scrollY;
        isDown = false;
    }

    /** Takes the new position; true while the last clear movement went down. */
    boolean update(int scrollY) {
        int delta = scrollY - lastY;
        if (scrollY <= 0 || Math.abs(delta) > jump) {
            lastY = scrollY;
            isDown = false;
        } else if (Math.abs(delta) > threshold) {
            lastY = scrollY;
            isDown = delta > 0;
        }
        return isDown;
    }
}
