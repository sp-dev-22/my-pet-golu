package com.spdev.mypetgolu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * The Jarvis-type animated logo (v0.11.0, replacing the 3D avatar).
 *
 * Placement contract: the caller puts this view in a strip at the
 * very top of the screen, up to 10% of the screen height tall (see
 * {@link #stripHeightPx(Context)}) and full width. The logo itself is
 * drawn exactly centred in the strip; the waveform (the "wave" style,
 * and listening/speaking in every style) spans the full width of the
 * strip behind it. The background is transparent - the caller owns
 * the strip background, so day/night is expressed as glow strength
 * (stronger at night) rather than a painted backdrop.
 *
 * Five Canvas styles (LogoConfig.style): Arc Reactor, Orbit Rings,
 * Waveform Orb, Particle Sphere, Minimal Dot. Four states:
 * {@link #STATE_IDLE}, {@link #STATE_LISTENING},
 * {@link #STATE_THINKING}, {@link #STATE_SPEAKING}; voice amplitude
 * arrives via {@link #setLevel(float)}.
 *
 * Battery (Android 12 Go friendly): no dependencies, no allocations
 * in onDraw, no shadow layers / gradients - glow is layered
 * translucent circles. The frame loop is postInvalidateDelayed(33)
 * and only runs while animation is on, the logo is shown, the view
 * is visible + attached + window-visible, and the host has not
 * paused it via {@link #onPause()}. With animation off exactly one
 * static frame is drawn.
 *
 * Host lifecycle: call {@link #onResume()} / {@link #onPause()} from
 * the Activity's onResume/onPause, and {@link #refreshFromPrefs()}
 * after Settings or a chat edit changes the logo.
 */
public class JarvisLogoView extends View {

    public static final int STATE_IDLE = 0;
    public static final int STATE_LISTENING = 1;
    public static final int STATE_THINKING = 2;
    public static final int STATE_SPEAKING = 3;

    private static final long FRAME_MS = 33L;

    // Orbit Rings geometry (static, so onDraw allocates nothing).
    private static final float[] ORBIT_TILTS = {-22f, 34f, 78f};
    private static final float[] ORBIT_SPEEDS = {1.0f, -1.5f, 2.1f};

    // Particle Sphere points: a fixed Fibonacci sphere, computed once.
    private static final int PARTICLE_COUNT = 48;
    private static final float[] PX = new float[PARTICLE_COUNT];
    private static final float[] PY = new float[PARTICLE_COUNT];
    private static final float[] PZ = new float[PARTICLE_COUNT];

    static {
        double golden = Math.PI * (3.0 - Math.sqrt(5.0));
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            double y = 1.0 - (i / (double) (PARTICLE_COUNT - 1)) * 2.0;
            double r = Math.sqrt(Math.max(0.0, 1.0 - y * y));
            double theta = golden * i;
            PX[i] = (float) (Math.cos(theta) * r);
            PY[i] = (float) y;
            PZ[i] = (float) (Math.sin(theta) * r);
        }
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private final Path wavePath = new Path();

    private LogoConfig cfg;
    private boolean night;
    private int state = STATE_IDLE;
    private float levelTarget = 0f;
    private float level = 0f; // smoothed amplitude actually drawn

    private boolean resumed = true; // until the host first pauses us
    private boolean windowVisible = true;
    private long nextFrameAt = 0L; // de-duplicates the delayed loop
    private long lastDrawAt = 0L;
    private float rotDeg = -90f;   // accumulated rotation (no jumps)
    private float wavePhase = 0f;  // accumulated wave phase, radians
    private float pulsePhase = 0f; // accumulated breathing phase, radians

    public JarvisLogoView(Context context) {
        super(context);
        init(context);
    }

    public JarvisLogoView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        refreshFromPrefs();
    }

    /**
     * Strip height for the top logo strip: exactly 10% of the
     * display height, as the user asked ("up to 10%").
     */
    public static int stripHeightPx(Context c) {
        if (c == null) return 0;
        int h = c.getResources().getDisplayMetrics().heightPixels;
        return Math.max(1, Math.round(h * 0.10f));
    }

    // ------------------------------------------------------------- control

    /** Reloads colour/style/theme/on-off from prefs and redraws. */
    public void refreshFromPrefs() {
        cfg = LogoConfig.load(getContext());
        night = cfg.isNight(getContext());
        setContentDescription(cfg.name + " logo");
        invalidate();
    }

    /** The config currently being drawn (never null). */
    public LogoConfig getConfig() {
        return cfg;
    }

    /**
     * Draws a supplied config instead of the saved one (Settings
     * preview). The next refreshFromPrefs() returns to the saved one.
     */
    public void setConfig(LogoConfig config) {
        if (config == null) {
            refreshFromPrefs();
            return;
        }
        cfg = config;
        night = cfg.isNight(getContext());
        setContentDescription(cfg.name + " logo");
        invalidate();
    }

    /** One of STATE_IDLE / LISTENING / THINKING / SPEAKING. */
    public void setState(int newState) {
        if (newState < STATE_IDLE) newState = STATE_IDLE;
        if (newState > STATE_SPEAKING) newState = STATE_SPEAKING;
        if (newState == state) return;
        state = newState;
        invalidate();
    }

    public int getState() {
        return state;
    }

    /**
     * Voice amplitude 0..1 (listening input / speaking output).
     * Smoothed in onDraw; the running frame loop picks it up, so
     * this never invalidates by itself.
     */
    public void setLevel(float amplitude) {
        if (amplitude < 0f) amplitude = 0f;
        if (amplitude > 1f) amplitude = 1f;
        levelTarget = amplitude;
    }

    public float getLevel() {
        return levelTarget;
    }

    /** Host resumed: allow the frame loop again. */
    public void onResume() {
        resumed = true;
        lastDrawAt = 0L; // no time jump after a pause
        nextFrameAt = 0L; // the pre-pause delayed frame may be spent
        invalidate();
    }

    /** Host paused / off-screen: stop the frame loop (battery). */
    public void onPause() {
        resumed = false;
        // One already-delayed invalidate may still fire; onDraw then
        // sees resumed == false and does not reschedule.
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        windowVisible = visibility == VISIBLE;
        if (windowVisible) {
            lastDrawAt = 0L;
            nextFrameAt = 0L;
            invalidate();
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            lastDrawAt = 0L;
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        lastDrawAt = 0L;
        nextFrameAt = 0L;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = resolveSize(getSuggestedMinimumWidth(), widthMeasureSpec);
        int h = resolveSize(stripHeightPx(getContext()), heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    private boolean shouldAnimate() {
        return cfg != null && cfg.animationOn && cfg.logoOn
                && resumed && windowVisible
                && getVisibility() == VISIBLE && isAttachedToWindow();
    }

    // --------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = SystemClock.uptimeMillis();
        if (cfg == null || !cfg.logoOn) return; // caller may also GONE us

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        boolean animating = shouldAnimate();
        float dt = 0f;
        if (animating) {
            dt = lastDrawAt == 0L ? FRAME_MS / 1000f
                    : Math.min(0.10f, (now - lastDrawAt) / 1000f);
            advance(dt);
        }
        lastDrawAt = now;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float baseR = Math.min(h, w) * 0.42f;
        float pulse = 1f + 0.03f * (float) Math.sin(pulsePhase)
                + level * (state == STATE_SPEAKING
                        || state == STATE_LISTENING ? 0.10f : 0.04f);
        float r = baseR * pulse;

        // Full-width waves behind the logo: always in the wave style,
        // plus while listening/speaking in every style.
        if ("wave".equals(cfg.style)
                || state == STATE_LISTENING || state == STATE_SPEAKING) {
            drawWaves(canvas, w, cy, h);
        }

        drawGlow(canvas, cx, cy, r);

        if ("orbit".equals(cfg.style)) {
            drawOrbit(canvas, cx, cy, r);
        } else if ("wave".equals(cfg.style)) {
            drawWaveOrb(canvas, cx, cy, r);
        } else if ("particle".equals(cfg.style)) {
            drawParticle(canvas, cx, cy, r);
        } else if ("dot".equals(cfg.style)) {
            drawDot(canvas, cx, cy, r);
        } else {
            drawArc(canvas, cx, cy, r); // "arc" and any fallback
        }

        drawStateOverlay(canvas, cx, cy, r);

        if (animating && now >= nextFrameAt) {
            nextFrameAt = now + FRAME_MS;
            postInvalidateDelayed(FRAME_MS);
        }
    }

    /** Advances rotation / wave / pulse / level by dt seconds. */
    private void advance(float dt) {
        float rotSpeed;
        float waveSpeed;
        float pulseSpeed;
        switch (state) {
            case STATE_LISTENING:
                rotSpeed = 34f;
                waveSpeed = 7.0f;
                pulseSpeed = 4.2f;
                break;
            case STATE_THINKING:
                rotSpeed = 105f;
                waveSpeed = 3.0f;
                pulseSpeed = 5.5f;
                break;
            case STATE_SPEAKING:
                rotSpeed = 52f;
                waveSpeed = 9.0f;
                pulseSpeed = 6.0f;
                break;
            case STATE_IDLE:
            default:
                rotSpeed = 14f;
                waveSpeed = 2.2f;
                pulseSpeed = 1.7f;
                break;
        }
        rotDeg = (rotDeg + rotSpeed * dt) % 360f;
        wavePhase += waveSpeed * dt;
        pulsePhase += pulseSpeed * dt;
        // Smooth the amplitude so the logo breathes, not jitters.
        level += (levelTarget - level) * Math.min(1f, dt * 14f);
        if (state == STATE_IDLE || state == STATE_THINKING) {
            level *= Math.max(0f, 1f - dt * 2.5f); // settle back down
        }
    }

    // --------------------------------------------------------- colour helpers

    private int withAlpha(int argb, int alpha) {
        if (alpha < 0) alpha = 0;
        if (alpha > 255) alpha = 255;
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    /** Blends a colour toward white by f (0..1) for the bright core. */
    private int lighten(int argb, float f) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        r += (int) ((255 - r) * f);
        g += (int) ((255 - g) * f);
        b += (int) ((255 - b) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private int coreColor() {
        return lighten(cfg.color, night ? 0.55f : 0.35f);
    }

    /** Layered translucent circles - cheap glow, stronger at night. */
    private void drawGlow(Canvas canvas, float cx, float cy, float r) {
        int base = night ? 46 : 22;
        fill.setColor(withAlpha(cfg.color, base));
        canvas.drawCircle(cx, cy, r * 1.28f, fill);
        fill.setColor(withAlpha(cfg.color, base + (night ? 34 : 18)));
        canvas.drawCircle(cx, cy, r * 1.08f, fill);
    }

    private void drawCore(Canvas canvas, float cx, float cy, float r) {
        fill.setColor(withAlpha(cfg.color, night ? 235 : 215));
        canvas.drawCircle(cx, cy, r, fill);
        fill.setColor(coreColor());
        canvas.drawCircle(cx, cy, r * 0.62f, fill);
        fill.setColor(0xFFFFFFFF);
        canvas.drawCircle(cx - r * 0.18f, cy - r * 0.20f, r * 0.20f, fill);
    }

    private void ring(Canvas canvas, float cx, float cy, float r,
                      float width, int alpha) {
        stroke.setStrokeWidth(Math.max(1f, width));
        stroke.setColor(withAlpha(cfg.color, alpha));
        canvas.drawCircle(cx, cy, r, stroke);
    }

    private void arc(Canvas canvas, float cx, float cy, float r,
                     float startDeg, float sweepDeg, float width, int alpha) {
        arcRect.set(cx - r, cy - r, cx + r, cy + r);
        stroke.setStrokeWidth(Math.max(1f, width));
        stroke.setColor(withAlpha(cfg.color, alpha));
        canvas.drawArc(arcRect, startDeg, sweepDeg, false, stroke);
    }

    // ------------------------------------------------------------ full waves

    /**
     * Sine waves spanning the FULL width of the strip, tapering at
     * the edges so they meet the strip ends at the centre line.
     * Amplitude follows state + voice level.
     */
    private void drawWaves(Canvas canvas, int w, float cy, int h) {
        float ampBase;
        if (state == STATE_SPEAKING || state == STATE_LISTENING) {
            ampBase = 0.10f + level * 0.30f;
        } else if (state == STATE_THINKING) {
            ampBase = 0.10f;
        } else {
            ampBase = 0.13f; // wave style at idle: gentle swell
        }
        float amp = h * ampBase;
        float step = Math.max(4f, w / 72f);
        int layers = night ? 3 : 2;
        for (int layer = 0; layer < layers; layer++) {
            float layerAmp = amp * (1f - layer * 0.32f);
            float phase = wavePhase * (1f + layer * 0.35f) + layer * 1.7f;
            float freq = (float) (Math.PI * 2.0 * (2.2 + layer * 0.9) / w);
            wavePath.reset();
            for (float x = 0f; x <= w; x += step) {
                float envelope = (float) Math.pow(
                        Math.sin(Math.PI * x / w), 0.65);
                float y = cy + (float) Math.sin(x * freq + phase)
                        * layerAmp * envelope;
                if (x == 0f) {
                    wavePath.moveTo(x, y);
                } else {
                    wavePath.lineTo(x, y);
                }
            }
            wavePath.lineTo(w, cy);
            stroke.setStrokeWidth(Math.max(1.5f, h * 0.022f)
                    * (layer == 0 ? 1.25f : 0.8f));
            stroke.setColor(withAlpha(cfg.color,
                    (night ? 150 : 105) - layer * 42));
            canvas.drawPath(wavePath, stroke);
        }
    }

    // ---------------------------------------------------------------- styles

    /** Arc Reactor: segmented outer arcs, counter-rotating inner
     *  segments, a ring of reactor blocks and a bright core. */
    private void drawArc(Canvas canvas, float cx, float cy, float r) {
        float unit = Math.max(1f, r * 0.055f);
        ring(canvas, cx, cy, r, unit * 0.8f, night ? 120 : 90);
        for (int i = 0; i < 3; i++) {
            arc(canvas, cx, cy, r * 0.94f, rotDeg + i * 120f, 78f,
                    unit * 1.7f, 235);
        }
        for (int i = 0; i < 6; i++) {
            arc(canvas, cx, cy, r * 0.76f, -rotDeg * 1.4f + i * 60f, 34f,
                    unit * 1.2f, night ? 200 : 165);
        }
        // Reactor blocks around the core.
        for (int i = 0; i < 10; i++) {
            arc(canvas, cx, cy, r * 0.55f, rotDeg * 0.5f + i * 36f, 20f,
                    unit * 2.6f, 225);
        }
        drawCore(canvas, cx, cy, r * 0.34f);
    }

    /** Orbit Rings: tilted elliptical orbits with travelling electrons. */
    private void drawOrbit(Canvas canvas, float cx, float cy, float r) {
        float unit = Math.max(1f, r * 0.05f);
        drawCore(canvas, cx, cy, r * 0.30f);
        for (int i = 0; i < 3; i++) {
            float rx = r * (0.98f - i * 0.10f);
            float ry = rx * 0.42f;
            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(ORBIT_TILTS[i]);
            arcRect.set(-rx, -ry, rx, ry);
            stroke.setStrokeWidth(unit * (i == 0 ? 1.3f : 1.0f));
            stroke.setColor(withAlpha(cfg.color, night ? 185 : 145));
            canvas.drawOval(arcRect, stroke);
            double a = Math.toRadians(rotDeg * ORBIT_SPEEDS[i] + i * 130f);
            float ex = (float) (Math.cos(a) * rx);
            float ey = (float) (Math.sin(a) * ry);
            float er = r * (0.085f + level * 0.05f);
            fill.setColor(withAlpha(cfg.color, 90));
            canvas.drawCircle(ex, ey, er * 1.9f, fill);
            fill.setColor(coreColor());
            canvas.drawCircle(ex, ey, er, fill);
            canvas.restore();
        }
    }

    /** Waveform Orb: core ringed by radial bars that dance with level. */
    private void drawWaveOrb(Canvas canvas, float cx, float cy, float r) {
        float unit = Math.max(1f, r * 0.05f);
        ring(canvas, cx, cy, r * 0.98f, unit * 0.8f, night ? 110 : 80);
        int bars = 36;
        float inner = r * 0.46f;
        for (int i = 0; i < bars; i++) {
            double a = Math.toRadians(i * 360.0 / bars + rotDeg * 0.35f);
            float wave = 0.5f + 0.5f * (float) Math.sin(
                    wavePhase * 1.6f + i * 0.85f);
            float len = r * (0.16f + wave * (0.16f + level * 0.30f));
            float cos = (float) Math.cos(a);
            float sin = (float) Math.sin(a);
            stroke.setStrokeWidth(unit * 1.5f);
            stroke.setColor(withAlpha(cfg.color,
                    130 + (int) (wave * 110f)));
            canvas.drawLine(cx + cos * inner, cy + sin * inner,
                    cx + cos * (inner + len), cy + sin * (inner + len),
                    stroke);
        }
        drawCore(canvas, cx, cy, r * 0.34f);
    }

    /** Particle Sphere: rotating dotted sphere, nearer dots brighter. */
    private void drawParticle(Canvas canvas, float cx, float cy, float r) {
        ring(canvas, cx, cy, r * 0.99f, Math.max(1f, r * 0.035f),
                night ? 90 : 65);
        double ay = Math.toRadians(rotDeg);
        double ax = Math.toRadians(18.0 + 8.0 * Math.sin(pulsePhase * 0.6f));
        float cosY = (float) Math.cos(ay);
        float sinY = (float) Math.sin(ay);
        float cosX = (float) Math.cos(ax);
        float sinX = (float) Math.sin(ax);
        float sphereR = r * (0.88f + level * 0.08f);
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            float x = PX[i] * cosY + PZ[i] * sinY;
            float z = -PX[i] * sinY + PZ[i] * cosY;
            float y = PY[i] * cosX - z * sinX;
            float depth = PY[i] * sinX + z * cosX; // -1 back .. 1 front
            float t = (depth + 1f) * 0.5f;
            float pr = r * (0.030f + t * 0.055f);
            fill.setColor(withAlpha(
                    t > 0.72f ? coreColor() : cfg.color,
                    70 + (int) (t * 185f)));
            canvas.drawCircle(cx + x * sphereR, cy + y * sphereR, pr, fill);
        }
        drawCore(canvas, cx, cy, r * 0.20f);
    }

    /** Minimal Dot: one calm dot, halo rings, a small satellite. */
    private void drawDot(Canvas canvas, float cx, float cy, float r) {
        float unit = Math.max(1f, r * 0.045f);
        ring(canvas, cx, cy, r * 0.96f, unit, night ? 95 : 70);
        ring(canvas, cx, cy, r * 0.68f, unit, night ? 140 : 105);
        double a = Math.toRadians(rotDeg * 1.6f);
        float sx = cx + (float) Math.cos(a) * r * 0.82f;
        float sy = cy + (float) Math.sin(a) * r * 0.82f;
        fill.setColor(withAlpha(cfg.color, 80));
        canvas.drawCircle(sx, sy, r * 0.16f, fill);
        fill.setColor(coreColor());
        canvas.drawCircle(sx, sy, r * 0.075f, fill);
        drawCore(canvas, cx, cy, r * (0.30f + level * 0.10f));
    }

    // ----------------------------------------------------------- state cues

    /** State cue shared by every style, drawn over the logo. */
    private void drawStateOverlay(Canvas canvas, float cx, float cy, float r) {
        float unit = Math.max(1f, r * 0.055f);
        if (state == STATE_LISTENING) {
            // Two expanding ripples, fading as they grow.
            for (int i = 0; i < 2; i++) {
                float phase = (pulsePhase * 0.45f + i * 0.5f) % 1f;
                if (phase < 0f) phase += 1f;
                ring(canvas, cx, cy, r * (1.02f + phase * 0.30f),
                        unit, (int) ((1f - phase) * (night ? 170 : 120)));
            }
        } else if (state == STATE_THINKING) {
            // A bright scanning arc racing around the outside.
            arc(canvas, cx, cy, r * 1.04f, rotDeg * 2.2f, 95f,
                    unit * 1.6f, 245);
            arc(canvas, cx, cy, r * 1.04f, rotDeg * 2.2f + 180f, 40f,
                    unit * 1.6f, 150);
        } else if (state == STATE_SPEAKING) {
            // Outer ring thickens and brightens with the voice.
            ring(canvas, cx, cy, r * 1.03f,
                    unit * (0.8f + level * 2.2f),
                    110 + (int) (level * 145f));
        }
        // Idle: the style's own slow breathing is the whole cue.
    }
}
