package org.dumbify.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * The camera itself. Everything here runs on its own thread, and what it has to say comes on the main one.
 *
 * Zoom is counted from the main camera: 1 is what it sees. Where a wider camera exists on its own, anything below 1 opens that one.
 */
final class Lens {
    static final int OFF = 0, AUTO = 1, ON = 2;

    interface Told {
        /** The picture is moving. @param shape width by height of what is seen, as held upright */
        void ready(Size shape, float least, float most, boolean flash);
        void taken(byte[] jpeg);
        void recording(boolean on, boolean kept);
        void trouble(int words);
        void focused(boolean well);
    }

    private static final String TAG = "DumbifyCamera";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CameraManager cameras;
    private final Told told;
    private final Context context;
    private HandlerThread thread;
    private Handler on;
    private CameraDevice device;
    private CameraCaptureSession session;
    private CameraCharacteristics about;
    private CaptureRequest.Builder look;
    private ImageReader reader;
    private MediaRecorder recorder;
    private Surface preview;
    private SurfaceTexture texture;
    private String id = "";
    private boolean front, video, opening, taking;
    private volatile boolean recording;
    private long early;                                                 // when it was pressed, if that was before the camera was ready
    private int flash = AUTO, held, turn;                                // turn counts openings, so that a late answer is known to be late
    private float zoom = 1, wide = 1;                                   // wide: how much wider the camera now open sees than the main one
    private MeteringRectangle[] spot;

    Lens(Context c, Told told) {
        cameras = c.getSystemService(CameraManager.class);
        this.told = told;
        context = c;
    }

    // ---- Asked from the main thread

    void start(SurfaceTexture t, boolean front, boolean video) {
        if (thread == null) {
            thread = new HandlerThread("lens");
            thread.start();
            on = new Handler(thread.getLooper());
        }
        on.post(() -> {
            texture = t;
            if (this.front != front) zoom = 1;
            this.front = front;
            this.video = video;
            open();
        });
    }

