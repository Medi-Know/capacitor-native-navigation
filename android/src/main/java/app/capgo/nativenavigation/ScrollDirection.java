package app.capgo.nativenavigation;

/**
 * Tells from the page's scroll position whether the reader is moving down. A bar hides or shrinks
 * then and comes back on the way up; small movements do not count.
 */
final class ScrollDirection {

    private final int threshold;
    private int lastY = 0;
    private boolean isDown = false;

    ScrollDirection(int threshold) {
        this.threshold = threshold;
    }

    /** Measures the next movement from here and forgets the direction. */
    void reset(int scrollY) {
        lastY = scrollY;
        isDown = false;
    }

    /** Takes the new position; true while the last clear movement went down. */
    boolean update(int scrollY) {
        int delta = scrollY - lastY;
        if (scrollY <= 0) {
            lastY = scrollY;
            isDown = false;
        } else if (Math.abs(delta) > threshold) {
            lastY = scrollY;
            isDown = delta > 0;
        }
        return isDown;
    }
}
