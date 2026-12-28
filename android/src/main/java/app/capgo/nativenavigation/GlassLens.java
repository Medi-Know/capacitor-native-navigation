package app.capgo.nativenavigation;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.view.View;
import androidx.annotation.RequiresApi;

/** Bends the blurred page along the rim of one glass view, like a lens. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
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

        float edgeDistance(float2 p) {
            float2 half2Size = size * 0.5;
            float2 q = abs(p - half2Size) - half2Size + radius;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
        }

        half4 main(float2 coord) {
            float2 p = coord;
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

    private final RenderNode node = new RenderNode("nativeNavigationLens");
    private String effectKey = "";

    /** Draws the page behind `target` into `canvas`, bent within `rim` of the edge. */
    void draw(Canvas canvas, View target, GlassBackdrop backdrop, float cornerRadius, float rim) {
        int width = target.getWidth();
        int height = target.getHeight();
        node.setPosition(0, 0, width, height);
        updateEffect(width, height, cornerRadius, rim);
        RecordingCanvas recording = node.beginRecording();
        try {
            backdrop.draw(recording, target);
        } finally {
            node.endRecording();
        }
        canvas.drawRenderNode(node);
    }

    private void updateEffect(int width, int height, float cornerRadius, float rim) {
        String key = width + "x" + height + ":" + cornerRadius + ":" + rim;
        if (key.equals(effectKey)) {
            return;
        }
        effectKey = key;
        RuntimeShader shader = new RuntimeShader(SHADER);
        shader.setFloatUniform("size", width, height);
        shader.setFloatUniform("radius", cornerRadius);
        shader.setFloatUniform("rim", rim);
        node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"));
    }
}