    void stop() {
        if (thread == null) return;
        HandlerThread t = thread;
        thread = null;
        on.post(() -> { close(); t.quitSafely(); });
        try {
            t.join(1500);                                               // the next app may want it straight away
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void flash(int how) { ask(() -> { flash = how; show(); }); }
    void held(int degrees) { held = degrees; }

    void zoom(float to) {
        ask(() -> {
            zoom = to;
            if (!recording && !find().equals(id)) open(); else show();
        });
    }

    /** Sharp here, and as bright as here. From 0 to 1 across what is seen, upright. */
    void focus(float x, float y) { ask(() -> focusOn(x, y)); }
    void take() { ask(this::shoot); }
    /** @param sound whether the microphone may be used */
    void record(ParcelFileDescriptor to, boolean sound) { ask(() -> film(to, sound)); }
    void finish() { ask(this::cut); }
    boolean recording() { return recording; }

    private void ask(Runnable r) { if (thread != null) on.post(r); }

    private void say(Runnable r) { main.post(r); }

    // ---- Which camera

    private static float reach(CameraCharacteristics c) {               // focal length for the size of the sensor: smaller sees more
        float[] f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        android.util.SizeF s = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        return f == null || f.length == 0 || s == null ? 1 : f[0] / Math.max(.1f, s.getWidth());
    }

    private String find() {
        try {
            String first = null, wider = null;
            float is = 1;
            int side = front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
            for (String i : cameras.getCameraIdList()) {
                CameraCharacteristics c = cameras.getCameraCharacteristics(i);
                if (c.get(CameraCharacteristics.LENS_FACING) != side) continue;
                if (first == null) { first = i; is = reach(c); }
                else if (reach(c) < is * .85f && (wider == null || reach(c) < reach(cameras.getCameraCharacteristics(wider)))) wider = i;
            }
            if (first == null) { String[] any = cameras.getCameraIdList(); return any.length == 0 ? "" : any[0]; }         // only one, looking the other way
            float own = least(cameras.getCameraCharacteristics(first));
            other = own < .95f || wider == null ? own : reach(cameras.getCameraCharacteristics(wider)) / is;
            boolean step = zoom < .95f && own >= .95f && wider != null;
            wide = step ? other : 1;
            return step ? wider : first;
        } catch (CameraAccessException e) {
            return "";
        }
    }

    private float other = 1;                                            // the least zoom there is

    /** Whether there is one on the other side. */
    boolean both() {
        try {
            boolean f = false, b = false;
            for (String i : cameras.getCameraIdList()) if (cameras.getCameraCharacteristics(i).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT) f = true; else b = true;
            return f && b;
        } catch (CameraAccessException e) {
            return false;
        }
    }

    private static float least(CameraCharacteristics c) {
        Range<Float> r = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
        return r == null ? 1 : r.getLower();
    }

    private static float most(CameraCharacteristics c) {
        Range<Float> r = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
        return Math.min(8, r == null ? 1 : r.getUpper());
    }

    // ---- Opening it

    @SuppressLint("MissingPermission")
    private void open() {
        close();
        id = find();
        if (id.isEmpty()) { say(() -> told.trouble(R.string.broken)); return; }
        int mine = ++turn;
        opening = true;
        try {
            about = cameras.getCameraCharacteristics(id);
            cameras.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    if (mine != turn) { d.close(); return; }
                    opening = false;
                    device = d;
                    connect(null);
                }
                @Override public void onDisconnected(CameraDevice d) { gone(d, mine, R.string.busy); }
                @Override public void onError(CameraDevice d, int why) { gone(d, mine, why == ERROR_CAMERA_IN_USE || why == ERROR_MAX_CAMERAS_IN_USE ? R.string.busy : R.string.broken); }
            }, on);
        } catch (CameraAccessException | SecurityException | IllegalArgumentException e) {
            Log.w(TAG, "not opened", e);
            opening = false;
            say(() -> told.trouble(R.string.broken));
        }
    }

    private void gone(CameraDevice d, int mine, int words) {
        d.close();
        if (mine != turn) return;
        opening = false;
        device = null;
        if (recording) cut();
        say(() -> told.trouble(words));
    }

    private Size size(Size[] of, boolean broad, int most) {
        Size best = null;
        for (Size s : of) {
            if (Math.abs(s.getWidth() / (float) s.getHeight() - (broad ? 16f / 9 : 4f / 3)) > .03f || s.getWidth() > most) continue;
            if (best == null || s.getWidth() > best.getWidth()) best = s;
        }
        return best != null ? best : of[0];
    }

    /** @param film where a video goes, or null */
    private void connect(Surface film) {
        if (device == null || texture == null) return;
        StreamConfigurationMap map = about.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) { say(() -> told.trouble(R.string.broken)); return; }
        Size see = size(map.getOutputSizes(SurfaceTexture.class), video, 1920);
        texture.setDefaultBufferSize(see.getWidth(), see.getHeight());
        if (preview != null) preview.release();
        preview = new Surface(texture);
        List<OutputConfiguration> to = new ArrayList<>();
        to.add(new OutputConfiguration(preview));
        if (film != null) to.add(new OutputConfiguration(film));
        if (!video) {
            Size full = size(map.getOutputSizes(ImageFormat.JPEG), false, 9000);
            if (reader != null) reader.close();
            reader = ImageReader.newInstance(full.getWidth(), full.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(this::arrived, on);
            to.add(new OutputConfiguration(reader.getSurface()));
        }
        CameraDevice mine = device;
        try {
            device.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR, to, on::post, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (device != mine) return;
                    session = s;
                    taking = false;
                    spot = null;
                    try {
                        look = device.createCaptureRequest(film != null ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
                    } catch (CameraAccessException e) {
                        say(() -> told.trouble(R.string.broken));
                        return;
                    }
                    look.addTarget(preview);
                    if (film != null) look.addTarget(film);
                    show();
                    if (film != null) roll();
                    else if (!video && early > 0) on.postDelayed(() -> { if (android.os.SystemClock.elapsedRealtime() - early < 4000) shoot(); early = 0; }, 350);      // once it has seen how bright it is
                    Integer stands = about.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    boolean lies = stands == null || stands % 180 != 0;
                    Size shape = lies ? new Size(see.getHeight(), see.getWidth()) : see;
                    float least = other, most = most(about) * wide;
                    boolean lamp = Boolean.TRUE.equals(about.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
                    say(() -> told.ready(shape, least, most, lamp));
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { say(() -> told.trouble(R.string.broken)); }
            }));
        } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
            Log.w(TAG, "not connected", e);
            say(() -> told.trouble(R.string.broken));
        }
    }

    private void close() {
        turn++;
        if (recording) cut();
        if (session != null) session.close();
        session = null;
        if (device != null) device.close();
        device = null;
        if (reader != null) reader.close();
        reader = null;
        taking = opening = false;
    }

    // ---- What every picture is taken with

    private void set(CaptureRequest.Builder b, boolean still) {
        b.set(CaptureRequest.CONTROL_ZOOM_RATIO, Math.max(least(about), Math.min(most(about), zoom / wide)));
        int[] can = about.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        int want = spot != null ? CaptureRequest.CONTROL_AF_MODE_AUTO : video ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO : CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        if (has(can, want)) b.set(CaptureRequest.CONTROL_AF_MODE, want);
        if (spot != null) {
            if (many(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)) b.set(CaptureRequest.CONTROL_AF_REGIONS, spot);
            if (many(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)) b.set(CaptureRequest.CONTROL_AE_REGIONS, spot);
        }
        b.set(CaptureRequest.CONTROL_AE_MODE, !lamp() || video || flash == OFF ? CaptureRequest.CONTROL_AE_MODE_ON : flash == ON ? CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH : CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH);
        if (lamp()) b.set(CaptureRequest.FLASH_MODE, video && flash == ON ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
        if (video && has(about.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES), CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)) b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON);
        if (still) {
            b.set(CaptureRequest.JPEG_ORIENTATION, upright());
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
        }
    }

    private boolean lamp() { return Boolean.TRUE.equals(about.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)); }
    private boolean many(CameraCharacteristics.Key<Integer> k) { Integer n = about.get(k); return n != null && n > 0; }

    private static boolean has(int[] all, int one) {
        if (all != null) for (int i : all) if (i == one) return true;
        return false;
    }

    /** How far to turn a picture so that its top is up. */
    private int upright() {
        Integer s = about.get(CameraCharacteristics.SENSOR_ORIENTATION);
        int stands = s == null ? 90 : s;
        boolean mirrored = Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT).equals(about.get(CameraCharacteristics.LENS_FACING));
        return (stands + (mirrored ? -held : held) + 360) % 360;
    }

    private void show() {
        if (session == null || look == null) return;
        try {
            set(look, false);
            session.setRepeatingRequest(look.build(), null, on);
        } catch (CameraAccessException | IllegalStateException e) {
            Log.w(TAG, "not shown", e);
        }
    }

    private void focusOn(float x, float y) {
        Rect all = about == null ? null : about.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (session == null || all == null || !many(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) && !many(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)) return;
        Integer s = about.get(CameraCharacteristics.SENSOR_ORIENTATION);
        float u, v;                                                     // the same point, as the sensor lies in the phone
        switch (s == null ? 90 : s) {
            case 90 -> { u = y; v = 1 - x; }
            case 180 -> { u = 1 - x; v = 1 - y; }
            case 270 -> { u = 1 - y; v = front ? 1 - x : x; }
            default -> { u = x; v = y; }
        }
        int w = all.width() / 10, l = Math.max(0, Math.min(all.width() - w, Math.round(u * all.width()) - w / 2)), t = Math.max(0, Math.min(all.height() - w, Math.round(v * all.height()) - w / 2));
        spot = new MeteringRectangle[] {new MeteringRectangle(l, t, w, w, MeteringRectangle.METERING_WEIGHT_MAX)};
        on.removeCallbacks(let);
        show();
        try {
            look.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
            boolean[] said = {false};
            session.capture(look.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureCompleted(CameraCaptureSession c, CaptureRequest r, TotalCaptureResult got) {
                    if (said[0]) return;
                    said[0] = true;
                    Integer af = got.get(CaptureResult.CONTROL_AF_STATE);
                    say(() -> told.focused(af == null || af != CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED));
                }
            }, on);
        } catch (CameraAccessException | IllegalStateException e) {
            Log.w(TAG, "not focused", e);
        } finally {
            look.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
        }
        on.postDelayed(let, 6000);
    }

    /** Back to finding what is sharp by itself. */
    private final Runnable let = () -> { spot = null; show(); };

    // ---- A photo

    private void shoot() {
        if (session == null || reader == null) { early = android.os.SystemClock.elapsedRealtime(); return; }
        if (taking) return;
        taking = true;
        if (flash == OFF || !lamp()) { still(); return; }
        // With a flash, the camera first has to find out how much of it: it blinks, and says when it knows.
        boolean[] done = {false};
        Runnable go = () -> { if (!done[0]) { done[0] = true; still(); } };
        try {
            CameraCaptureSession.CaptureCallback wait = new CameraCaptureSession.CaptureCallback() {
                private boolean began;
                @Override public void onCaptureCompleted(CameraCaptureSession c, CaptureRequest r, TotalCaptureResult got) {
                    Integer ae = got.get(CaptureResult.CONTROL_AE_STATE);
                    if (ae == null) { go.run(); return; }
                    if (ae == CaptureResult.CONTROL_AE_STATE_PRECAPTURE) began = true;
                    else if (began && (ae == CaptureResult.CONTROL_AE_STATE_CONVERGED || ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED || ae == CaptureResult.CONTROL_AE_STATE_LOCKED)) go.run();
                }
            };
            session.setRepeatingRequest(look.build(), wait, on);
            look.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START);
            session.capture(look.build(), wait, on);
            look.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_IDLE);
            on.postDelayed(go, 900);
        } catch (CameraAccessException | IllegalStateException e) {
            go.run();
        }
    }

    private void still() {
        if (session == null || device == null || reader == null) { taking = false; return; }
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            set(b, true);
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureFailed(CameraCaptureSession c, CaptureRequest r, android.hardware.camera2.CaptureFailure f) {
                    taking = false;
                    say(() -> told.trouble(R.string.broken));
                }
            }, on);
            show();
        } catch (CameraAccessException | IllegalStateException e) {
            taking = false;
            say(() -> told.trouble(R.string.broken));
        }
    }

    private void arrived(ImageReader r) {
        taking = false;
        try (Image i = r.acquireNextImage()) {
            if (i == null) return;
            ByteBuffer b = i.getPlanes()[0].getBuffer();
            byte[] jpeg = new byte[b.remaining()];
            b.get(jpeg);
            say(() -> told.taken(jpeg));
        }
    }

    // ---- A video

    private void film(ParcelFileDescriptor to, boolean sound) {
        if (device == null || recording) { shut(to); return; }
        recording = true;
        StreamConfigurationMap map = about.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size s = size(map.getOutputSizes(MediaRecorder.class), true, 1920);
        try {
            MediaRecorder r = recorder = new MediaRecorder(context);
            if (sound) r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            r.setVideoSize(s.getWidth(), s.getHeight());
            r.setVideoFrameRate(30);
            r.setVideoEncodingBitRate(Math.round(s.getWidth() * s.getHeight() * 30 * .27f));
            if (sound) {
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                r.setAudioSamplingRate(48000);
                r.setAudioEncodingBitRate(192000);
                r.setAudioChannels(2);
            }
            r.setOrientationHint(upright());
            r.setOutputFile(to.getFileDescriptor());
            r.setOnErrorListener((x, what, extra) -> on.post(this::cut));
            r.setOnInfoListener((x, what, extra) -> { if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) on.post(this::cut); });
            r.prepare();
            shut(to);
            connect(r.getSurface());
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "can't record", e);
            shut(to);
            drop();
            say(() -> { told.trouble(R.string.no_video); told.recording(false, false); });
        }
    }

    private static void shut(ParcelFileDescriptor f) { try { f.close(); } catch (IOException e) { Log.w(TAG, "not closed", e); } }

    private void roll() {
        if (recorder == null) return;
        try {
            recorder.start();
            say(() -> told.recording(true, false));
        } catch (IllegalStateException e) {
            drop();
            say(() -> { told.trouble(R.string.no_video); told.recording(false, false); });
        }
    }

    private void drop() {
        recording = false;
        if (recorder != null) recorder.release();
        recorder = null;
    }

    private void cut() {
        if (!recording) return;
        boolean well = true;
        try {
            if (session != null) session.stopRepeating();
            if (recorder != null) recorder.stop();
        } catch (CameraAccessException | RuntimeException e) {
            well = false;                                               // stopped before there was a single picture
        }
        drop();
        if (device != null) connect(null);
        boolean kept = well;
        say(() -> { if (!kept) told.trouble(R.string.no_video); told.recording(false, false); });
    }
}
