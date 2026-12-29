package app.capgo.nativenavigation;

import android.app.ActivityManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.Build;
import android.webkit.WebBackForwardList;
import android.webkit.WebHistoryItem;
import android.webkit.WebView;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Stills of the pages behind the current one, for the back gesture.
 *
 * A single WebView holds only the page on screen, so the page underneath a back gesture is the
 * still its forward transition took. Each belongs to one entry of the history and one look of the
 * app; the oldest are dropped, since a still takes about 10 MB. Before Android 14 there is no back
 * gesture to follow, so nothing is kept there.
 */
final class PageStills {

    private static final int LIMIT = 2;
    /** Chromium drops the oldest page beyond this many, and all others move down by one. */
    static final int HISTORY_LIMIT = 50;

    private record Still(int historyIndex, String url, int nightMode, Bitmap bitmap) {
        Still oneDown() {
            return new Still(historyIndex - 1, url, nightMode, bitmap);
        }
    }

    private final WebView webView;
    private final boolean isEnabled;
    private final Deque<Still> stills = new ArrayDeque<>();

    PageStills(WebView webView) {
        this.webView = webView;
        ActivityManager manager = (ActivityManager) webView.getContext().getSystemService(Context.ACTIVITY_SERVICE);
        isEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && manager != null && !manager.isLowRamDevice();
    }

    /** Keeps the still of the current page, which is about to be left for the next one. */
    void keep(Bitmap bitmap) {
        WebBackForwardList history = webView.copyBackForwardList();
        WebHistoryItem page = history.getCurrentItem();
        if (!isEnabled || page == null) {
            return;
        }
        int index = history.getCurrentIndex();
        // Pages at or after this one belong to a branch of the history that ends now.
        stills.removeIf((still) -> still.historyIndex() >= index);
        stills.addLast(new Still(index, page.getUrl(), nightMode(), bitmap));
        if (dropsOldest(index)) {
            List<Still> moved = stills.stream().map(Still::oneDown).collect(Collectors.toList());
            stills.clear();
            stills.addAll(moved);
        }
        while (stills.size() > LIMIT) {
            stills.removeFirst();
        }
    }

    /** Whether leaving the page at `index` for a new one pushes the oldest page out of the history. */
    static boolean dropsOldest(int index) {
        return index >= HISTORY_LIMIT - 1;
    }

    void clear() {
        stills.clear();
    }

    /** The still of the page one step back, or null if there is none that still fits. */
    Bitmap previous() {
        WebBackForwardList history = webView.copyBackForwardList();
        int index = history.getCurrentIndex() - 1;
        if (index < 0) {
            return null;
        }
        String url = history.getItemAtIndex(index).getUrl();
        for (Still still : stills) {
            if (still.historyIndex() == index && still.url().equals(url) && fits(still)) {
                return still.bitmap();
            }
        }
        return null;
    }

    private boolean fits(Still still) {
        return (
            still.nightMode() == nightMode() &&
            still.bitmap().getWidth() == webView.getWidth() &&
            still.bitmap().getHeight() == webView.getHeight()
        );
    }

    private int nightMode() {
        return webView.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    }
}
