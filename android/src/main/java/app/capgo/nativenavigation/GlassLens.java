package app.capgo.nativenavigation;

import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.view.View;
import androidx.annotation.RequiresApi;

/**
 * Gives the blurred page behind one glass view the colours of its material and, from Android 13
 * on, bends it along the rim like a lens.
 */
@RequiresApi(Build.VERSION_CODES.S)
final class GlassLens {

    /**
     * `rim` is the width of the bent zone. A point there shows the page from further inside, which
     * is what the thick edge of a glass drop does.
     */
    private static final String SHADER = """
        uniform shader content;
        uniform float2 size;
        uniform float radius;
        uniform float rim;
        // Saturation, gain, offset and knee of the material.
        uniform float4 material;
        uniform float kneeGain;

        half4 coloured(half4 page) {
            float3 c = page.rgb;
            float grey = dot(c, float3(0.2126, 0.7152, 0.0722));
            c = min(mix(float3(grey), c, material.x), 1.0);
            if (material.w >= 1.0) {
                c = max(c, 0.0);
            }
            c = c * material.y + material.z;
            c = min(c, material.w) + max(c - material.w, 0.0) * kneeGain;
            return half4(half3(clamp(c, 0.0, 1.0)), 1.0);
        }

        float edgeDistance(float2 p) {
            float2 half2Size = size * 0.5;
            float2 q = abs(p - half2Size) - half2Size + radius;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
        }

        half4 main(float2 coord) {
            float2 p = coord;
            float inside = -edgeDistance(p);
            if (inside >= rim) {
                return coloured(content.eval(coord));
            }
            float2 dx = float2(1.0, 0.0);
            float2 dy = float2(0.0, 1.0);
            float2 slope = float2(
                edgeDistance(p + dx) - edgeDistance(p - dx),
                edgeDistance(p + dy) - edgeDistance(p - dy)
            );
            float strength = 1.0 - clamp(inside / rim, 0.0, 1.0);
            float2 normal = slope / max(length(slope), 0.001);
            return coloured(content.eval(coord - normal * strength * strength * rim * 1.4));
        }
        """;

    private final RenderNode node = new RenderNode("nativeNavigationLens");
    private String effectKey = "";
    /** A RuntimeShader, kept as an object since Android 12 has no such class. */
    private Object shader;

    /** Draws the page behind `target` into `canvas`, bent within `rim` of the edge. */
    void draw(Canvas canvas, View target, GlassBackdrop backdrop, GlassMaterial material, float cornerRadius, float rim) {
        int width = target.getWidth();
        int height = target.getHeight();
        node.setPosition(0, 0, width, height);
        updateEffect(width, height, material, cornerRadius, rim);
        RecordingCanvas recording = node.beginRecording();
        try {
            backdrop.draw(recording, target);
        } finally {
            node.endRecording();
        }
        canvas.drawRenderNode(node);
    }

    private void updateEffect(int width, int height, GlassMaterial material, float cornerRadius, float rim) {
        String key = width + "x" + height + ":" + cornerRadius + ":" + rim + material;
        if (key.equals(effectKey)) {
            return;
        }
        effectKey = key;
        node.setRenderEffect(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? lens(width, height, material, cornerRadius, rim)
                : colours(material)
        );
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private RenderEffect lens(int width, int height, GlassMaterial material, float cornerRadius, float rim) {
        // Compiled once: the effect takes over the values set when it is created.
        RuntimeShader lens = shader instanceof RuntimeShader compiled ? compiled : new RuntimeShader(SHADER);
        shader = lens;
        lens.setFloatUniform("size", width, height);
        lens.setFloatUniform("radius", cornerRadius);
        lens.setFloatUniform("rim", rim);
        lens.setFloatUniform("material", material.saturation(), material.gain(), material.offset(), material.knee());
        lens.setFloatUniform("kneeGain", GlassMaterial.KNEE_GAIN);
        return RenderEffect.createRuntimeShaderEffect(lens, "content");
    }

    /** The material without its knee; a dark one gets less gain instead, so white pages stay dim. */
    private static RenderEffect colours(GlassMaterial material) {
        ColorMatrix saturation = new ColorMatrix();
        saturation.setSaturation(material.saturation());
        float gain = material.knee() < 1f ? material.gain() * GlassMaterial.KNEE_GAIN : material.gain();
        float offset = material.offset() * 255f;
        ColorMatrix tint = new ColorMatrix(
            new float[] { gain, 0, 0, 0, offset, 0, gain, 0, 0, offset, 0, 0, gain, 0, offset, 0, 0, 0, 1, 0 }
        );
        return RenderEffect.createColorFilterEffect(
            new ColorMatrixColorFilter(tint),
            RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(saturation))
        );
    }
}
