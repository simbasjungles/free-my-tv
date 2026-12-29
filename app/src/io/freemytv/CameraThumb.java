package io.freemytv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Surface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Fetches and caches still preview tiles for CCTV cameras. Uses the camera's HTTP/HTTPS JPEG snapshot URL first when
 * configured (fast, zero MediaCodec/GL cost), otherwise reads one H.264/H.265 key frame from the sub-stream via
 * RtspClient and decodes it onto an off-screen EGL surface. Tracks online/offline status and last refresh timestamp.
 */
final class CameraThumb {
    static final int W = 480, H = 270;
    private static final long GIVE_UP_MS = 25_000;
    private static final int FW = 640, FH = 360;

    static final class Status {
        volatile boolean online;
        volatile boolean checked;
        volatile long updatedAt;
        volatile String lastError = "";
    }

    private static final Map<String, Status> STATUSES = new ConcurrentHashMap<>();

    static Status statusOf(String cameraId) {
        Status s = STATUSES.get(cameraId);
        if (s == null) {
            s = new Status();
            STATUSES.put(cameraId, s);
        }
        return s;
    }

    static File cacheFile(Context c, String cameraId) {
        String safe = cameraId == null ? "default" : cameraId.replaceAll("[^A-Za-z0-9_-]", "");
        return new File(c.getApplicationContext().getCacheDir(), "camera-still-" + safe + ".jpg");
    }

