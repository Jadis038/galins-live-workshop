package com.dsh.livephoto;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Full-bleed atmospheric light canvas for Apple Liquid Glass.
 * Renders a luminous alabaster base with soft floating radial light orbs,
 * supports media-adaptive ambient tinting, and maintains a 1/8-scale
 * vibrancy-boosted blurred cache that glass cards/pills refract in real time.
 */
public class LiquidBackdropView extends View {

    private static final int BLUR_DIVISOR = 8;
    private static final int BLUR_RADIUS = 10;

    private static final int DEFAULT_ORB_1 = 0x525AC8FA; // sky cyan
    private static final int DEFAULT_ORB_2 = 0x46007AFF; // apple azure
    private static final int DEFAULT_ORB_3 = 0x44AF52DE; // soft iris-violet
    private static final int DEFAULT_ORB_4 = 0x3EFF375F; // warm coral rose

    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vibrancyPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private int orbColor1 = DEFAULT_ORB_1;
    private int orbColor2 = DEFAULT_ORB_2;
    private int orbColor3 = DEFAULT_ORB_3;
    private int orbColor4 = DEFAULT_ORB_4;

    private ValueAnimator tintAnimator;
    private Bitmap rawCache;
    private Canvas rawCanvas;
    private Bitmap blurredCache;
    private Canvas blurCanvas;
    private boolean cacheDirty = true;
    private int[] blurPixels;
    private int[] blurTemp;
    private int cacheVersion = 0;

    public LiquidBackdropView(Context context) {
        super(context);
        init();
    }

