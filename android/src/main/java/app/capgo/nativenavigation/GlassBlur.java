package app.capgo.nativenavigation;

import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import androidx.annotation.RequiresApi;

/** Blurs the page for one glass view and, from Android 13, bends it along the rim like a lens. */
@RequiresApi(Build.VERSION_CODES.S)
final class GlassBlur {

    /** Slightly livelier colours, as the system material shows them. */
    private static final float SATURATION = 1.5f;

    /**
     * `rim` is the width of the bent zone. A point there shows the page from further inside, which
     * is what the thick edge of a glass drop does.
     */
    private static final String LENS_SHADER = """
        uniform shader content;
        uniform float2 size;
        uniform float pad;
        uniform float radius;
        uniform float rim;

        float edgeDistance(float2 p) {
            float2 half2Size = size * 0.5;
            float2 q = abs(p - half2Size) - half2Size + radius;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
        }

        half4 main(float2 coord) {
            float2 p = coord - pad;
            float inside = -edgeDistance(p);
            if (inside >= rim) {
                return content.eval(coord);
            }
            float2 dx = float2(1.0, 0.0);
            float2 dy = float2(0.0, 1.0);
            float2 slope = float2(
                edgeDistance(p + dx) - edgeDistance(p - dx),
                edgeDistance(p + dy) - edgeDistance(p - dy)
            );
            float strength = 1.0 - clamp(inside / rim, 0.0, 1.0);
            float2 normal = slope / max(length(slope), 0.001);
            return content.eval(coord - normal * strength * strength * rim * 1.4);
        }
        """;

    private final RenderNode node = new RenderNode("nativeNavigationGlass");
    private final float radius;
    private final int pad;
    private String effectKey = "";

    GlassBlur(float radius) {
        this.radius = radius;
        this.pad = (int) Math.ceil(radius * 2f);
    }

    /** Draws the blurred page behind `target` into `canvas`; `rim` 0 leaves the lens out. */
    void draw(Canvas canvas, View target, GlassBackdrop backdrop, float cornerRadius, float rim) {
        int width = target.getWidth();
        int height = target.getHeight();
        node.setPosition(0, 0, width + 2 * pad, height + 2 * pad);
        updateEffect(width, height, cornerRadius, rim);
        RecordingCanvas recording = node.beginRecording();
        try {
            recording.translate(pad, pad);
            backdrop.draw(recording, target);
        } finally {
            node.endRecording();
        }
        int save = canvas.save();
        canvas.translate(-pad, -pad);
        canvas.drawRenderNode(node);
        canvas.restoreToCount(save);
    }

    private void updateEffect(int width, int height, float cornerRadius, float rim) {
        String key = width + "x" + height + ":" + cornerRadius + ":" + rim;
        if (key.equals(effectKey)) {
            return;
        }
        effectKey = key;
        ColorMatrix saturation = new ColorMatrix();
        saturation.setSaturation(SATURATION);
        RenderEffect effect = RenderEffect.createColorFilterEffect(
            new ColorMatrixColorFilter(saturation),
            RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        );
        if (rim > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            effect = RenderEffect.createChainEffect(lens(width, height, cornerRadius, rim), effect);
        }
        node.setRenderEffect(effect);
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private RenderEffect lens(int width, int height, float cornerRadius, float rim) {
        RuntimeShader shader = new RuntimeShader(LENS_SHADER);
        shader.setFloatUniform("size", width, height);
        shader.setFloatUniform("pad", pad);
        shader.setFloatUniform("radius", cornerRadius);
        shader.setFloatUniform("rim", rim);
        return RenderEffect.createRuntimeShaderEffect(shader, "content");
    }
}
