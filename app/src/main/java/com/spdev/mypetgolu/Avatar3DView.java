package com.spdev.mypetgolu;

import android.content.Context;
import android.graphics.Color;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * The buddy as a real 3D character (v0.10.0), replacing the old 2D
 * Canvas pet. The model is procedural - spheres, cylinders, cones and
 * tori assembled in code and lit with a small OpenGL ES 2.0 shader -
 * so there is no model file, no library and almost no memory cost,
 * which keeps it friendly on low-RAM phones.
 *
 * Appearance comes from AvatarConfig (edited by asking in Chats or
 * Talk Live - there is no buddy-settings screen). Animation states:
 * idle (bob + blink), listening, thinking, speaking (mouth follows
 * setMouthLevel, fed from the Live audio), happy (tap / celebrate()).
 *
 * Rendering is capped at ~30 fps via a handler + WHEN_DIRTY, and only
 * runs while the view is attached and visible.
 */
public class Avatar3DView extends GLSurfaceView {

    public static final int STATE_IDLE = 0;
    public static final int STATE_LISTENING = 1;
    public static final int STATE_THINKING = 2;
    public static final int STATE_SPEAKING = 3;
    public static final int STATE_HAPPY = 4;

    private final BuddyRenderer renderer = new BuddyRenderer();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean looping = false;
    private boolean paused = false;

    private final Runnable frameTick = new Runnable() {
        @Override
        public void run() {
            if (!looping) return;
            if (!paused && getVisibility() == VISIBLE) requestRender();
            handler.postDelayed(this, 33);
        }
    };

    public Avatar3DView(Context context) {
        super(context);
        setEGLContextClientVersion(2);
        setPreserveEGLContextOnPause(true);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        setContentDescription("3D buddy avatar");
        renderer.config = AvatarConfig.load(context);
    }

    /** Shows this appearance (call after an avatar edit). */
    public void setConfig(AvatarConfig config) {
        if (config != null) renderer.config = config;
        requestRender();
    }

    /** Reloads the appearance from Prefs (after an edit elsewhere). */
    public void refreshFromPrefs() {
        renderer.config = AvatarConfig.load(getContext());
        requestRender();
    }

    public AvatarConfig getConfig() {
        return renderer.config;
    }

    public void setState(int state) {
        renderer.state = state;
        requestRender();
    }

    /** 0..1 mouth opening while speaking (Live audio level). */
    public void setMouthLevel(float level) {
        if (level < 0f) level = 0f;
        if (level > 1f) level = 1f;
        renderer.mouthLevel = level;
    }

    /** A short happy jump + wave, then back to idle. */
    public void celebrate() {
        renderer.happyUntil = SystemClock.uptimeMillis() + 1600;
        requestRender();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!looping) {
            looping = true;
            handler.post(frameTick);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        looping = false;
        handler.removeCallbacks(frameTick);
        super.onDetachedFromWindow();
    }

    @Override
    public void onPause() {
        paused = true;
        super.onPause();
    }

