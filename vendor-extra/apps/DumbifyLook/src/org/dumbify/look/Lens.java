package org.dumbify.look;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

import java.util.function.Consumer;

/**
 * Clear glass over something that is drawn on the spot: its rim opens that out toward the sides, and catches light.
 * {@link Pane} only ever has the wallpaper behind it and is cheaper. This one is for what moves over other things: knobs, menus,
 * sheets. Up to four drops can melt into its shape. The launcher has the plain part of it (Knob.kt). Keep the two alike.
 */
final class Lens {
    private static final String GLASS = """
            uniform shader content;
            uniform float2 mid; uniform float2 h; uniform float radius; uniform float dp; uniform float lift; uniform float small;
            uniform float4 drops[4]; uniform float melt; uniform float depth;
            layout(color) uniform half4 tint;
            float sd(float2 p) {
                float2 q = abs(p) - h + radius;
                float d = min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius;
                for (int i = 0; i < 4; i++) {
                    if (drops[i].z > 0.0) {
                        float o = length(p - drops[i].xy) - drops[i].z;
                        float k = max(melt - abs(d - o), 0.0) / melt;
                        d = min(d, o) - k * k * melt * 0.25;
                    }
                }
                return d;
            }
            // Light through a rounded rim, by Snell's law: it reads nearer the middle, so what lies behind opens out toward the sides. Line for
            // line from Glassparency (snellPull in v2/engine). [t] is how far inside the edge, and rim is its width and height.
            float pull(float t, float2 rim) {
                if (t >= rim.x) return 0.0;
                float x = clamp(t / rim.x, 0.02, 1.0), a = 1.0 - x, q = max(1.0 - pow(a, 4.0), 1e-5);
                float height = rim.y * pow(q, 0.25), slope = rim.y * pow(q, -0.75) * a * a * a / rim.x, i = atan(slope);
                return height * tan(i - asin(sin(i) / 1.8));
            }
            // Everything inside a little smaller, squeezed just before the edge and never past it (glassLiveBend there). [r] is 1 at the edge.
            float smaller(float r, float k) {
                float knee = 0.88 * k;
                if (r < knee) return r / k;
                float t = (r - knee) / (1.0 - knee);
                return 0.88 + 0.12 * (1.0 - (1.0 - t) * (1.0 - t));
            }
            half4 main(float2 xy) {
                float2 p = xy - mid;
                float d = sd(p);
                float a = 1.0 - smoothstep(-0.7, 0.7, d);
                float shade = 0.20 * lift * exp(-max(sd(p - float2(0.0, 3.0 * dp)), 0.0) / (depth * dp));
                if (a <= 0.0) return half4(0.0, 0.0, 0.0, half(shade));
                float2 e = float2(0.5, 0.0);
                float2 n = float2(sd(p + e.xy) - sd(p - e.xy), sd(p + e.yx) - sd(p - e.yx));
                n /= max(length(n), 0.001);
                float t = clamp(1.0 + d / (12.0 * dp), 0.0, 1.0);
                // The rim opens what is behind it out toward the sides, and inside everything is a little smaller.
                float deep = min(h.x, h.y), r = clamp(1.0 + d / deep, 0.0, 1.0);
                float2 q = p + mid + n * ((smaller(r, 1.0 - small * lift) - r) * deep - pull(-d, float2(min(12.0 * dp, deep * 0.6), 10.0 * dp)) * lift);
                float2 split = n * t * t * 1.1 * dp * lift;
                half4 c = content.eval(q);
                c.r = content.eval(q + split).r;
                c.b = content.eval(q - split).b;
                c = mix(c, half4(tint.rgb, 1.0), tint.a * half(lift));
                // Light from the upper left, caught again on the far side.
                float facing = dot(n, float2(-0.5, -0.866));
                facing *= facing;
                c = mix(c, half4(1.0), half(lift * (0.05 + 0.10 * t * t * facing)));
                float line = 1.0 - smoothstep(0.0, 1.0 * dp, abs(d + 0.7 * dp));
                c = mix(c, half4(1.0), half(line * lift * (0.20 + 0.60 * facing)));
                return half4(c.rgb * half(a), c.a * half(a) + half(shade * (1.0 - a)));
            }""";
    private static final int ROOM = 24;                                 // dp around it, for its shadow and for what it bends in

    private final RenderNode node = new RenderNode("lens");
    private final RuntimeShader shader = new RuntimeShader(GLASS);
    private final RectF all = new RectF();
    private final float[] drops = new float[16];
    private final float one;

    /** How much smaller things look inside, how much what is behind is blurred (px), its color, and how far its shadow reaches (dp). */
    float small = .10f, blur, depth = 5;
    int tint;

    Lens(float density) { one = density; }

    /** A round drop that melts into the shape. @param r 0 takes it away */
    void drop(int i, float x, float y, float r) { drops[i * 4] = x; drops[i * 4 + 1] = y; drops[i * 4 + 2] = r; }

    /** @param lift 0 is no glass at all, 1 is all of it. @param content draws what lies behind, in the same place as on the canvas */
    void draw(Canvas c, RectF box, float radius, float lift, Consumer<Canvas> content) {
        all.set(box);
        for (int i = 0; i < 16; i += 4) if (drops[i + 2] > 0) all.union(drops[i] - drops[i + 2], drops[i + 1] - drops[i + 2], drops[i] + drops[i + 2], drops[i + 1] + drops[i + 2]);
        float room = ROOM * one + blur * 2 + small * Math.max(box.width(), box.height()) / 2;
        int left = (int) Math.floor(all.left - room), top = (int) Math.floor(all.top - room), w = (int) Math.ceil(all.right + room) - left, h = (int) Math.ceil(all.bottom + room) - top;
        if (w <= 0 || h <= 0) return;
        node.setPosition(left, top, left + w, top + h);
        RecordingCanvas r = node.beginRecording(w, h);
        try {
            r.translate(-left, -top);
            content.accept(r);
        } finally { node.endRecording(); }
        shader.setFloatUniform("mid", box.centerX() - left, box.centerY() - top);
        shader.setFloatUniform("h", box.width() / 2, box.height() / 2);
        shader.setFloatUniform("radius", Math.min(radius, Math.min(box.width(), box.height()) / 2));
        shader.setFloatUniform("dp", one);
        shader.setFloatUniform("lift", lift);
        shader.setFloatUniform("small", small);
        shader.setFloatUniform("depth", depth);
        shader.setFloatUniform("melt", 20 * one);
        shader.setColorUniform("tint", tint);
        float[] near = drops.clone();
        for (int i = 0; i < 16; i += 4) { near[i] -= box.centerX(); near[i + 1] -= box.centerY(); }
        shader.setFloatUniform("drops", near);
        RenderEffect glass = RenderEffect.createRuntimeShaderEffect(shader, "content");
        node.setRenderEffect(blur < .5f ? glass : RenderEffect.createChainEffect(glass, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)));
        c.drawRenderNode(node);
    }
}
