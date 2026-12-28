package app.capgo.nativenavigation;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.util.Base64;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import java.net.URLDecoder;
import java.util.Locale;
import org.json.JSONObject;

/** Turns icon descriptors from JavaScript into drawables. */
final class ChromeIcons {

    static final String CHEVRON_LEFT = stroked("M15 4.5L7.5 12L15 19.5", 2.4f);
    static final String CHEVRON_DOWN = stroked("M4.5 9L12 16.5L19.5 9", 2.4f);
    static final String CHEVRON_RIGHT = stroked("M9 4.5L16.5 12L9 19.5", 2.4f);
    static final String CHECKMARK = stroked("M4.5 12.8L9.6 18L19.5 6.5", 2.4f);
    static final String CHECKMARK_BOLD = stroked("M4.5 12.8L9.6 18L19.5 6.5", 4f);
    static final String XMARK = stroked("M5.5 5.5L18.5 18.5M18.5 5.5L5.5 18.5", 2.2f);
    static final String MAGNIFIER = stroked("M16 16L21 21M17.5 10.5A7 7 0 1 1 3.5 10.5A7 7 0 1 1 17.5 10.5", 2.2f);

    private static final float DEFAULT_SIZE_DP = 24f;

    /** A drawable with the size it wants; only templates take a tint. */
    record Icon(Drawable drawable, boolean template, float widthDp, float heightDp) {}

    private ChromeIcons() {}

    /** One of the built-in glyphs above. */
    static Icon builtIn(Context context, String svg, float sizeDp) {
        return new Icon(SvgIconRenderer.render(context.getResources(), svg, sizeDp, sizeDp), true, sizeDp, sizeDp);
    }

    /** The icon a descriptor asks for, or null when it names nothing Android can draw. */
    static Icon from(Context context, JSONObject descriptor) {
        if (descriptor == null) {
            return null;
        }
        float width = (float) Math.max(1, descriptor.optDouble("width", DEFAULT_SIZE_DP));
        float height = (float) Math.max(1, descriptor.optDouble("height", width));
        boolean template = descriptor.optBoolean("template", true);

        String svg = svgFrom(descriptor);
        if (svg != null) {
            return new Icon(SvgIconRenderer.render(context.getResources(), svg, width, height), template, width, height);
        }
        String source = resourceName(descriptor);
        if (source == null) {
            return null;
        }
        Drawable drawable = source.startsWith("data:")
            ? raster(context, source, descriptor.optBoolean("circular", false))
            : resource(context, source);
        return drawable == null ? null : new Icon(drawable, template, width, height);
    }

    private static String svgFrom(JSONObject descriptor) {
        JSONObject android = descriptor.optJSONObject("android");
        String own = android == null ? "" : android.optString("svg", "");
        if (!own.isEmpty()) {
            return own;
        }
        String shared = descriptor.optString("svg", "");
        if (!shared.isEmpty()) {
            return shared;
        }
        return inlineSvgFrom(resourceName(descriptor));
    }

    private static String resourceName(JSONObject descriptor) {
        JSONObject android = descriptor.optJSONObject("android");
        String name = android == null ? "" : android.optString("resource", "");
        if (name.isEmpty() && android != null) {
            name = android.optString("image", "");
        }
        if (name.isEmpty()) {
            name = descriptor.optString("src", "");
        }
        return name.isEmpty() ? null : name;
    }

    private static String inlineSvgFrom(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("<svg")) {
            return trimmed;
        }
        int comma = trimmed.indexOf(',');
        if (comma < 0 || !trimmed.toLowerCase(Locale.ROOT).startsWith("data:image/svg+xml")) {
            return null;
        }
        String payload = trimmed.substring(comma + 1);
        try {
            return trimmed.substring(0, comma).contains(";base64")
                ? new String(Base64.decode(payload, Base64.DEFAULT), "UTF-8")
                : URLDecoder.decode(payload, "UTF-8");
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Drawable raster(Context context, String dataUri, boolean circular) {
        int comma = dataUri.indexOf(',');
        if (comma < 0 || !dataUri.substring(0, comma).contains(";base64")) {
            return null;
        }
        Bitmap bitmap;
        try {
            byte[] bytes = Base64.decode(dataUri.substring(comma + 1), Base64.DEFAULT);
            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        if (bitmap == null) {
            return null;
        }
        RoundedBitmapDrawable drawable = RoundedBitmapDrawableFactory.create(context.getResources(), bitmap);
        drawable.setCircular(circular);
        drawable.setFilterBitmap(true);
        return drawable;
    }

    private static Drawable resource(Context context, String name) {
        int id = context.getResources().getIdentifier(name, "drawable", context.getPackageName());
        if (id == 0) {
            id = context.getResources().getIdentifier(name, "mipmap", context.getPackageName());
        }
        if (id == 0) {
            id = context.getResources().getIdentifier(name, "drawable", "android");
        }
        return id == 0 ? null : AppCompatResources.getDrawable(context, id);
    }

    private static String stroked(String path, float strokeWidth) {
        return (
            "<svg viewBox=\"0 0 24 24\"><path d=\"" +
            path +
            "\" fill=\"none\" stroke=\"black\" stroke-width=\"" +
            strokeWidth +
            "\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/></svg>"
        );
    }
}
