package app.capgo.nativenavigation;

import java.util.Arrays;

/** Shares the tab bar's width out among the tabs as iOS 27 does: equally, but no label is squeezed. */
final class TabSpacing {

    private TabSpacing() {}

    /** Width of each tab when every label keeps its own width and all get the same room around it. */
    static float[] natural(float[] labels, float room) {
        float sum = 0f;
        for (float label : labels) {
            sum += label;
        }
        float padding = (room - sum) / Math.max(1, labels.length);
        float[] widths = new float[labels.length];
        for (int index = 0; index < labels.length; index++) {
            widths[index] = labels[index] + padding;
        }
        return widths;
    }

    /**
     * Width of each tab. A label wider than its equal share less `padding` gets what it needs, and
     * the others share the rest. Without enough room for all labels every tab gets the same.
     */
    static float[] widths(float[] labels, float room, float padding) {
        int count = labels.length;
        float[] widths = new float[count];
        boolean[] isWide = new boolean[count];
        float rest = room;
        int open = count;
        boolean changed = true;
        while (changed && open > 0) {
            changed = false;
            for (int index = 0; index < count; index++) {
                if (!isWide[index] && labels[index] + padding > rest / open + 0.01f) {
                    isWide[index] = true;
                    widths[index] = labels[index] + padding;
                    rest -= widths[index];
                    open--;
                    changed = true;
                    break;
                }
            }
        }
        if (open == 0) {
            Arrays.fill(widths, room / Math.max(1, count));
            return widths;
        }
        for (int index = 0; index < count; index++) {
            if (!isWide[index]) {
                widths[index] = rest / open;
            }
        }
        return widths;
    }
}
