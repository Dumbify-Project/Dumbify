package org.dumbify.moving;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.ColorSpace;
import android.graphics.HardwareBufferRenderer;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Half;
import android.view.Choreographer;

import java.util.ArrayList;
import java.util.List;

/**
 * A wallpaper that moves. Each is a small program that draws a picture for a moment in time. It is drawn into a small image about thirty
 * times a second, once clear and once blurred, and glass bends that image just as it bends a photo.
 *
 * It moves while somebody is there. Some time after the last touch it slows down and rests, and then nothing is drawn at all. With
 * battery saver on, or with animations turned off, it is a picture that stands still.
 *
 * Both the launcher and the lock screen are built with this file, and it needs nothing but Android.
 */
@android.annotation.TargetApi(34)
public final class Moving {
    /** @param id what is remembered, so it must not change
     *  @param wide how many dots wide it is drawn. What has no fine lines needs few */
    public record Scene(String id, String name, int wide, String source) {
        @Override public boolean equals(Object o) { return o instanceof Scene s && s.id.equals(id); }
        @Override public int hashCode() { return id.hashCode(); }
    }

    /** The picture is this large, in the launcher's units, twice as fine as they are. 160 on each side are only there to be bent in. */
    public static final int WIDE = 1144, HIGH = 2150, MARGIN = 160;
    private static final int HAZY = 143, KEPT = 3;
    private static final long AWAKE = 25_000, SLOWS = 5_000, FRAME = 32;
    /** How fast time goes by in them. */
    private static final float PACE = 1.6f;

    private static final String TOOLS = """
            uniform float fine; uniform float time;
            // Chance comes from a small picture of random dots. Working it out for every point took most of the time.
            uniform shader dots;
            float hash(float2 p) { return dots.eval(p + 0.5).r; }                                 // only for whole numbers
            float noise(float2 p) { float2 i = floor(p), f = p - i; return dots.eval(i + f * f * (3.0 - 2.0 * f) + 0.5).r; }     // the graphics chip blends the four around it by itself
            float folds(float2 p) { return noise(p) * 0.55 + noise(p * 2.1 + 7.3) * 0.3 + noise(p * 4.3 + 3.1) * 0.15; }
            half3 scene(float2 p);
            half4 main(float2 xy) {
                half3 c = scene(xy * fine);
                c += half(fract(52.9829189 * fract(dot(xy, float2(0.06711056, 0.00583715)))) - 0.5) / 255.0;            // or a slow change of color shows its steps
                return half4(clamp(c, 0.0, 1.0), 1.0);
            }
            """;