    public LiquidBackdropView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LiquidBackdropView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(1.35f);
        vibrancyPaint.setColorFilter(new ColorMatrixColorFilter(cm));
    }

    public Bitmap getBlurredBitmap() {
        if (cacheDirty) {
            rebuildCache();
        }
        return blurredCache;
    }

    public int getBlurScale() {
        return BLUR_DIVISOR;
    }

    public int getCacheVersion() {
        return cacheVersion;
    }

    /**
     * Smoothly shifts the backdrop's ambient light orbs to harmonize with the loaded media.
     */
    public void adaptToBitmap(Bitmap bmp) {
        if (bmp == null || bmp.isRecycled() || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) {
            resetAmbientTint();
            return;
        }
        try {
            Bitmap sample = Bitmap.createScaledBitmap(bmp, 16, 16, true);
            long rSum = 0, gSum = 0, bSum = 0;
            int count = 0;
            float[] hsv = new float[3];
            float bestSat = -1f;
            int accentColor = Color.rgb(0, 122, 255);
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int p = sample.getPixel(x, y);
                    int r = Color.red(p);
                    int g = Color.green(p);
                    int b = Color.blue(p);
                    rSum += r;
                    gSum += g;
                    bSum += b;
                    count++;
                    Color.colorToHSV(p, hsv);
                    // Prefer moderately vibrant mid-tone pixels as ambient accent
                    if (hsv[2] > 0.25f && hsv[2] < 0.92f && hsv[1] > bestSat) {
                        bestSat = hsv[1];
                        accentColor = p;
                    }
                }
            }
            if (sample != bmp) {
                sample.recycle();
            }
            if (count == 0) {
                return;
            }
            int avgColor = Color.rgb((int) (rSum / count), (int) (gSum / count), (int) (bSum / count));

            // Keep orb palette bright, airy, and pastel-balanced
            int target1 = softPastelOrb(accentColor, 0.50f, 0.98f, 0x56);
            int target2 = softPastelOrb(avgColor, 0.42f, 0.96f, 0x4A);
            int target3 = shiftHueOrb(target1, 42f, 0.36f, 0.98f, 0x42);
            int target4 = shiftHueOrb(target1, -38f, 0.38f, 0.99f, 0x3C);
            animateToColors(target1, target2, target3, target4);
        } catch (Throwable ignored) {
        }
    }

    public void resetAmbientTint() {
        animateToColors(DEFAULT_ORB_1, DEFAULT_ORB_2, DEFAULT_ORB_3, DEFAULT_ORB_4);
    }

    private static int softPastelOrb(int color, float maxSat, float minVal, int alpha) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(maxSat, Math.max(0.24f, hsv[1] * 0.72f));
        hsv[2] = Math.max(minVal, 0.92f);
        int rgb = Color.HSVToColor(hsv);
        return Color.argb(alpha, Color.red(rgb), Color.green(rgb), Color.blue(rgb));
    }

    private static int shiftHueOrb(int color, float shiftDeg, float sat, float val, int alpha) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[0] = (hsv[0] + shiftDeg + 360f) % 360f;
        hsv[1] = sat;
        hsv[2] = val;
        int rgb = Color.HSVToColor(hsv);
        return Color.argb(alpha, Color.red(rgb), Color.green(rgb), Color.blue(rgb));
    }

    private void animateToColors(final int t1, final int t2, final int t3, final int t4) {
        if (tintAnimator != null) {
            tintAnimator.cancel();
        }
        final int s1 = orbColor1;
        final int s2 = orbColor2;
        final int s3 = orbColor3;
        final int s4 = orbColor4;
        if (s1 == t1 && s2 == t2 && s3 == t3 && s4 == t4) {
            return;
        }
        tintAnimator = ValueAnimator.ofFloat(0f, 1f);
        tintAnimator.setDuration(450L);
        tintAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
        tintAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float f = animation.getAnimatedFraction();
                orbColor1 = blendArgb(s1, t1, f);
                orbColor2 = blendArgb(s2, t2, f);
                orbColor3 = blendArgb(s3, t3, f);
                orbColor4 = blendArgb(s4, t4, f);
                cacheDirty = true;
                invalidate();
                notifySiblingGlass();
            }
        });
        tintAnimator.start();
    }

    private void notifySiblingGlass() {
        if (getParent() instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) getParent();
            invalidateGlassRecursive(vg);
        }
    }

    private void invalidateGlassRecursive(android.view.ViewGroup vg) {
        int n = vg.getChildCount();
        for (int i = 0; i < n; i++) {
            View c = vg.getChildAt(i);
            if (c == this) {
                continue;
            }
            if (c instanceof LiquidGlassLayout
                    || c instanceof LiquidGlassFrame
                    || c instanceof LiquidGlassButton
                    || c instanceof LiquidSegmentedControl) {
                c.invalidate();
            }
            if (c instanceof android.view.ViewGroup) {
                invalidateGlassRecursive((android.view.ViewGroup) c);
            }
        }
    }

    private static int blendArgb(int c0, int c1, float t) {
        int a = (int) (Color.alpha(c0) + (Color.alpha(c1) - Color.alpha(c0)) * t);
        int r = (int) (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * t);
        int g = (int) (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * t);
        int b = (int) (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * t);
        return Color.argb(a, r, g, b);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) {
            return;
        }
        int bw = Math.max(16, w / BLUR_DIVISOR);
        int bh = Math.max(16, h / BLUR_DIVISOR);
        if (rawCache != null) {
            rawCache.recycle();
        }
        if (blurredCache != null) {
            blurredCache.recycle();
        }
        rawCache = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        rawCanvas = new Canvas(rawCache);
        blurredCache = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        blurCanvas = new Canvas(blurredCache);
        blurPixels = new int[bw * bh];
        blurTemp = new int[bw * bh];
        cacheDirty = true;
    }

    @Override
    protected void onDetachedFromWindow() {
        if (tintAnimator != null) {
            tintAnimator.cancel();
            tintAnimator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        drawBackdrop(canvas, w, h);
        if (cacheDirty) {
            rebuildCache();
        }
    }

    private void drawBackdrop(Canvas canvas, int w, int h) {
        basePaint.setShader(new LinearGradient(
                0, 0, w * 0.45f, h,
                0xFFF5F8FD, 0xFFE6EEF9, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, basePaint);

        // Orb 1: top-left luminous cyan/accent
        drawOrb(canvas, w * 0.14f, h * 0.10f, Math.max(w, h) * 0.44f, orbColor1);
        // Orb 2: upper-right soft azure
        drawOrb(canvas, w * 0.88f, h * 0.28f, Math.max(w, h) * 0.38f, orbColor2);
        // Orb 3: mid-left iris violet
        drawOrb(canvas, w * 0.12f, h * 0.64f, Math.max(w, h) * 0.40f, orbColor3);
        // Orb 4: bottom-right warm coral rose
        drawOrb(canvas, w * 0.82f, h * 0.86f, Math.max(w, h) * 0.42f, orbColor4);

        // Subtle pearlescent diagonal wash
        basePaint.setShader(new LinearGradient(
                0, h * 0.25f, w, h * 0.75f,
                0x24FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, basePaint);
    }

    private void drawOrb(Canvas canvas, float cx, float cy, float radius, int color) {
        if (radius <= 0f) {
            return;
        }
        int clear = color & 0x00FFFFFF;
        orbPaint.setShader(new RadialGradient(cx, cy, radius, color, clear, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, radius, orbPaint);
    }

    private void rebuildCache() {
        if (rawCache == null || blurredCache == null || rawCanvas == null || blurCanvas == null) {
            return;
        }
        int bw = rawCache.getWidth();
        int bh = rawCache.getHeight();
        rawCanvas.drawColor(0xFFF4F7FC);
        drawBackdrop(rawCanvas, bw, bh);

        // Vibrancy boost
        blurCanvas.drawColor(0xFFF4F7FC);
        blurCanvas.drawBitmap(rawCache, 0, 0, vibrancyPaint);

        // Fast 2-pass separable box blur approximating a ~80px optical frosted blur
        blurredCache.getPixels(blurPixels, 0, bw, 0, 0, bw, bh);
        boxBlurHorizontal(blurPixels, blurTemp, bw, bh, BLUR_RADIUS);
        boxBlurVertical(blurTemp, blurPixels, bw, bh, BLUR_RADIUS);
        boxBlurHorizontal(blurPixels, blurTemp, bw, bh, BLUR_RADIUS / 2);
        boxBlurVertical(blurTemp, blurPixels, bw, bh, BLUR_RADIUS / 2);
        blurredCache.setPixels(blurPixels, 0, bw, 0, 0, bw, bh);

        cacheDirty = false;
        cacheVersion++;
    }

    private static void boxBlurHorizontal(int[] src, int[] dst, int w, int h, int r) {
        int span = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int rowOff = y * w;
            int rSum = 0, gSum = 0, bSum = 0;
            for (int i = -r; i <= r; i++) {
                int cx = i < 0 ? 0 : (i >= w ? w - 1 : i);
                int p = src[rowOff + cx];
                rSum += (p >> 16) & 0xFF;
                gSum += (p >> 8) & 0xFF;
                bSum += p & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                dst[rowOff + x] = 0xFF000000
                        | ((rSum / span) << 16)
                        | ((gSum / span) << 8)
                        | (bSum / span);
                int outX = x - r;
                if (outX < 0) {
                    outX = 0;
                }
                int inX = x + r + 1;
                if (inX >= w) {
                    inX = w - 1;
                }
                int pOut = src[rowOff + outX];
                int pIn = src[rowOff + inX];
                rSum += ((pIn >> 16) & 0xFF) - ((pOut >> 16) & 0xFF);
                gSum += ((pIn >> 8) & 0xFF) - ((pOut >> 8) & 0xFF);
                bSum += (pIn & 0xFF) - (pOut & 0xFF);
            }
        }
    }

    private static void boxBlurVertical(int[] src, int[] dst, int w, int h, int r) {
        int span = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            int rSum = 0, gSum = 0, bSum = 0;
            for (int i = -r; i <= r; i++) {
                int cy = i < 0 ? 0 : (i >= h ? h - 1 : i);
                int p = src[cy * w + x];
                rSum += (p >> 16) & 0xFF;
                gSum += (p >> 8) & 0xFF;
                bSum += p & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xFF000000
                        | ((rSum / span) << 16)
                        | ((gSum / span) << 8)
                        | (bSum / span);
                int outY = y - r;
                if (outY < 0) {
                    outY = 0;
                }
                int inY = y + r + 1;
                if (inY >= h) {
                    inY = h - 1;
                }
                int pOut = src[outY * w + x];
                int pIn = src[inY * w + x];
                rSum += ((pIn >> 16) & 0xFF) - ((pOut >> 16) & 0xFF);
                gSum += ((pIn >> 8) & 0xFF) - ((pOut >> 8) & 0xFF);
                bSum += (pIn & 0xFF) - (pOut & 0xFF);
            }
        }
    }
}
