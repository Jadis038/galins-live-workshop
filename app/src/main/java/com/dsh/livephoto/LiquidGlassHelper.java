package com.dsh.livephoto;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;

import java.lang.ref.WeakReference;

/**
 * Shared rendering utility for Apple Liquid Glass surfaces.
 * Uses O(1) WeakReference backdrop caching and zero-GC RectF reuse for smooth 120Hz scrolling.
 * Draws optical backdrop lensing/blur, vertical translucent body tint, top specular sheen,
 * inner bottom bounce light, Fresnel directional rim stroke, and crisp outer hairline.
 */
public final class LiquidGlassHelper {

    public enum Style {
        CARD,
        DIALOG_CARD,
        DIALOG_ROW,
        DIALOG_ROW_SELECTED,
        PILL_SOFT,
        PILL_DARK,
        PILL_PRIMARY,
        PILL_ACCENT,
        PILL_AMBER,
        PREVIEW_FRAME,
        SEGMENT_TRACK,
        SEGMENT_THUMB
    }

    private static final float LENS_MAGNIFY = 1.04f;

    private static final Paint BODY_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint SHEEN_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint BOUNCE_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint RIM_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint HAIRLINE_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint REFRACT_PAINT = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private static final Path CLIP_PATH = new Path();
    private static final Rect SRC_RECT = new Rect();
    private static final RectF DST_RECT = new RectF();
    private static final RectF RIM_RECT = new RectF();
    private static final RectF HAIRLINE_RECT = new RectF();
    private static final int[] VIEW_LOC = new int[2];
    private static final int[] BG_LOC = new int[2];

    static {
        RIM_PAINT.setStyle(Paint.Style.STROKE);
        HAIRLINE_PAINT.setStyle(Paint.Style.STROKE);
    }

    private LiquidGlassHelper() {
    }

    public static float dp(View v, float value) {
        return value * v.getResources().getDisplayMetrics().density;
    }