    // All of them are drawn in the launcher's units: 572 wide, 1075 high, and the screen is the middle 412 by 915.
    public static final List<Scene> ALL = List.of(
            new Scene("aurora", "Aurora", 572, """
                    half3 scene(float2 p) {
                        float down = p.y / 1075.0;
                        half3 c = mix(half3(0.012, 0.022, 0.060), half3(0.010, 0.060, 0.075), half(down));
                        float2 g = floor(p / 13.0); float s = hash(g);
                        if (s > 0.965) { float2 o = (g + 0.2 + 0.6 * float2(hash(g + 3.0), hash(g + 9.0))) * 13.0; c += half3(0.75, 0.85, 1.0) * half(exp(-dot(p - o, p - o) * 1.1) * (0.35 + 0.35 * sin(time * 0.7 + s * 900.0)) * (1.0 - down)); }
                        for (int i = 0; i < 3; i++) {
                            float k = float(i);
                            float x = p.x + 46.0 * sin(p.y * 0.006 + time * 0.10 + k * 2.0);
                            float foot = 360.0 + k * 175.0 + 95.0 * sin(x * 0.0072 + time * 0.085 + k * 1.9) + 70.0 * (noise(float2(x * 0.011 - time * 0.045, k * 9.0)) - 0.5);
                            float up = foot - p.y;
                            float ray = 0.35 + 0.65 * noise(float2(x * 0.055 + time * 0.10, k * 5.0 + time * 0.06)) * (0.6 + 0.4 * noise(float2(x * 0.16, time * 0.12 + k)));
                            float light = up > 0.0 ? exp(-up / (125.0 + 95.0 * ray)) * smoothstep(0.0, 26.0, up) : 0.0;
                            float there = smoothstep(0.18, 0.75, noise(float2(x * 0.0045 + k * 4.0, time * 0.035 + k * 2.0)));
                            half3 tint = mix(half3(0.10, 0.80, 0.50), half3(0.42, 0.20, 0.85), half(clamp(up / 300.0 + 0.12 * k, 0.0, 1.0)));
                            c += tint * half(light * ray * there * (0.86 - 0.16 * k));
                        }
                        return c;
                    }"""),
            new Scene("silk", "Silk", 429, """
                    half3 scene(float2 p) {
                        float2 q = p / 300.0; q = float2(q.x * 0.92 + q.y * 0.38, q.y * 0.92 - q.x * 0.38);
                        float t = time * 0.07;
                        for (int i = 1; i < 5; i++) {
                            float k = float(i);
                            q.x += 0.42 / k * sin(k * 1.7 * q.y + t * 1.3 + k * 1.1);
                            q.y += 0.36 / k * cos(k * 1.5 * q.x - t + k * 2.3);
                        }
                        float v = sin(q.x * 2.4 + q.y * 1.6), w = cos(q.x * 2.4 + q.y * 1.6);
                        half3 c = mix(half3(0.115, 0.020, 0.075), half3(0.390, 0.085, 0.150), half(0.5 + 0.5 * v));
                        c = mix(c, half3(0.150, 0.060, 0.260), half(smoothstep(0.1, 0.95, 0.5 + 0.5 * sin(q.y * 1.7 - t))) * 0.62);
                        c += half3(0.95, 0.62, 0.48) * half(pow(max(w, 0.0), 9.0) * 0.30);           // where a fold turns to the light
                        c *= half(0.62 + 0.38 * smoothstep(-1.0, 0.3, v));
                        return c;
                    }"""),
            new Scene("lanterns", "Lanterns", 429, """
                    half3 scene(float2 p) {
                        float down = p.y / 1075.0;
                        half3 c = mix(half3(0.022, 0.026, 0.070), half3(0.120, 0.048, 0.040), half(down * down));
                        for (int l = 0; l < 3; l++) {
                            float k = float(l), cell = 240.0 - 62.0 * k, near = 1.0 - k * 0.27;
                            float2 q = p + float2(16.0 * sin(time * 0.13 + k * 2.0), time * (8.5 - 2.3 * k));
                            float2 g = floor(q / cell);
                            for (int j = 0; j < 9; j++) {
                                float2 n = g + float2(float(j - j / 3 * 3) - 1.0, float(j / 3) - 1.0);
                                float h = hash(n + k * 17.0);
                                if (h < 0.46) continue;
                                float2 o = (n + 0.5 + 0.34 * float2(sin(h * 40.0 + time * 0.16), cos(h * 90.0 + time * 0.11))) * cell;
                                float r = (24.0 + 34.0 * fract(h * 13.0)) * near, d = length(q - o);
                                if (d > r * 7.0) continue;
                                float disc = 1.0 - smoothstep(r - 3.0 - 7.0 * k, r + 2.0 + 7.0 * k, d), rim = exp(-pow((d - r * 0.90) / (4.0 + 3.0 * k), 2.0));
                                half3 tint = mix(half3(1.0, 0.50, 0.17), half3(1.0, 0.27, 0.20), half(fract(h * 31.0)));
                                float glows = 0.75 + 0.25 * sin(time * 0.45 + h * 60.0);
                                c += tint * half((disc * 0.19 + rim * 0.10 + exp(-d / (r * 1.5)) * 0.13) * glows * (0.45 + 0.55 * near));
                            }
                        }
                        return c;
                    }"""),
            new Scene("drift", "Drift", 429, """
                    half3 scene(float2 p) {
                        half3 c = mix(half3(0.030, 0.020, 0.060), half3(0.018, 0.045, 0.070), half(p.y / 1075.0));
                        float all = 0.0; half3 mixed = half3(0.0);
                        for (int i = 0; i < 6; i++) {
                            float k = float(i), t = time * (0.052 + 0.009 * k) + k * 2.4;
                            float2 o = float2(286.0 + 210.0 * sin(t * 1.1 + k), 537.0 + 430.0 * sin(t * 0.73 + k * 1.7));
                            float r = 112.0 + 26.0 * sin(k * 4.0 + time * 0.11), f = r * r / (dot(p - o, p - o) + 900.0);
                            half3 tint = i == 0 || i == 3 ? half3(0.92, 0.32, 0.24) : i == 1 || i == 4 ? half3(0.42, 0.20, 0.78) : half3(0.07, 0.48, 0.55);
                            all += f; mixed += tint * half(f);
                        }
                        mixed /= half(max(all, 0.001));
                        float in_ = smoothstep(0.80, 1.22, all), deep = clamp((all - 1.0) / 2.2, 0.0, 1.0);
                        half3 body = mixed * half(0.30 + 0.26 * deep) * half(1.0 + 0.55 * exp(-pow((all - 1.16) / 0.22, 2.0)));
                        return mix(c + mixed * half(0.15 * smoothstep(0.25, 1.0, all)), body, half(in_));
                    }"""),
            new Scene("snow", "Snow", 715, """
                    half3 scene(float2 p) {
                        float down = p.y / 1075.0;
                        half3 c = mix(half3(0.045, 0.075, 0.150), half3(0.165, 0.200, 0.275), half(smoothstep(0.0, 0.9, down)));
                        c += half3(0.30, 0.34, 0.42) * half(0.36 * exp(-length(p - float2(400.0, 250.0)) / 120.0));
                        for (int i = 0; i < 3; i++) {
                            float k = float(i);
                            if (p.y < 638.0 + 123.0 * k) break;                                                       // above these trees and all nearer ones
                            if (i < 2 && p.y > 907.0 + 145.0 * k) continue;                                           // hidden behind the next
                            float edge = 760.0 + 85.0 * k - 90.0 * folds(float2(p.x * (0.0050 + 0.0015 * k) + k * 21.0, k)) + 60.0 * k;
                            float x = p.x / (15.0 + 7.0 * k) + k * 3.7, tree = (30.0 + 22.0 * k) * (0.35 + 0.65 * hash(float2(floor(x), k))) * (1.0 - abs(fract(x) * 2.0 - 1.0));
                            half3 wood = mix(half3(0.120, 0.150, 0.215), half3(0.020, 0.034, 0.058), half(k / 2.0));
                            c = mix(c, wood, half(smoothstep(-1.2, 1.2, p.y - edge + tree)));
                        }
                        for (int l = 0; l < 4; l++) {
                            float k = float(l), cell = 34.0 + 22.0 * k, fall = 20.0 + 15.0 * k;
                            float2 q = p - float2(11.0 * sin(time * 0.21 + p.y * 0.006 + k) + time * (2.0 + k), time * fall);
                            float2 g = floor(q / cell); float h = hash(g + k * 31.0);
                            float2 o = (g + 0.25 + 0.5 * float2(h, fract(h * 57.0))) * cell + float2(3.0 * sin(time * 0.8 + h * 50.0), 0.0);
                            float r = 0.8 + 0.75 * k;
                            if (h > 0.28) c += half3(0.80, 0.86, 0.95) * half((1.0 - smoothstep(r * 0.35, r * 1.5, length(q - o))) * (0.30 + 0.10 * k) * (0.5 + 0.5 * h));
                        }
                        return c;
                    }"""),
            new Scene("dusk", "Dusk", 715, """
                    half3 scene(float2 p) {
                        float down = p.y / 1075.0;
                        half3 c = mix(half3(0.050, 0.040, 0.140), half3(0.390, 0.135, 0.130), half(smoothstep(0.02, 0.60, down)));
                        c = mix(c, half3(0.560, 0.290, 0.130), half(0.62 * exp(-pow((p.y - 585.0) / 105.0, 2.0))));
                        c += half3(0.80, 0.42, 0.20) * half(0.34 * exp(-length(p - float2(350.0, 560.0)) / 80.0));
                        float cloud = folds(float2(p.x * 0.0042 - time * 0.012, p.y * 0.016)); c += half3(0.36, 0.13, 0.14) * half(smoothstep(0.52, 0.80, cloud) * 0.45 * (1.0 - smoothstep(0.25, 0.55, down)));
                        for (int i = 0; i < 5; i++) {
                            float k = float(i), x = p.x + time * (1.0 + 1.5 * k);
                            if (p.y < 558.0 + 88.0 * k - (150.0 - 12.0 * k) * 0.65) break;                            // above this ridge and all nearer ones
                            if (i < 4 && p.y > 650.0 + 88.0 * k + (138.0 - 12.0 * k) * 0.35) continue;                // hidden behind the next
                            float edge = 560.0 + 88.0 * k - (150.0 - 12.0 * k) * (folds(float2(x * (0.0040 + 0.0008 * k) + k * 13.0, k * 3.0)) - 0.35);
                            half3 rock = mix(half3(0.250, 0.098, 0.150), half3(0.016, 0.018, 0.050), half(pow(k / 4.0, 0.72)));
                            float mist = exp(-max(p.y - edge, 0.0) / 95.0) * 0.0 + smoothstep(20.0, 170.0, p.y - edge) * (0.55 + 0.45 * noise(float2(x * 0.006 - time * 0.03, k)));
                            half3 at = mix(rock, half3(0.270, 0.125, 0.170), half(mist * 0.34 * (1.0 - k / 4.2)));
                            c = mix(c, at, half(smoothstep(-1.0, 1.0, p.y - edge)));
                        }
                        return c;
                    }"""));