    @Override
    public void onResume() {
        paused = false;
        super.onResume();
        requestRender();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            celebrate();
            performClick();
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    // ------------------------------------------------------------ renderer

    private static class Mesh {
        FloatBuffer positions;
        FloatBuffer normals;
        int vertexCount;
    }

    private class BuddyRenderer implements Renderer {
        volatile AvatarConfig config;
        volatile int state = STATE_IDLE;
        volatile float mouthLevel = 0f;
        volatile long happyUntil = 0;

        private int program;
        private int aPos, aNorm, uMvp, uModel, uColor;
        private Mesh sphere, cylinder, cone, box, torus;
        private float aspect = 1f;
        private final float[] proj = new float[16];
        private final float[] view = new float[16];
        private final float[] vp = new float[16];
        private final float[] model = new float[16];
        private final float[] tmp = new float[16];
        private final float[] mvp = new float[16];
        private long startMs = SystemClock.uptimeMillis();

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig configEgl) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            program = buildProgram();
            aPos = GLES20.glGetAttribLocation(program, "aPos");
            aNorm = GLES20.glGetAttribLocation(program, "aNorm");
            uMvp = GLES20.glGetUniformLocation(program, "uMVP");
            uModel = GLES20.glGetUniformLocation(program, "uModel");
            uColor = GLES20.glGetUniformLocation(program, "uColor");
            sphere = makeSphere(18, 12);
            cylinder = makeCylinder(18);
            cone = makeCone(18);
            box = makeBox();
            torus = makeTorus(22, 8);
            startMs = SystemClock.uptimeMillis();
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int width, int height) {
            GLES20.glViewport(0, 0, width, height);
            aspect = height == 0 ? 1f : (float) width / (float) height;
            // fit the buddy (about 3.9 units tall, 3.2 wide with the
            // platform) whatever the view's shape: tall Home area or a
            // short wide chat strip. The frustum top is at the near
            // plane (3 units), the buddy sits 7.2 units away.
            float halfHeight = 1.95f;
            if (aspect < 1.6f / halfHeight) halfHeight = 1.6f / aspect;
            float top = halfHeight * 3f / 7.2f;
            Matrix.frustumM(proj, 0, -top * aspect, top * aspect, -top, top, 3f, 20f);
            Matrix.setLookAtM(view, 0, 0f, 0.25f, 7.2f, 0f, 0f, 0f, 0f, 1f, 0f);
            Matrix.multiplyMM(vp, 0, proj, 0, view, 0);
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            AvatarConfig cfg = config;
            if (cfg == null) {
                GLES20.glClearColor(1f, 0.95f, 0.85f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
                return;
            }
            int bg = cfg.backgroundColor;
            GLES20.glClearColor(Color.red(bg) / 255f, Color.green(bg) / 255f,
                    Color.blue(bg) / 255f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            GLES20.glUseProgram(program);

            float t = (SystemClock.uptimeMillis() - startMs) / 1000f;
            int st = state;
            if (SystemClock.uptimeMillis() < happyUntil) st = STATE_HAPPY;

            // animation parameters for this frame
            float bob = (float) Math.sin(t * 2.0) * 0.035f;
            float sway = (float) Math.sin(t * 0.7) * 6f;
            float headTilt = (float) Math.sin(t * 0.9) * 2.5f;
            float armSwing = (float) Math.sin(t * 2.0) * 7f;
            float jump = 0f;
            float mouth = 0.08f;
            if (st == STATE_LISTENING) {
                bob = (float) Math.sin(t * 2.6) * 0.03f;
                headTilt = (float) Math.sin(t * 1.8) * 5f;
                armSwing = 14f + (float) Math.sin(t * 3.0) * 5f;
            } else if (st == STATE_THINKING) {
                bob = (float) Math.sin(t * 1.4) * 0.02f;
                headTilt = 9f + (float) Math.sin(t * 1.1) * 3f;
                sway = (float) Math.sin(t * 0.5) * 9f;
            } else if (st == STATE_SPEAKING) {
                float level = mouthLevel;
                if (level <= 0.01f) {
                    level = 0.35f + 0.3f * (float) Math.abs(Math.sin(t * 9.0));
                }
                mouth = 0.15f + 0.85f * level;
                bob = (float) Math.sin(t * 5.0) * 0.025f;
                headTilt = (float) Math.sin(t * 2.2) * 3.5f;
                armSwing = (float) Math.sin(t * 4.0) * 10f;
            } else if (st == STATE_HAPPY) {
                jump = Math.abs((float) Math.sin(t * 7.0)) * 0.20f;
                mouth = 0.55f;
                armSwing = 55f;
            }
            // blink: closed for ~120 ms every ~3.4 s
            float blinkPhase = t % 3.4f;
            float eyeScaleY = blinkPhase > 3.26f ? 0.12f : 1f;

            drawScene(cfg, t, st);
            drawBuddy(cfg, t, st, bob + jump, sway, headTilt, armSwing, mouth, eyeScaleY);
        }

        // ---------------------------------------------------------- scene

        private void drawScene(AvatarConfig cfg, float t, int st) {
            // ground platform + soft shadow + accent ring
            draw(cylinder, darken(cfg.backgroundColor, 0.88f),
                    0f, -1.62f, 0f, 1.45f, 0.07f, 1.45f, 0, 0, 0);
            draw(cylinder, withAlpha(0xFF000000, 46),
                    0f, -1.57f, 0f, 0.95f, 0.02f, 0.95f, 0, 0, 0);
            float ringPulse = st == STATE_LISTENING
                    ? 1.10f + 0.05f * (float) Math.sin(t * 4.0) : 1.10f;
            draw(torus, cfg.clothesColor,
                    0f, -1.56f, 0f, ringPulse, ringPulse, ringPulse, 90, 0, 0);
            // a few floating stars/sparkles behind the buddy
            for (int i = 0; i < 7; i++) {
                float ang = t * 0.25f + i * 0.9f;
                float x = (float) Math.cos(ang) * 1.55f;
                float y = 0.55f + (float) Math.sin(t * 0.8 + i * 1.7) * 0.75f;
                float s = 0.045f + 0.02f * (float) Math.sin(t * 2.0 + i);
                draw(sphere, i % 2 == 0 ? 0xFFFFC107 : lighten(cfg.clothesColor, 0.35f),
                        x, y, -0.85f, s, s, s, 0, 0, 0);
            }
        }

        // ---------------------------------------------------------- buddy

        private void drawBuddy(AvatarConfig cfg, float t, int st, float lift,
                               float sway, float headTilt, float armSwing,
                               float mouth, float eyeScaleY) {
            int skin = cfg.skinColor;
            int skinDark = darken(skin, 0.82f);
            int clothes = cfg.clothesColor;
            int clothesDark = darken(clothes, 0.72f);
            int clothesLight = lighten(clothes, 0.45f);
            boolean dressLike = "dress".equals(cfg.clothesStyle)
                    || "saree".equals(cfg.clothesStyle);

            // whole-buddy sway is baked into every part via a root offset:
            // parts are drawn in buddy space, then rotated around Y by
            // drawing with an extra root matrix (see draw()).
            rootSway = sway;
            rootLift = lift;

            // legs + shoes
            float legSwing = st == STATE_HAPPY ? (float) Math.sin(t * 7.0) * 10f : 0f;
            for (int side = -1; side <= 1; side += 2) {
                int legColor = dressLike ? skin : clothesDark;
                drawPivot(cylinder, legColor, side * 0.30f, -0.92f, 0f,
                        side * legSwing, 0, side * 3f,
                        0f, -0.28f, 0f, 0.17f, 0.58f, 0.17f);
                draw(sphere, 0xFF37474F, side * 0.32f, -1.50f, 0.10f,
                        0.20f, 0.11f, 0.30f, 0, 0, 0);
            }

            // body / clothes
            draw(sphere, skin, 0f, -0.42f, 0f, 0.74f, 0.80f, 0.68f, 0, 0, 0);
            if ("dress".equals(cfg.clothesStyle)) {
                draw(cone, clothes, 0f, -0.72f, 0f, 1.02f, 1.45f, 0.92f, 0, 0, 0);
                draw(sphere, clothes, 0f, -0.18f, 0f, 0.66f, 0.55f, 0.60f, 0, 0, 0);
                draw(torus, clothesLight, 0f, -1.38f, 0f, 0.98f, 0.98f, 0.98f, 90, 0, 0);
            } else if ("saree".equals(cfg.clothesStyle)) {
                draw(cone, clothes, 0f, -0.72f, 0f, 0.98f, 1.45f, 0.88f, 0, 0, 0);
                draw(sphere, clothes, 0f, -0.18f, 0f, 0.66f, 0.55f, 0.60f, 0, 0, 0);
                // diagonal sash with a gold edge
                draw(box, clothesLight, 0.02f, -0.45f, 0.62f,
                        0.30f, 1.15f, 0.08f, 0, 0, 38);
                draw(box, 0xFFFFC107, -0.13f, -0.45f, 0.64f,
                        0.07f, 1.15f, 0.08f, 0, 0, 38);
            } else if ("kurta".equals(cfg.clothesStyle)) {
                draw(cylinder, clothes, 0f, -0.58f, 0f, 0.78f, 1.25f, 0.72f, 0, 0, 0);
                draw(sphere, clothes, 0f, -0.05f, 0f, 0.70f, 0.45f, 0.64f, 0, 0, 0);
                draw(torus, clothesLight, 0f, 0.22f, 0f, 0.34f, 0.34f, 0.34f, 90, 0, 0);
                for (int i = 0; i < 3; i++) {
                    draw(sphere, 0xFFFFFFFF, 0f, 0.02f - i * 0.22f, 0.70f,
                            0.045f, 0.045f, 0.045f, 0, 0, 0);
                }
            } else if ("hoodie".equals(cfg.clothesStyle)) {
                draw(sphere, clothes, 0f, -0.45f, 0f, 0.80f, 0.85f, 0.74f, 0, 0, 0);
                draw(torus, clothesDark, 0f, 0.28f, -0.18f, 0.52f, 0.52f, 0.52f, 65, 0, 0);
                draw(box, clothesDark, 0f, -0.82f, 0.66f, 0.55f, 0.32f, 0.10f, 0, 0, 0);
                draw(cylinder, 0xFFFFFFFF, -0.14f, -0.05f, 0.72f,
                        0.035f, 0.34f, 0.035f, 0, 0, 6);
                draw(cylinder, 0xFFFFFFFF, 0.14f, -0.05f, 0.72f,
                        0.035f, 0.34f, 0.035f, 0, 0, -6);
            } else if ("jacket".equals(cfg.clothesStyle)) {
                draw(sphere, clothes, 0f, -0.45f, 0f, 0.80f, 0.85f, 0.74f, 0, 0, 0);
                draw(sphere, 0xFFFFF8E1, 0f, -0.48f, 0.30f, 0.46f, 0.72f, 0.52f, 0, 0, 0);
                draw(box, clothesDark, -0.30f, -0.45f, 0.66f, 0.16f, 0.95f, 0.08f, 0, 0, 8);
                draw(box, clothesDark, 0.30f, -0.45f, 0.66f, 0.16f, 0.95f, 0.08f, 0, 0, -8);
            } else if ("sweater".equals(cfg.clothesStyle)) {
                draw(sphere, clothes, 0f, -0.45f, 0f, 0.80f, 0.85f, 0.74f, 0, 0, 0);
                draw(torus, clothesLight, 0f, -0.35f, 0f, 0.78f, 0.78f, 0.78f, 90, 0, 0);
                draw(torus, clothesLight, 0f, -0.68f, 0f, 0.74f, 0.74f, 0.74f, 90, 0, 0);
                draw(torus, clothesDark, 0f, 0.24f, 0f, 0.36f, 0.36f, 0.36f, 90, 0, 0);
            } else { // tshirt
                draw(sphere, clothes, 0f, -0.45f, 0f, 0.80f, 0.85f, 0.74f, 0, 0, 0);
                draw(sphere, clothesLight, 0f, -0.52f, 0.48f, 0.44f, 0.52f, 0.34f, 0, 0, 0);
                draw(torus, clothesDark, 0f, 0.24f, 0.05f, 0.34f, 0.34f, 0.34f, 90, 0, 0);
            }

            // arms (sleeve + hand), swinging from the shoulder
            for (int side = -1; side <= 1; side += 2) {
                float raise = 24f + armSwing * side;
                if (st == STATE_HAPPY) raise = 130f + (float) Math.sin(t * 10.0 + side) * 18f;
                if (st == STATE_THINKING && side > 0) raise = 62f;
                if (st == STATE_LISTENING) raise = 38f + armSwing * 0.3f;
                drawPivot(cylinder, clothes, side * 0.70f, -0.12f, 0f,
                        0, 0, side * raise,
                        0f, -0.30f, 0f, 0.16f, 0.62f, 0.16f);
                double rad = Math.toRadians(raise);
                float hx = side * 0.70f + side * (float) Math.sin(rad) * 0.62f;
                float hy = -0.12f - (float) Math.cos(rad) * 0.62f;
                draw(sphere, skin, hx, hy, 0.02f, 0.15f, 0.15f, 0.15f, 0, 0, 0);
            }

            drawHead(cfg, t, st, headTilt, mouth, eyeScaleY, skin, skinDark);
            rootSway = 0f;
            rootLift = 0f;
        }

        private void drawHead(AvatarConfig cfg, float t, int st, float headTilt,
                              float mouth, float eyeScaleY, int skin, int skinDark) {
            // head group tilt is approximated by offsetting face parts;
            // the head sphere itself stays centred (it is round).
            float tiltX = headTilt * 0.006f;

            // ears
            float earPulse = st == STATE_LISTENING
                    ? 1f + 0.12f * (float) Math.sin(t * 5.0) : 1f;
            for (int side = -1; side <= 1; side += 2) {
                draw(sphere, skinDark, side * 0.70f, 0.80f, 0f,
                        0.16f * earPulse, 0.20f * earPulse, 0.12f, 0, 0, 0);
            }
            // head
            draw(sphere, skin, 0f, 0.80f, 0f, 0.72f, 0.70f, 0.68f, 0, 0, 0);
            // cheeks + nose
            for (int side = -1; side <= 1; side += 2) {
                draw(sphere, 0xFFFF8FA8, side * 0.42f + tiltX, 0.62f, 0.56f,
                        0.16f, 0.10f, 0.07f, 0, side * 18, 0);
            }
            draw(sphere, skinDark, tiltX, 0.72f, 0.68f, 0.07f, 0.06f, 0.06f, 0, 0, 0);

            // eyes: white + pupil + sparkle; pupils glance around
            float lookX = st == STATE_THINKING ? 0.035f
                    : (float) Math.sin(t * 0.6) * 0.025f;
            float lookY = st == STATE_THINKING ? 0.04f : 0f;
            for (int side = -1; side <= 1; side += 2) {
                float ex = side * 0.26f + tiltX;
                draw(sphere, 0xFFFFFFFF, ex, 0.90f, 0.60f,
                        0.135f, 0.16f * eyeScaleY, 0.09f, 0, 0, 0);
                if (eyeScaleY > 0.5f) {
                    draw(sphere, 0xFF263238, ex + lookX, 0.90f + lookY, 0.68f,
                            0.065f, 0.085f, 0.05f, 0, 0, 0);
                    draw(sphere, 0xFFFFFFFF, ex + lookX + 0.025f, 0.94f + lookY, 0.72f,
                            0.022f, 0.022f, 0.02f, 0, 0, 0);
                }
                // brow
                float browY = st == STATE_THINKING ? 1.14f : 1.10f;
                draw(box, cfg.hairColor, ex, browY, 0.62f,
                        0.20f, 0.04f, 0.04f, 0, 0, side * (st == STATE_THINKING ? -10 : 6));
            }

            // mouth: dark opening that grows with the voice level + tongue
            float mouthH = 0.035f + mouth * 0.13f;
            draw(sphere, 0xFF6D2C2C, tiltX, 0.50f, 0.64f,
                    0.13f + mouth * 0.05f, mouthH, 0.06f, 0, 0, 0);
            if (mouth > 0.35f) {
                draw(sphere, 0xFFFF8FA8, tiltX, 0.50f - mouthH * 0.45f, 0.66f,
                        0.08f, mouthH * 0.45f, 0.05f, 0, 0, 0);
            }

            drawHair(cfg, t);
            drawHat(cfg);
            drawGlasses(cfg, tiltX);
            drawAccessory(cfg, t);
        }

        private void drawHair(AvatarConfig cfg, float t) {
            int hair = cfg.hairColor;
            String style = cfg.hairStyle;
            if ("bald".equals(style)) return;
            // cap of hair over the top/back of the head (face pokes out front)
            draw(sphere, hair, 0f, 0.96f, -0.14f, 0.75f, 0.68f, 0.72f, 0, 0, 0);
            if ("spiky".equals(style)) {
                for (int i = -2; i <= 2; i++) {
                    draw(cone, hair, i * 0.24f, 1.52f - Math.abs(i) * 0.07f, -0.05f,
                            0.17f, 0.52f, 0.17f, -8, 0, -i * 14);
                }
            } else if ("long".equals(style)) {
                draw(sphere, hair, 0f, 0.15f, -0.48f, 0.72f, 1.05f, 0.34f, 0, 0, 0);
                for (int side = -1; side <= 1; side += 2) {
                    draw(cylinder, hair, side * 0.64f, 0.35f, -0.05f,
                            0.17f, 1.05f, 0.17f, 0, 0, side * 5);
                }
            } else if ("bun".equals(style)) {
                draw(sphere, hair, 0f, 1.58f, -0.28f, 0.30f, 0.28f, 0.30f, 0, 0, 0);
                draw(torus, 0xFFF06292, 0f, 1.44f, -0.22f, 0.24f, 0.24f, 0.24f, 55, 0, 0);
            } else if ("curly".equals(style)) {
                for (int i = 0; i < 11; i++) {
                    double ang = i * (Math.PI * 2.0 / 11.0);
                    float x = (float) Math.cos(ang) * 0.52f;
                    float z = (float) Math.sin(ang) * 0.48f - 0.10f;
                    float y = 1.34f + (float) Math.sin(t * 2.0 + i) * 0.015f;
                    if (z > 0.28f) y = 1.44f; // keep the fringe off the eyes
                    draw(sphere, hair, x, y, z, 0.24f, 0.24f, 0.24f, 0, 0, 0);
                }
                draw(sphere, hair, 0f, 1.52f, -0.12f, 0.34f, 0.30f, 0.34f, 0, 0, 0);
            } else if ("ponytail".equals(style)) {
                drawPivot(cylinder, hair, 0.30f, 1.42f, -0.42f,
                        18, 0, -24, 0f, -0.45f, 0f, 0.20f, 0.95f, 0.20f);
                draw(sphere, 0xFFF06292, 0.30f, 1.46f, -0.40f,
                        0.13f, 0.11f, 0.13f, 0, 0, 0);
            }
            // "short" is just the cap above
        }

        private void drawHat(AvatarConfig cfg) {
            String hat = cfg.hat;
            if ("none".equals(hat)) return;
            int accent = cfg.clothesColor;
            if ("cap".equals(hat)) {
                draw(sphere, accent, 0f, 1.34f, -0.06f, 0.68f, 0.42f, 0.66f, 0, 0, 0);
                draw(cylinder, darken(accent, 0.8f), 0f, 1.28f, 0.62f,
                        0.52f, 0.05f, 0.42f, 8, 0, 0);
                draw(sphere, 0xFFFFFFFF, 0f, 1.74f, -0.06f, 0.09f, 0.07f, 0.09f, 0, 0, 0);
            } else if ("sunhat".equals(hat)) {
                draw(cylinder, 0xFFF3E0B5, 0f, 1.34f, 0f, 1.05f, 0.05f, 1.05f, 0, 0, 0);
                draw(sphere, 0xFFF3E0B5, 0f, 1.42f, 0f, 0.56f, 0.40f, 0.56f, 0, 0, 0);
                draw(torus, accent, 0f, 1.38f, 0f, 0.56f, 0.56f, 0.56f, 90, 0, 0);
            } else if ("beanie".equals(hat)) {
                draw(sphere, accent, 0f, 1.30f, -0.04f, 0.72f, 0.50f, 0.70f, 0, 0, 0);
                draw(cylinder, darken(accent, 0.78f), 0f, 1.18f, -0.02f,
                        0.73f, 0.20f, 0.71f, 0, 0, 0);
                draw(sphere, 0xFFFFFFFF, 0f, 1.80f, -0.04f, 0.15f, 0.15f, 0.15f, 0, 0, 0);
            } else if ("party".equals(hat)) {
                draw(cone, 0xFFF06292, 0.12f, 1.78f, -0.05f, 0.44f, 0.85f, 0.44f, 0, 0, -10);
                draw(torus, 0xFFFFC107, 0.05f, 1.42f, -0.05f, 0.40f, 0.40f, 0.40f, 90, 0, -10);
                draw(sphere, 0xFFFFC107, 0.20f, 2.20f, -0.05f, 0.12f, 0.12f, 0.12f, 0, 0, 0);
            } else if ("crown".equals(hat)) {
                draw(cylinder, 0xFFFFC107, 0f, 1.46f, -0.02f, 0.54f, 0.30f, 0.54f, 0, 0, 0);
                for (int i = 0; i < 6; i++) {
                    double ang = i * Math.PI / 3.0;
                    float x = (float) Math.cos(ang) * 0.48f;
                    float z = (float) Math.sin(ang) * 0.48f - 0.02f;
                    draw(cone, 0xFFFFC107, x, 1.72f, z, 0.13f, 0.30f, 0.13f, 0, 0, 0);
                }
                draw(sphere, 0xFFE53935, 0f, 1.46f, 0.53f, 0.09f, 0.11f, 0.05f, 0, 0, 0);
            }
        }

        private void drawGlasses(AvatarConfig cfg, float tiltX) {
            String g = cfg.glasses;
            if ("none".equals(g)) return;
            if ("sunglasses".equals(g)) {
                for (int side = -1; side <= 1; side += 2) {
                    draw(sphere, 0xFF263238, side * 0.26f + tiltX, 0.90f, 0.66f,
                            0.21f, 0.16f, 0.07f, 0, 0, 0);
                    draw(cylinder, 0xFF263238, side * 0.47f + tiltX, 0.94f, 0.32f,
                            0.03f, 0.70f, 0.03f, 90, 0, 0);
                }
                draw(box, 0xFF263238, tiltX, 0.94f, 0.68f, 0.20f, 0.05f, 0.05f, 0, 0, 0);
                return;
            }
            int frame = "star".equals(g) ? 0xFFFFC107 : 0xFF37474F;
            for (int side = -1; side <= 1; side += 2) {
                float ex = side * 0.26f + tiltX;
                if ("square".equals(g)) {
                    float w = 0.20f, h = 0.17f, th = 0.035f;
                    draw(box, frame, ex, 0.90f + h, 0.68f, w * 2, th, th, 0, 0, 0);
                    draw(box, frame, ex, 0.90f - h, 0.68f, w * 2, th, th, 0, 0, 0);
                    draw(box, frame, ex - w, 0.90f, 0.68f, th, h * 2, th, 0, 0, 0);
                    draw(box, frame, ex + w, 0.90f, 0.68f, th, h * 2, th, 0, 0, 0);
                } else { // round / star
                    draw(torus, frame, ex, 0.90f, 0.68f, 0.20f, 0.20f, 0.20f, 0, 0, 0);
                    if ("star".equals(g)) {
                        for (int i = 0; i < 4; i++) {
                            double ang = i * Math.PI / 2.0 + Math.PI / 4.0;
                            draw(sphere, frame,
                                    ex + (float) Math.cos(ang) * 0.22f,
                                    0.90f + (float) Math.sin(ang) * 0.22f, 0.68f,
                                    0.045f, 0.045f, 0.045f, 0, 0, 0);
                        }
                    }
                }
                draw(cylinder, frame, side * 0.47f + tiltX, 0.96f, 0.32f,
                        0.028f, 0.70f, 0.028f, 90, 0, 0);
            }
            draw(box, frame, tiltX, 0.96f, 0.68f, 0.18f, 0.04f, 0.04f, 0, 0, 0);
        }

        private void drawAccessory(AvatarConfig cfg, float t) {
            String a = cfg.accessory;
            if ("none".equals(a)) return;
            if ("bow".equals(a)) {
                float bx = 0.48f, by = 1.42f, bz = 0.34f;
                draw(cone, 0xFFF06292, bx - 0.17f, by, bz, 0.16f, 0.36f, 0.10f, 0, 0, 100);
                draw(cone, 0xFFF06292, bx + 0.17f, by, bz, 0.16f, 0.36f, 0.10f, 0, 0, -100);
                draw(sphere, 0xFFD81B60, bx, by, bz + 0.03f, 0.09f, 0.09f, 0.09f, 0, 0, 0);
            } else if ("flower".equals(a)) {
                float fx = 0.52f, fy = 1.36f, fz = 0.40f;
                for (int i = 0; i < 5; i++) {
                    double ang = i * Math.PI * 2.0 / 5.0;
                    draw(sphere, 0xFFF48FB1,
                            fx + (float) Math.cos(ang) * 0.13f,
                            fy + (float) Math.sin(ang) * 0.13f, fz,
                            0.10f, 0.10f, 0.06f, 0, 0, 0);
                }
                draw(sphere, 0xFFFFC107, fx, fy, fz + 0.04f, 0.08f, 0.08f, 0.06f, 0, 0, 0);
            } else if ("starclip".equals(a)) {
                draw(box, 0xFFFFC107, -0.50f, 1.34f, 0.42f, 0.26f, 0.09f, 0.06f, 0, 0, 45);
                draw(box, 0xFFFFC107, -0.50f, 1.34f, 0.42f, 0.09f, 0.26f, 0.06f, 0, 0, 45);
                draw(sphere, 0xFFFFF8E1, -0.50f, 1.34f, 0.47f, 0.05f, 0.05f, 0.05f, 0, 0, 0);
            } else if ("earmuffs".equals(a)) {
                int col = cfg.clothesColor;
                draw(torus, col, 0f, 0.86f, 0f, 0.78f, 0.78f, 0.78f, 0, 0, 0);
                for (int side = -1; side <= 1; side += 2) {
                    draw(sphere, col, side * 0.74f, 0.82f, 0f,
                            0.16f, 0.24f, 0.24f, 0, 0, 0);
                    draw(sphere, lighten(col, 0.4f), side * 0.82f, 0.82f, 0f,
                            0.08f, 0.16f, 0.16f, 0, 0, 0);
                }
            }
        }

        // ------------------------------------------------------ draw helpers

        private float rootSway = 0f;
        private float rootLift = 0f;

        private void draw(Mesh mesh, int color, float x, float y, float z,
                          float sx, float sy, float sz, float rx, float ry, float rz) {
            drawPivot(mesh, color, x, y, z, rx, ry, rz, 0f, 0f, 0f, sx, sy, sz);
        }

        private void drawPivot(Mesh mesh, int color, float px, float py, float pz,
                               float rx, float ry, float rz,
                               float ox, float oy, float oz,
                               float sx, float sy, float sz) {
            Matrix.setIdentityM(model, 0);
            if (rootLift != 0f || rootSway != 0f) {
                Matrix.translateM(model, 0, 0f, rootLift, 0f);
                Matrix.rotateM(model, 0, rootSway, 0f, 1f, 0f);
            }
            Matrix.translateM(model, 0, px, py, pz);
            if (rz != 0f) Matrix.rotateM(model, 0, rz, 0f, 0f, 1f);
            if (ry != 0f) Matrix.rotateM(model, 0, ry, 0f, 1f, 0f);
            if (rx != 0f) Matrix.rotateM(model, 0, rx, 1f, 0f, 0f);
            if (ox != 0f || oy != 0f || oz != 0f) {
                Matrix.translateM(model, 0, ox, oy, oz);
            }
            Matrix.scaleM(model, 0, sx, sy, sz);
            Matrix.multiplyMM(mvp, 0, vp, 0, model, 0);

            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0);
            GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0);
            GLES20.glUniform4f(uColor, Color.red(color) / 255f,
                    Color.green(color) / 255f, Color.blue(color) / 255f,
                    Color.alpha(color) / 255f);
            mesh.positions.position(0);
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, mesh.positions);
            GLES20.glEnableVertexAttribArray(aPos);
            mesh.normals.position(0);
            GLES20.glVertexAttribPointer(aNorm, 3, GLES20.GL_FLOAT, false, 0, mesh.normals);
            GLES20.glEnableVertexAttribArray(aNorm);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount);
            GLES20.glDisableVertexAttribArray(aPos);
            GLES20.glDisableVertexAttribArray(aNorm);
        }

        // ---------------------------------------------------------- meshes
        // All primitives are unit-sized, centred on the origin:
        // sphere/cylinder/cone/box span -1..1 on X/Z (sphere -1..1 on Y,
        // cylinder/cone/box -0.5..0.5 on Y), torus outer radius 1.

        private Mesh buildMesh(List<Float> pos, List<Float> norm) {
            Mesh m = new Mesh();
            m.vertexCount = pos.size() / 3;
            m.positions = toBuffer(pos);
            m.normals = toBuffer(norm);
            return m;
        }

        private FloatBuffer toBuffer(List<Float> values) {
            ByteBuffer bb = ByteBuffer.allocateDirect(values.size() * 4);
            bb.order(ByteOrder.nativeOrder());
            FloatBuffer fb = bb.asFloatBuffer();
            for (Float v : values) fb.put(v);
            fb.position(0);
            return fb;
        }

        private void tri(List<Float> pos, List<Float> norm,
                         float[] a, float[] b, float[] c,
                         float[] na, float[] nb, float[] nc) {
            pos.add(a[0]); pos.add(a[1]); pos.add(a[2]);
            pos.add(b[0]); pos.add(b[1]); pos.add(b[2]);
            pos.add(c[0]); pos.add(c[1]); pos.add(c[2]);
            norm.add(na[0]); norm.add(na[1]); norm.add(na[2]);
            norm.add(nb[0]); norm.add(nb[1]); norm.add(nb[2]);
            norm.add(nc[0]); norm.add(nc[1]); norm.add(nc[2]);
        }

        private Mesh makeSphere(int lonSegs, int latSegs) {
            List<Float> pos = new ArrayList<>();
            List<Float> norm = new ArrayList<>();
            for (int lat = 0; lat < latSegs; lat++) {
                double th1 = Math.PI * lat / latSegs;
                double th2 = Math.PI * (lat + 1) / latSegs;
                for (int lon = 0; lon < lonSegs; lon++) {
                    double ph1 = Math.PI * 2.0 * lon / lonSegs;
                    double ph2 = Math.PI * 2.0 * (lon + 1) / lonSegs;
                    float[] a = spherePoint(th1, ph1);
                    float[] b = spherePoint(th2, ph1);
                    float[] c = spherePoint(th2, ph2);
                    float[] d = spherePoint(th1, ph2);
                    tri(pos, norm, a, b, c, a, b, c);
                    tri(pos, norm, a, c, d, a, c, d);
                }
            }
            return buildMesh(pos, norm);
        }

        private float[] spherePoint(double theta, double phi) {
            return new float[]{
                    (float) (Math.sin(theta) * Math.cos(phi)),
                    (float) Math.cos(theta),
                    (float) (Math.sin(theta) * Math.sin(phi))};
        }

        private Mesh makeCylinder(int segs) {
            List<Float> pos = new ArrayList<>();
            List<Float> norm = new ArrayList<>();
            for (int i = 0; i < segs; i++) {
                double a1 = Math.PI * 2.0 * i / segs;
                double a2 = Math.PI * 2.0 * (i + 1) / segs;
                float x1 = (float) Math.cos(a1), z1 = (float) Math.sin(a1);
                float x2 = (float) Math.cos(a2), z2 = (float) Math.sin(a2);
                float[] n1 = {x1, 0f, z1};
                float[] n2 = {x2, 0f, z2};
                // side
                tri(pos, norm,
                        new float[]{x1, -0.5f, z1}, new float[]{x1, 0.5f, z1},
                        new float[]{x2, 0.5f, z2}, n1, n1, n2);
                tri(pos, norm,
                        new float[]{x1, -0.5f, z1}, new float[]{x2, 0.5f, z2},
                        new float[]{x2, -0.5f, z2}, n1, n2, n2);
                // caps
                float[] up = {0f, 1f, 0f};
                float[] down = {0f, -1f, 0f};
                tri(pos, norm,
                        new float[]{0f, 0.5f, 0f}, new float[]{x2, 0.5f, z2},
                        new float[]{x1, 0.5f, z1}, up, up, up);
                tri(pos, norm,
                        new float[]{0f, -0.5f, 0f}, new float[]{x1, -0.5f, z1},
                        new float[]{x2, -0.5f, z2}, down, down, down);
            }
            return buildMesh(pos, norm);
        }

        private Mesh makeCone(int segs) {
            List<Float> pos = new ArrayList<>();
            List<Float> norm = new ArrayList<>();
            for (int i = 0; i < segs; i++) {
                double a1 = Math.PI * 2.0 * i / segs;
                double a2 = Math.PI * 2.0 * (i + 1) / segs;
                float x1 = (float) Math.cos(a1), z1 = (float) Math.sin(a1);
                float x2 = (float) Math.cos(a2), z2 = (float) Math.sin(a2);
                float[] apex = {0f, 0.5f, 0f};
                float[] n1 = norm3(x1, 0.6f, z1);
                float[] n2 = norm3(x2, 0.6f, z2);
                float[] na = norm3((x1 + x2) / 2f, 0.6f, (z1 + z2) / 2f);
                tri(pos, norm,
                        new float[]{x1, -0.5f, z1}, apex,
                        new float[]{x2, -0.5f, z2}, n1, na, n2);
                float[] down = {0f, -1f, 0f};
                tri(pos, norm,
                        new float[]{0f, -0.5f, 0f}, new float[]{x1, -0.5f, z1},
                        new float[]{x2, -0.5f, z2}, down, down, down);
            }
            return buildMesh(pos, norm);
        }

        private Mesh makeBox() {
            // unit box, -0.5..0.5 on every axis
            float[][] faces = {
                    {0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
            List<Float> pos = new ArrayList<>();
            List<Float> norm = new ArrayList<>();
            for (float[] n : faces) {
                float[] u = Math.abs(n[1]) > 0.5f
                        ? new float[]{1, 0, 0} : new float[]{0, 1, 0};
                float[] v = cross(n, u);
                float[] c = {n[0] * 0.5f, n[1] * 0.5f, n[2] * 0.5f};
                float[] p1 = add(add(c, scale(u, -0.5f)), scale(v, -0.5f));
                float[] p2 = add(add(c, scale(u, 0.5f)), scale(v, -0.5f));
                float[] p3 = add(add(c, scale(u, 0.5f)), scale(v, 0.5f));
                float[] p4 = add(add(c, scale(u, -0.5f)), scale(v, 0.5f));
                tri(pos, norm, p1, p2, p3, n, n, n);
                tri(pos, norm, p1, p3, p4, n, n, n);
            }
            return buildMesh(pos, norm);
        }

        private Mesh makeTorus(int majorSegs, int minorSegs) {
            // ring in the XY plane, outer radius 1 (major 0.88, minor 0.12)
            float major = 0.88f, minor = 0.12f;
            List<Float> pos = new ArrayList<>();
            List<Float> norm = new ArrayList<>();
            for (int i = 0; i < majorSegs; i++) {
                double a1 = Math.PI * 2.0 * i / majorSegs;
                double a2 = Math.PI * 2.0 * (i + 1) / majorSegs;
                for (int j = 0; j < minorSegs; j++) {
                    double b1 = Math.PI * 2.0 * j / minorSegs;
                    double b2 = Math.PI * 2.0 * (j + 1) / minorSegs;
                    float[][] p = new float[4][];
                    float[][] n = new float[4][];
                    double[][] ab = {{a1, b1}, {a2, b1}, {a2, b2}, {a1, b2}};
                    for (int k = 0; k < 4; k++) {
                        double a = ab[k][0], b = ab[k][1];
                        float cx = (float) (Math.cos(a) * major);
                        float cy = (float) (Math.sin(a) * major);
                        float nx = (float) (Math.cos(a) * Math.cos(b));
                        float ny = (float) (Math.sin(a) * Math.cos(b));
                        float nz = (float) Math.sin(b);
                        p[k] = new float[]{cx + nx * minor, cy + ny * minor, nz * minor};
                        n[k] = new float[]{nx, ny, nz};
                    }
                    tri(pos, norm, p[0], p[1], p[2], n[0], n[1], n[2]);
                    tri(pos, norm, p[0], p[2], p[3], n[0], n[2], n[3]);
                }
            }
            return buildMesh(pos, norm);
        }

        private float[] norm3(float x, float y, float z) {
            float len = (float) Math.sqrt(x * x + y * y + z * z);
            if (len == 0f) return new float[]{0f, 1f, 0f};
            return new float[]{x / len, y / len, z / len};
        }

        private float[] cross(float[] a, float[] b) {
            return new float[]{
                    a[1] * b[2] - a[2] * b[1],
                    a[2] * b[0] - a[0] * b[2],
                    a[0] * b[1] - a[1] * b[0]};
        }

        private float[] add(float[] a, float[] b) {
            return new float[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
        }

        private float[] scale(float[] a, float s) {
            return new float[]{a[0] * s, a[1] * s, a[2] * s};
        }

        // ---------------------------------------------------------- shaders

        private int buildProgram() {
            String vertex =
                    "attribute vec3 aPos;\n"
                            + "attribute vec3 aNorm;\n"
                            + "uniform mat4 uMVP;\n"
                            + "uniform mat4 uModel;\n"
                            + "varying vec3 vNorm;\n"
                            + "void main() {\n"
                            + "  vNorm = normalize(mat3(uModel) * aNorm);\n"
                            + "  gl_Position = uMVP * vec4(aPos, 1.0);\n"
                            + "}\n";
            String fragment =
                    "precision mediump float;\n"
                            + "uniform vec4 uColor;\n"
                            + "varying vec3 vNorm;\n"
                            + "void main() {\n"
                            + "  vec3 n = normalize(vNorm);\n"
                            + "  vec3 lightDir = normalize(vec3(-0.45, 0.85, 0.65));\n"
                            + "  float diff = max(dot(n, lightDir), 0.0);\n"
                            + "  vec3 viewDir = vec3(0.0, 0.0, 1.0);\n"
                            + "  vec3 halfDir = normalize(lightDir + viewDir);\n"
                            + "  float spec = pow(max(dot(n, halfDir), 0.0), 36.0) * 0.22;\n"
                            + "  float rim = pow(1.0 - abs(n.z), 3.0) * 0.10;\n"
                            + "  vec3 col = uColor.rgb * (0.48 + 0.58 * diff) + spec + rim;\n"
                            + "  gl_FragColor = vec4(col, uColor.a);\n"
                            + "}\n";
            int vs = compile(GLES20.GL_VERTEX_SHADER, vertex);
            int fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment);
            int prog = GLES20.glCreateProgram();
            GLES20.glAttachShader(prog, vs);
            GLES20.glAttachShader(prog, fs);
            GLES20.glLinkProgram(prog);
            return prog;
        }

        private int compile(int type, String source) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, source);
            GLES20.glCompileShader(shader);
            return shader;
        }
    }

    // -------------------------------------------------------- colour utils

    static int darken(int color, float factor) {
        return Color.argb(Color.alpha(color),
                clamp((int) (Color.red(color) * factor)),
                clamp((int) (Color.green(color) * factor)),
                clamp((int) (Color.blue(color) * factor)));
    }

    static int lighten(int color, float amount) {
        return Color.argb(Color.alpha(color),
                clamp((int) (Color.red(color) + (255 - Color.red(color)) * amount)),
                clamp((int) (Color.green(color) + (255 - Color.green(color)) * amount)),
                clamp((int) (Color.blue(color) + (255 - Color.blue(color)) * amount)));
    }

    static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