    static void deleteCache(Context c, String cameraId) {
        STATUSES.remove(cameraId);
        File f = cacheFile(c, cameraId);
        if (f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private final Context context;
    private CameraConfig.Camera camera;
    private final Handler main = new Handler(Looper.getMainLooper());
    private long lastAt;
    private boolean busy;
    private volatile boolean gone;

    CameraThumb(Context c, CameraConfig.Camera cam) {
        context = c.getApplicationContext();
        camera = cam.copy();
    }

    void updateCamera(CameraConfig.Camera cam) {
        String oldSig = camera.url + "|" + camera.subUrl + "|" + camera.snapshotUrl + "|" + camera.rotate + "|" + camera.name;
        camera = cam.copy();
        String newSig = camera.url + "|" + camera.subUrl + "|" + camera.snapshotUrl + "|" + camera.rotate + "|" + camera.name;
        if (!oldSig.equals(newSig)) lastAt = 0;
    }

    String id() {
        return camera.id;
    }

    /** Returns the cached tile bitmap from disk, or null if none exists yet. */
    Bitmap cached() {
        File f = cacheFile(context, camera.id);
        if (!f.exists()) return null;
        Bitmap raw = BitmapFactory.decodeFile(f.getPath());
        if (raw == null) return null;
        Bitmap rotated = rotate(raw, camera.rotate);
        if (rotated != raw) raw.recycle();
        Bitmap out = renderTile(rotated, camera.displayName(), statusOf(camera.id),
                CameraConfig.showStatusBadge(context), CameraConfig.showNameOnTile(context));
        rotated.recycle();
        return out;
    }

    /** Grabs a new still if the configured interval has elapsed. */
    void refresh(boolean force, Consumer<Bitmap> done) {
        int everySec = camera.refreshSec > 0 ? camera.refreshSec : CameraConfig.refreshSec(context);
        if (!force && everySec <= 0) return;   // Manual only
        long now = System.currentTimeMillis();
        if (busy || gone || (!force && now - lastAt < everySec * 1000L)) return;
        busy = true;
        lastAt = now;
        final CameraConfig.Camera snap = camera.copy();
        final Status st = statusOf(snap.id);
        final boolean showBadge = CameraConfig.showStatusBadge(context);
        final boolean showName = CameraConfig.showNameOnTile(context);

        if (snap.snapshotUrl != null && !snap.snapshotUrl.trim().isEmpty()) {
            new Thread(() -> fetchHttpThenFallback(snap, st, showBadge, showName, done), "cam-snap-" + snap.id).start();
        } else {
            grabRtsp(snap, st, showBadge, showName, done);
        }
    }

    private void fetchHttpThenFallback(CameraConfig.Camera snap, Status st, boolean showBadge, boolean showName, Consumer<Bitmap> done) {
        Bitmap raw = null;
        try {
            String[] creds = RtspClient.credentials(snap.url);
            byte[] jpeg = RtspClient.fetchSnapshot(snap.snapshotUrl, creds[0], creds[1], 8000);
            raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            if (raw != null) {
                deliverFrame(raw, snap, st, showBadge, showName, done);
                return;
            }
        } catch (Exception e) {
            AppLog.w("camera snapshot (" + snap.id + "): " + RtspClient.safeError(e));
        }
        // Fallback to RTSP key frame if snapshot failed
        grabRtsp(snap, st, showBadge, showName, done);
    }

    private void grabRtsp(CameraConfig.Camera snap, Status st, boolean showBadge, boolean showName, Consumer<Bitmap> done) {
        String streamUrl = snap.effectiveSubUrl();
        new Grab(streamUrl, (frame, err) -> {
            if (frame != null) {
                deliverFrame(frame, snap, st, showBadge, showName, done);
            } else {
                st.online = false;
                st.checked = true;
                st.lastError = err == null ? "no response" : err;
                Bitmap fallback = null;
                File f = cacheFile(context, snap.id);
                if (f.exists() && !gone) {
                    Bitmap prev = BitmapFactory.decodeFile(f.getPath());
                    if (prev != null) {
                        Bitmap rot = rotate(prev, snap.rotate);
                        if (rot != prev) prev.recycle();
                        fallback = renderTile(rot, snap.displayName(), st, showBadge, showName);
                        rot.recycle();
                    }
                }
                final Bitmap result = fallback;
                main.post(() -> {
                    busy = false;
                    if (result != null && !gone) done.accept(result);
                });
            }
        }).start();
    }

    private void deliverFrame(Bitmap frame, CameraConfig.Camera snap, Status st, boolean showBadge, boolean showName, Consumer<Bitmap> done) {
        if (gone) {
            frame.recycle();
            main.post(() -> busy = false);
            return;
        }
        try (OutputStream os = new FileOutputStream(cacheFile(context, snap.id))) {
            frame.compress(Bitmap.CompressFormat.JPEG, 85, os);
        } catch (Exception e) {
            AppLog.w("camera still save: " + RtspClient.safeError(e));
        }
        st.online = true;
        st.checked = true;
        st.updatedAt = System.currentTimeMillis();
        st.lastError = "";
        Bitmap rot = rotate(frame, snap.rotate);
        if (rot != frame) frame.recycle();
        Bitmap tile = renderTile(rot, snap.displayName(), st, showBadge, showName);
        rot.recycle();
        main.post(() -> {
            busy = false;
            if (!gone) done.accept(tile);
        });
    }

    /** Saves a frame grabbed from the live popup and returns the refreshed tile bitmap. */
    Bitmap keep(Bitmap frame) {
        lastAt = System.currentTimeMillis();
        Status st = statusOf(camera.id);
        st.online = true;
        st.checked = true;
        st.updatedAt = lastAt;
        st.lastError = "";
        try (OutputStream os = new FileOutputStream(cacheFile(context, camera.id))) {
            frame.compress(Bitmap.CompressFormat.JPEG, 85, os);
        } catch (Exception e) {
            AppLog.w("camera still save: " + RtspClient.safeError(e));
        }
        Bitmap rot = rotate(frame, camera.rotate);
        Bitmap tile = renderTile(rot, camera.displayName(), st,
                CameraConfig.showStatusBadge(context), CameraConfig.showNameOnTile(context));
        if (rot != frame) rot.recycle();
        return tile;
    }

    void forget() {
        gone = true;
    }

    static Bitmap rotate(Bitmap src, int degrees) {
        int d = CameraConfig.normalizeRotation(degrees);
        if (d == 0 || src == null) return src;
        Matrix m = new Matrix();
        m.postRotate(d);
        try {
            return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        } catch (OutOfMemoryError e) {
            return src;
        }
    }

    /** Renders a crisp 16:9 CCTV tile with subtle scrims, LIVE/OFFLINE badge, and optional camera name. */
    static Bitmap renderTile(Bitmap src, String name, Status st, boolean showBadge, boolean showName) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float s = Math.max((float) W / src.getWidth(), (float) H / src.getHeight());
        float w = src.getWidth() * s, h = src.getHeight() * s;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(src, null, new RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), p);

        if (showBadge) {
            p.setShader(new LinearGradient(0, 0, 0, H * 0.42f, 0x66000000, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H * 0.42f, p);
            p.setShader(null);
            boolean offline = st != null && st.checked && !st.online;
            String badge = offline ? "OFF" : "LIVE";
            int pillColor = offline ? 0xCC3A3A3C : 0xDDC5221F;
            int dotColor = offline ? 0xFFFF9F0A : 0xFFFFFFFF;
            Paint t = Ui.text(Ui.displaySemibold != null ? Ui.displaySemibold : Ui.semibold, 22, 0xFFFFFFFF);
            float tw = t.measureText(badge);
            float right = 22 + 30 + tw + 14;
            p.setColor(pillColor);
            c.drawRoundRect(new RectF(20, 18, right, 56), 10, 10, p);
            p.setColor(dotColor);
            c.drawCircle(38, 37, 6, p);
            c.drawText(badge, 52, 37 + Ui.halfCap(t), t);
        }

        if (showName && name != null && !name.trim().isEmpty()) {
            p.setShader(new LinearGradient(0, H * 0.56f, 0, H, 0x00000000, 0xB8000000, Shader.TileMode.CLAMP));
            c.drawRect(0, H * 0.56f, W, H, p);
            p.setShader(null);
            TextPaint tp = new TextPaint(Ui.text(Ui.medium != null ? Ui.medium : Ui.regular, 24, 0xF2FFFFFF));
            String clipped = TextUtils.ellipsize(name.trim(), tp, W - 44, TextUtils.TruncateAt.END).toString();
            c.drawText(clipped, 22, H - 20, tp);
        }
        return b;
    }

    /** Generates a clean placeholder tile when no cached frame exists yet. */
    static Bitmap placeholder(String name, Status st) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, H, 0xFF2B3544, 0xFF141922, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);