    /** Drawing into a picture came with Android 14. */
    public static boolean can() { return android.os.Build.VERSION.SDK_INT >= 34; }

    public static Scene find(String id) { for (Scene s : ALL) if (s.id.equals(id)) return s; return null; }

    /** The same moment everywhere, for a picture of it that stands still. */
    public static final float STILL = 40;

    /** To draw it straight onto something. @param fine how many of the launcher's units one pixel is */
    public static RuntimeShader shader(Scene s) {
        RuntimeShader r = new RuntimeShader(TOOLS + s.source);
        BitmapShader d = new BitmapShader(Dots.PICTURE, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        d.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        r.setInputBuffer("dots", d);
        return r;
    }

    /** Random numbers from 0 to 1, always the same ones, and fine enough that slow changes show no steps. */
    private static final class Dots {
        static final Bitmap PICTURE = make();
        private static Bitmap make() {
            int n = 256;
            java.util.Random chance = new java.util.Random(12);
            java.nio.ShortBuffer b = java.nio.ShortBuffer.allocate(n * n * 4);
            for (int i = 0; i < n * n; i++) { short v = Half.toHalf(chance.nextFloat()); b.put(v).put(v).put(v).put(Half.toHalf(1)); }
            b.rewind();
            Bitmap p = Bitmap.createBitmap(n, n, Bitmap.Config.RGBA_F16);
            p.copyPixelsFromBuffer(b);
            return p;
        }
    }

    public static void set(RuntimeShader s, float fine, float time) { s.setFloatUniform("fine", fine); s.setFloatUniform("time", time); }

    // ---- Pictures of a moment

    private static final class Sheet {
        final int w, h;
        final HardwareBuffer buffer;
        final HardwareBufferRenderer renderer;
        final RenderNode node = new RenderNode("moving");

        Sheet(int w) {
            this.w = w;
            h = Math.round(w * HIGH / (float) WIDE);
            buffer = HardwareBuffer.create(w, h, HardwareBuffer.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT | HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
            renderer = new HardwareBufferRenderer(buffer);
            node.setPosition(0, 0, w, h);
            if (w == HAZY) node.setRenderEffect(RenderEffect.createBlurEffect(6, 6, Shader.TileMode.CLAMP));
            renderer.setContentRoot(node);
        }

        /** Not from the main thread: it waits for the graphics chip. */
        Bitmap draw(RuntimeShader s, float time) {
            set(s, WIDE / 2f / w, time);
            Paint p = new Paint();
            p.setShader(s);
            RecordingCanvas c = node.beginRecording();
            c.drawRect(0, 0, w, h, p);
            node.endRecording();
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            android.hardware.SyncFence[] ready = {null};
            // This answer comes on the thread that draws the whole app, so nothing may wait there.
            renderer.obtainRenderRequest().draw(Runnable::run, r -> { if (r.getStatus() == HardwareBufferRenderer.RenderResult.SUCCESS) ready[0] = r.getFence(); done.countDown(); });
            try {
                if (!done.await(1, java.util.concurrent.TimeUnit.SECONDS) || ready[0] == null) return null;
                try (android.hardware.SyncFence f = ready[0]) { if (!f.await(java.time.Duration.ofSeconds(1))) return null; }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            return Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB));
        }

        void close() { renderer.close(); buffer.close(); node.discardDisplayList(); }
    }

    /** One that stands still, as large as a wallpaper is, and in ordinary memory. Null when this phone can't. */
    public static Bitmap still(Scene s) {
        Sheet a = new Sheet(WIDE);
        try {
            Bitmap b = a.draw(shader(s), STILL);
            return b == null ? null : b.copy(Bitmap.Config.ARGB_8888, false);
        } finally {
            a.close();
        }
    }

    // ---- One that moves

    private final Context context;
    private final Runnable told;
    private final RuntimeShader source;
    private final int wide;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler work;
    private final List<Sheet> clears = new ArrayList<>(), hazies = new ArrayList<>();
    private int turn;                                               // on the thread, as are the sheets
    private volatile Bitmap clear, hazy;
    private int users;
    private long last, touched;
    private float time = STILL;
    private boolean runs, drawing;
    private int beats;

    /** @param told runs on the main thread whenever there is a new picture */
    public Moving(Context c, Scene s, Runnable told) {
        context = c.getApplicationContext() == null ? c : c.getApplicationContext();
        this.told = told;
        source = shader(s);
        wide = s.wide;
    }

    /** What it looks like now. Null until the first picture is there. */
    public Bitmap clear() { return clear; }
    public Bitmap hazy() { return hazy; }

    /** Someone can see it. As many times as {@link #stop}. From the main thread, like all of these. */
    public void start() { users++; stir(); }

    /** Nobody can, any more. What it held is given back. */
    public void stop() {
        if (users == 0 || --users > 0) return;
        Choreographer.getInstance().removeFrameCallback(frame);
        runs = false;
        HandlerThread t = thread;
        if (t == null) return;
        thread = null;
        work.post(() -> { for (Sheet s : clears) s.close(); for (Sheet s : hazies) s.close(); clears.clear(); hazies.clear(); });
        t.quitSafely();
    }

    /** A touch, or the screen came on: it moves again. */
    public void stir() {
        touched = android.os.SystemClock.uptimeMillis();
        if (runs || users == 0) return;
        if (thread == null) {
            thread = new HandlerThread("moving", android.os.Process.THREAD_PRIORITY_DISPLAY);
            thread.start();
            work = new Handler(thread.getLooper());
        }
        if (!ValueAnimator.areAnimatorsEnabled() || context.getSystemService(PowerManager.class).isPowerSaveMode()) { if (clear == null) draw(); return; }
        runs = true;
        last = 0;
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            if (!runs) return;
            long now = ns / 1_000_000, idle = android.os.SystemClock.uptimeMillis() - touched - AWAKE;
            float speed = idle <= 0 ? 1 : Math.max(0, 1 - idle / (float) SLOWS);
            if (speed == 0) { runs = false; return; }                    // at rest
            if (++beats % 30 == 0 && context.getSystemService(PowerManager.class).isPowerSaveMode()) { runs = false; return; }       // turned on meanwhile
            Choreographer.getInstance().postFrameCallback(this);
            if (last == 0) last = now - FRAME;
            if (drawing || now - last < FRAME - 4) return;               // no faster than it needs to be, and never two at once
            time += Math.min(100, now - last) / 1000f * PACE * speed * speed * (3 - 2 * speed);
            if (time > 7200) time = STILL;                               // after hours of watching, or the numbers get too coarse
            last = now;
            draw();
        }
    };

    private void draw() {
        drawing = true;
        float at = time;
        Handler on = work;
        on.post(() -> {
            Bitmap a = null, b = null;
            try {
                if (clears.isEmpty()) for (int i = 0; i < KEPT; i++) { clears.add(new Sheet(wide)); hazies.add(new Sheet(HAZY)); }
                turn = (turn + 1) % KEPT;                                // never into the one that is on the screen
                a = clears.get(turn).draw(source, at);
                b = hazies.get(turn).draw(source, at);
            } catch (RuntimeException e) {
                android.util.Log.w("DumbifyMoving", "not drawn", e);
            }
            Bitmap c = a, h = b;
            main.post(() -> { drawing = false; if (c == null || h == null || users == 0) return; clear = c; hazy = h; told.run(); });
        });
    }
}