    @SuppressWarnings("unchecked")
    public static LiquidBackdropView findBackdrop(View v) {
        Object cached = v.getTag(R.id.tag_liquid_backdrop);
        if (cached instanceof WeakReference) {
            LiquidBackdropView bg = ((WeakReference<LiquidBackdropView>) cached).get();
            if (bg != null) {
                return bg;
            }
        }
        View cur = v;
        while (cur != null) {
            ViewParent p = cur.getParent();
            if (p instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) p;
                int count = vg.getChildCount();
                for (int i = 0; i < count; i++) {
                    View child = vg.getChildAt(i);
                    if (child instanceof LiquidBackdropView) {
                        LiquidBackdropView found = (LiquidBackdropView) child;
                        v.setTag(R.id.tag_liquid_backdrop, new WeakReference<LiquidBackdropView>(found));
                        return found;
                    }
                }
                cur = vg;
            } else {
                break;
            }
        }
        return null;
    }

    public static void drawGlass(View v, Canvas canvas, float cornerRadiusPx, Style style, float pressAmount) {
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        drawGlassRect(v, canvas, 0f, 0f, w, h, cornerRadiusPx, style, pressAmount);
    }

    public static void drawGlassRect(View v, Canvas canvas,
                                     float left, float top, float right, float bottom,
                                     float cornerRadiusPx, Style style, float pressAmount) {
        float width = right - left;
        float height = bottom - top;
        if (width <= 0f || height <= 0f) {
            return;
        }
        float r = Math.min(cornerRadiusPx, Math.min(width, height) * 0.5f);
        float rimWidth = dp(v, style == Style.CARD || style == Style.PREVIEW_FRAME ? 1.25f : 1.1f);
        float inset = rimWidth * 0.5f;

        DST_RECT.set(left, top, right, bottom);
        CLIP_PATH.reset();
        CLIP_PATH.addRoundRect(DST_RECT, r, r, Path.Direction.CW);

        int save = canvas.save();
        canvas.clipPath(CLIP_PATH);

        // 1. Optical blurred backdrop lensing
        boolean shouldRefract = (style == Style.CARD || style == Style.PILL_SOFT
                || style == Style.SEGMENT_TRACK || style == Style.PILL_AMBER);
        if (shouldRefract) {
            LiquidBackdropView backdrop = findBackdrop(v);
            if (backdrop != null && backdrop.getWidth() > 0 && backdrop.getHeight() > 0) {
                Bitmap blur = backdrop.getBlurredBitmap();
                if (blur != null && !blur.isRecycled()) {
                    float scale = backdrop.getBlurScale();
                    v.getLocationInWindow(VIEW_LOC);
                    backdrop.getLocationInWindow(BG_LOC);
                    float bx = (VIEW_LOC[0] - BG_LOC[0] + left) / scale;
                    float by = (VIEW_LOC[1] - BG_LOC[1] + top) / scale;
                    float bw = width / scale;
                    float bh = height / scale;

                    // Apply subtle 1.04x optical magnification centered on this glass lens
                    float cx = bx + bw * 0.5f;
                    float cy = by + bh * 0.5f;
                    float lw = bw / LENS_MAGNIFY;
                    float lh = bh / LENS_MAGNIFY;

                    int sl = Math.max(0, Math.min(blur.getWidth() - 1, Math.round(cx - lw * 0.5f)));
                    int st = Math.max(0, Math.min(blur.getHeight() - 1, Math.round(cy - lh * 0.5f)));
                    int sr = Math.max(sl + 1, Math.min(blur.getWidth(), Math.round(cx + lw * 0.5f)));
                    int sb = Math.max(st + 1, Math.min(blur.getHeight(), Math.round(cy + lh * 0.5f)));

                    SRC_RECT.set(sl, st, sr, sb);
                    REFRACT_PAINT.setAlpha(style == Style.SEGMENT_TRACK ? 190 : 235);
                    canvas.drawBitmap(blur, SRC_RECT, DST_RECT, REFRACT_PAINT);
                }
            }
        }

        // 2. Vertical translucent glass body tint
        int bodyTop;
        int bodyBottom;
        int sheenTop;
        int bounceBottom = 0;
        int rimTopLeft;
        int rimMid;
        int rimBottomRight;
        int hairlineColor = 0;

        switch (style) {
            case CARD:
                bodyTop = 0xCEFFFFFF;
                bodyBottom = 0x9EF4F8FF;
                sheenTop = 0x62FFFFFF;
                bounceBottom = 0x28FFFFFF;
                rimTopLeft = 0xF5FFFFFF;
                rimMid = 0x80D6E9FF;
                rimBottomRight = 0xA8FFFFFF;
                hairlineColor = 0x160E1525;
                break;
            case DIALOG_CARD:
                bodyTop = 0xFAFFFFFF;
                bodyBottom = 0xF4F2F6FD;
                sheenTop = 0x55FFFFFF;
                bounceBottom = 0x22FFFFFF;
                rimTopLeft = 0xFFFFFFFF;
                rimMid = 0x99DCEBFF;
                rimBottomRight = 0xBBFFFFFF;
                hairlineColor = 0x240E1525;
                break;
            case DIALOG_ROW:
                bodyTop = 0xF0F1F5FC;
                bodyBottom = 0xE8EAF0FA;
                sheenTop = 0x24FFFFFF;
                rimTopLeft = 0xCCFFFFFF;
                rimMid = 0x44DCEBFF;
                rimBottomRight = 0x88FFFFFF;
                hairlineColor = 0x180E1525;
                break;
            case DIALOG_ROW_SELECTED:
                bodyTop = 0xF5EBF4FF;
                bodyBottom = 0xF0DFECFF;
                sheenTop = 0x44FFFFFF;
                rimTopLeft = 0xBB007AFF;
                rimMid = 0x664DA3FF;
                rimBottomRight = 0x99007AFF;
                hairlineColor = 0x22007AFF;
                break;
            case PILL_SOFT:
                bodyTop = 0xDCFFFFFF;
                bodyBottom = 0xB2F1F6FE;
                sheenTop = 0x5CFFFFFF;
                bounceBottom = 0x26FFFFFF;
                rimTopLeft = 0xF5FFFFFF;
                rimMid = 0x78D6E9FF;
                rimBottomRight = 0x9EFFFFFF;
                hairlineColor = 0x1A0E1525;
                break;
            case PILL_DARK:
                bodyTop = 0xC4161B24;
                bodyBottom = 0xD60C1017;
                sheenTop = 0x36FFFFFF;
                rimTopLeft = 0x6EFFFFFF;
                rimMid = 0x26B8D4FF;
                rimBottomRight = 0x33FFFFFF;
                hairlineColor = 0x33000000;
                break;
            case PILL_PRIMARY:
                bodyTop = 0xEE0A84FF;
                bodyBottom = 0xEE3565FF;
                sheenTop = 0x58FFFFFF;
                bounceBottom = 0x2A9ED0FF;
                rimTopLeft = 0xB8FFFFFF;
                rimMid = 0x55B2D6FF;
                rimBottomRight = 0x70FFFFFF;
                hairlineColor = 0x20003C9E;
                break;
            case PILL_ACCENT:
                bodyTop = 0xEEFF375F;
                bodyBottom = 0xEEFF6B4A;
                sheenTop = 0x52FFFFFF;
                bounceBottom = 0x28FFD0C2;
                rimTopLeft = 0xB8FFFFFF;
                rimMid = 0x55FFD1C2;
                rimBottomRight = 0x6EFFFFFF;
                hairlineColor = 0x22991230;
                break;
            case PILL_AMBER:
                bodyTop = 0xE2FFF4DC;
                bodyBottom = 0xD4FFE8BF;
                sheenTop = 0x50FFFFFF;
                bounceBottom = 0x22FFFFFF;
                rimTopLeft = 0xE6FFF9EB;
                rimMid = 0x66FFD27D;
                rimBottomRight = 0x80FFB74D;
                hairlineColor = 0x289A5700;
                break;
            case PREVIEW_FRAME:
                bodyTop = 0xF512161E;
                bodyBottom = 0xF80B0E14;
                sheenTop = 0x16FFFFFF;
                rimTopLeft = 0x55FFFFFF;
                rimMid = 0x1ED6E9FF;
                rimBottomRight = 0x2CFFFFFF;
                hairlineColor = 0x2A000000;
                break;
            case SEGMENT_TRACK:
                bodyTop = 0x7AD9E2F2;
                bodyBottom = 0x62E7EDF8;
                sheenTop = 0x28FFFFFF;
                rimTopLeft = 0x99FFFFFF;
                rimMid = 0x33D6E5FF;
                rimBottomRight = 0x7AFFFFFF;
                hairlineColor = 0x160E1525;
                break;
            case SEGMENT_THUMB:
            default:
                bodyTop = 0xF7FFFFFF;
                bodyBottom = 0xE0F8FAFE;
                sheenTop = 0x66FFFFFF;
                bounceBottom = 0x24FFFFFF;
                rimTopLeft = 0xFFFFFFFF;
                rimMid = 0x99DCEBFF;
                rimBottomRight = 0xBBFFFFFF;
                hairlineColor = 0x180E1525;
                break;
        }

        BODY_PAINT.setShader(new LinearGradient(left, top, left, bottom, bodyTop, bodyBottom, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(DST_RECT, r, r, BODY_PAINT);

        // 3. Liquid specular sheen along top 44%
        float sheenBottom = top + height * 0.44f;
        int boostedAlpha = Math.min(255, ((sheenTop >>> 24) & 0xFF) + Math.round(pressAmount * 52f));
        int dynamicSheen = (boostedAlpha << 24) | (sheenTop & 0x00FFFFFF);
        SHEEN_PAINT.setShader(new LinearGradient(left, top, left, sheenBottom, dynamicSheen, 0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawRect(left, top, right, sheenBottom, SHEEN_PAINT);

        // 3b. Subtle inner bottom bounce reflection for deeper Apple Liquid Glass translucency
        if (bounceBottom != 0) {
            float bounceTop = bottom - height * 0.18f;
            BOUNCE_PAINT.setShader(new LinearGradient(left, bounceTop, left, bottom, 0x00FFFFFF, bounceBottom, Shader.TileMode.CLAMP));
            canvas.drawRect(left, bounceTop, right, bottom, BOUNCE_PAINT);
        }

        // Interactive press luminance
        if (pressAmount > 0.01f) {
            int flashAlpha = Math.round(pressAmount * (style == Style.PILL_DARK ? 28f : 38f));
            BODY_PAINT.setShader(null);
            BODY_PAINT.setColor((flashAlpha << 24) | 0x00FFFFFF);
            canvas.drawRoundRect(DST_RECT, r, r, BODY_PAINT);
        }

        canvas.restoreToCount(save);

        // 4. Fresnel directional rim stroke (reuses static RIM_RECT)
        RIM_RECT.set(left + inset, top + inset, right - inset, bottom - inset);
        float rr = Math.max(0f, r - inset);
        RIM_PAINT.setStrokeWidth(rimWidth);
        RIM_PAINT.setShader(new LinearGradient(
                left, top, right, bottom,
                new int[]{rimTopLeft, rimMid, rimBottomRight},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(RIM_RECT, rr, rr, RIM_PAINT);

        // 5. Hairline outer contrast edge (reuses static HAIRLINE_RECT)
        if (hairlineColor != 0) {
            float hw = dp(v, 0.6f);
            float hi = hw * 0.5f;
            HAIRLINE_PAINT.setStrokeWidth(hw);
            HAIRLINE_PAINT.setColor(hairlineColor);
            HAIRLINE_RECT.set(left + hi, top + hi, right - hi, bottom - hi);
            float hr = Math.max(0f, r - hi);
            canvas.drawRoundRect(HAIRLINE_RECT, hr, hr, HAIRLINE_PAINT);
        }
    }

    public static void applyOutline(View v, final float cornerRadiusPx, final boolean isPill) {
        if (Build.VERSION.SDK_INT < 21) {
            return;
        }
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int w = view.getWidth();
                int h = view.getHeight();
                if (w <= 0 || h <= 0) {
                    return;
                }
                float r = isPill ? Math.min(w, h) * 0.5f : Math.min(cornerRadiusPx, Math.min(w, h) * 0.5f);
                outline.setRoundRect(0, 0, w, h, r);
            }
        });
    }
}