        // Drawn CCTV camera silhouette
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(0xCCFFFFFF);
        c.drawRoundRect(new RectF(172, 92, 286, 160), 14, 14, p);
        c.drawLine(286, 114, 314, 98, p);
        c.drawLine(314, 98, 314, 154, p);
        c.drawLine(314, 154, 286, 138, p);
        c.drawCircle(228, 126, 17, p);
        p.setStyle(Paint.Style.FILL);
        boolean offline = st != null && st.checked && !st.online;
        int pillColor = offline ? 0xCC3A3A3C : 0xDDC5221F;
        p.setColor(pillColor);
        Paint t = Ui.text(Ui.displaySemibold != null ? Ui.displaySemibold : Ui.semibold, 22, 0xFFFFFFFF);
        String badge = offline ? "OFF" : "LIVE";
        c.drawRoundRect(new RectF(20, 18, 52 + t.measureText(badge) + 14, 56), 10, 10, p);
        p.setColor(offline ? 0xFFFF9F0A : 0xFFFFFFFF);
        c.drawCircle(38, 37, 6, p);
        c.drawText(badge, 52, 37 + Ui.halfCap(t), t);

        if (name != null && !name.trim().isEmpty()) {
            TextPaint tp = new TextPaint(Ui.text(Ui.medium != null ? Ui.medium : Ui.regular, 24, 0xE6FFFFFF));
            String clipped = TextUtils.ellipsize(name.trim(), tp, W - 44, TextUtils.TruncateAt.END).toString();
            c.drawText(clipped, 22, H - 20, tp);
        }
        return b;
    }

    // MARK: - RTSP key frame -> MediaCodec -> SurfaceTexture -> EGL pbuffer -> Bitmap

    private interface GrabCallback {
        void done(Bitmap frame, String error);
    }

    private final class Grab implements SurfaceTexture.OnFrameAvailableListener {
        private final String url;
        private final GrabCallback done;
        private HandlerThread thread;
        private Handler handler;
        private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        private EGLContext egl = EGL14.EGL_NO_CONTEXT;
        private EGLSurface pbuffer = EGL14.EGL_NO_SURFACE;
        private int texture, program;
        private SurfaceTexture surfaceTexture;
        private Surface surface;
        private volatile RtspClient rtsp;
        private volatile boolean finished;
        private Bitmap result;
        private String error;
        private final float[] matrix = new float[16];

        Grab(String url, GrabCallback done) {
            this.url = url;
            this.done = done;
        }

        void start() {
            thread = new HandlerThread("camera-still");
            thread.start();
            handler = new Handler(thread.getLooper());
            handler.post(() -> {
                try {
                    setUpGl();
                    surfaceTexture = new SurfaceTexture(texture);
                    surfaceTexture.setDefaultBufferSize(FW, FH);
                    surfaceTexture.setOnFrameAvailableListener(this, handler);
                    surface = new Surface(surfaceTexture);
                } catch (Exception e) {
                    finish(null, RtspClient.safeError(e));
                    cleanUp();
                    return;
                }
                handler.postDelayed(() -> finish(null, "timed out"), GIVE_UP_MS);
                new Thread(this::stream, "camera-rtsp").start();
            });
        }

        private void stream() {
            MediaCodec codec = null;
            try {
                RtspClient client = new RtspClient(url);
                rtsp = client;
                RtspClient.Frame f = client.read(15_000);
                if (finished) return;
                codec = MediaCodec.createDecoderByType(f.mime);
                MediaFormat format = MediaFormat.createVideoFormat(f.mime, FW, FH);
                format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(f.data.length + 1024, 512 * 1024));
                codec.configure(format, surface, null, 0);
                codec.start();
                int in = codec.dequeueInputBuffer(2_000_000);
                if (in < 0) throw new IllegalStateException("decoder busy");
                ByteBuffer buf = codec.getInputBuffer(in);
                buf.clear();
                buf.put(f.data);
                codec.queueInputBuffer(in, 0, f.data.length, 0, 0);
                int eos = codec.dequeueInputBuffer(2_000_000);
                if (eos >= 0) codec.queueInputBuffer(eos, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                long until = SystemClock.uptimeMillis() + 4500;
                boolean shown = false;
                while (!shown && !finished && SystemClock.uptimeMillis() < until) {
                    int outIndex = codec.dequeueOutputBuffer(info, 100_000);
                    if (outIndex >= 0) {
                        boolean hasFrame = info.size > 0;
                        codec.releaseOutputBuffer(outIndex, hasFrame);
                        shown = hasFrame;
                        if (!hasFrame && (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    }
                }
                if (!shown) throw new IllegalStateException("decoder produced no picture");
                for (int i = 0; i < 40 && !finished; i++) Thread.sleep(50);
            } catch (Exception e) {
                String msg = RtspClient.safeError(e);
                handler.post(() -> finish(null, msg));
            } finally {
                if (codec != null) {
                    try { codec.stop(); } catch (Exception ignored) {}
                    codec.release();
                }
                handler.post(() -> {
                    finish(null, "no picture");
                    cleanUp();
                });
            }
        }

        @Override public void onFrameAvailable(SurfaceTexture st) {
            if (finished) return;
            try {
                st.updateTexImage();
                st.getTransformMatrix(matrix);
                finish(read(), null);
            } catch (Exception e) {
                finish(null, RtspClient.safeError(e));
            }
        }

        private void finish(Bitmap frame, String why) {
            if (finished) return;
            finished = true;
            result = frame;
            error = why;
            if (why != null) AppLog.w("camera still: " + why);
            RtspClient r = rtsp;
            if (r != null) r.cancel();
        }

        private void cleanUp() {
            if (surface != null) surface.release();
            if (surfaceTexture != null) surfaceTexture.release();
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer);
                if (egl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, egl);
                EGL14.eglTerminate(display);
            }
            handler.removeCallbacksAndMessages(null);
            thread.quitSafely();
            done.done(result, error);
        }

        private void setUpGl() {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] version = new int[2];
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) throw new IllegalStateException("no EGL");
            int[] attrs = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) || count[0] == 0) {
                throw new IllegalStateException("no EGL config");
            }
            egl = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            pbuffer = EGL14.eglCreatePbufferSurface(display, configs[0],
                    new int[] {EGL14.EGL_WIDTH, FW, EGL14.EGL_HEIGHT, FH, EGL14.EGL_NONE}, 0);
            if (!EGL14.eglMakeCurrent(display, pbuffer, pbuffer, egl)) throw new IllegalStateException("EGL make current failed");
            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            texture = tex[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER,
                    "attribute vec2 p; uniform mat4 m; varying vec2 uv;"
                            + "void main(){ uv = (m * vec4(p * 0.5 + 0.5, 0.0, 1.0)).xy; gl_Position = vec4(p.x, -p.y, 0.0, 1.0); }"));
            GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER,
                    "#extension GL_OES_EGL_image_external : require\n precision mediump float; varying vec2 uv;"
                            + " uniform samplerExternalOES t; void main(){ gl_FragColor = texture2D(t, uv); }"));
            GLES20.glLinkProgram(program);
        }

        private int shader(int type, String code) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, code);
            GLES20.glCompileShader(s);
            return s;
        }

        private Bitmap read() {
            GLES20.glViewport(0, 0, FW, FH);
            GLES20.glUseProgram(program);
            FloatBuffer quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(new float[] {-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
            int p = GLES20.glGetAttribLocation(program, "p");
            GLES20.glEnableVertexAttribArray(p);
            GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, quad);
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "m"), 1, false, matrix, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "t"), 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            ByteBuffer pixels = ByteBuffer.allocateDirect(FW * FH * 4).order(ByteOrder.nativeOrder());
            GLES20.glReadPixels(0, 0, FW, FH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
            pixels.rewind();
            Bitmap b = Bitmap.createBitmap(FW, FH, Bitmap.Config.ARGB_8888);
            b.copyPixelsFromBuffer(pixels);
            return b;
        }
    }
}
