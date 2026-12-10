package com.local.oneedge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.SeekBar;

/**
 * OLED Black + Smoked Liquid Glass design system shared with Aurora Keep,
 * featuring procedural specular glass refraction, spring touch feedback,
 * and refined optical 24x24 vector glyphs.
 */
public final class UiKit {
    public static final int BG           = 0xFF000000;
    public static final int SURFACE      = 0xFF0E1014;
    public static final int SURFACE_HIGH = 0xFF1A1D24;
    public static final int SEG_ACTIVE   = 0xFF2B303A;
    public static final int DOCK_BG      = 0xE60E1015;
    public static final int HEADER_BG    = 0xF50A0C10;
    public static final int POPOVER_BG   = 0xEA0E1015;
    public static final int WIN_BG       = 0xFF07080B;

    public static final int ACCENT       = 0xFFF5F6F8;
    public static final int ACCENT_SOFT  = 0x22FFFFFF;
    public static final int ACCENT_INK   = 0xFF07080A;
    public static final int PILL         = 0xFFD0D6E0;

    // Semantic status colors kept strictly for compact state dots and destructive controls
    public static final int OK           = 0xFF34D399;
    public static final int WARN         = 0xFFF5B74F;
    public static final int DANGER       = 0xFFF26D6D;
    public static final int DANGER_FILL  = 0x36E84D4D;

    public static final int TEXT         = 0xFFF4F5F7;
    public static final int TEXT_DIM     = 0xFF8E95A2;
    public static final int TEXT_MUTED   = 0xFF565C68;
    public static final int HAIRLINE     = 0x13FFFFFF;
    public static final int BORDER_DOCK  = 0x28FFFFFF;
    public static final int BORDER_WIN   = 0x38FFFFFF;

    public static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    public static float dpf(Context ctx, float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics());
    }

    public static GradientDrawable roundRect(int fillColor, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable roundRectStroke(int fillColor, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable d = roundRect(fillColor, radiusPx);
        d.setStroke(strokePx, strokeColor);
        return d;
    }

    /** Deep smoked glass surface for grouped settings cards and modal sheets. */
    public static Drawable glassCard(Context ctx, float radiusDp) {
        return new GlassDrawable(
                dpf(ctx, radiusDp), dpf(ctx, 1.0f),
                0xE6161920, 0xEC0E1015, 0xF20A0C10,
                0x16FFFFFF, 0x0AFFFFFF,
                0x48FFFFFF, 0x12FFFFFF, 0x08FFFFFF, 0x22FFFFFF);
    }

    /** Elevated translucent smoked capsule for the floating sidebar dock and window popovers. */
    public static Drawable glassDock(Context ctx, float radiusDp) {
        return new GlassDrawable(
                dpf(ctx, radiusDp), dpf(ctx, 1.05f),
                0xDB1F232C, 0xE612151B, 0xED0B0D12,
                0x28FFFFFF, 0x12FFFFFF,
                0x6CFFFFFF, 0x1AFFFFFF, 0x0DFFFFFF, 0x34FFFFFF);
    }

    /** Raised convex liquid-droplet fill for active segments and tactile glass pills. */
    public static Drawable glassDroplet(Context ctx, float radiusDp) {
        return new GlassDrawable(
                dpf(ctx, radiusDp), dpf(ctx, 1.0f),
                0x3CFFFFFF, 0x20FFFFFF, 0x18FFFFFF,
                0x44FFFFFF, 0x1CFFFFFF,
                0x88FFFFFF, 0x24FFFFFF, 0x12FFFFFF, 0x42FFFFFF);
    }

    /** Pure glossy obsidian Dynamic Pill header capsule with machined specular rim. */
    public static Drawable glassIsland(Context ctx, float radiusDp) {
        return new GlassDrawable(
                dpf(ctx, radiusDp), dpf(ctx, 1.0f),
                0xFA0B0C10, 0xFE040406, 0xFF000000,
                0x18FFFFFF, 0x09FFFFFF,
                0x54FFFFFF, 0x1CFFFFFF, 0x10FFFFFF, 0x30FFFFFF);
    }

    /** Frosted platinum-white primary pill CTA button. */
    public static Drawable glassWhitePill(Context ctx, float radiusDp) {
        return new GlassDrawable(
                dpf(ctx, radiusDp), dpf(ctx, 1.0f),
                0xFFFFFFFF, 0xFFF1F3F6, 0xFFDFE3EA,
                0x60FFFFFF, 0x00000000,
                0xFFFFFFFF, 0x80FFFFFF, 0x30FFFFFF, 0x60FFFFFF);
    }

    /** Smoked coral droplet tint used for active close/trash drop target states. */
    public static Drawable glassDangerPill(Context ctx, float radiusDp) {
        return new GlassDrawable(
                dpf(ctx, radiusDp), dpf(ctx, 1.15f),
                0x58E85050, 0x42B92E2E, 0x3A8F1F1F,
                0x2CFFBDBD, 0x14FF7878,
                0x88FFB0B0, 0x38FF7C7C, 0x18FF6060, 0x48FF9494);
    }

    /** Sleek vertical smoked-obsidian chrome sheen for floating window header bars. */
    public static Drawable windowHeaderBg() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF7161921, 0xF70C0E13});
    }

    /** Sleek inverted bottom chrome strip matching the floating window header. */
    public static Drawable windowGripBg() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF70C0E13, 0xF713161D});
    }

    /** Enables native Android 12+ compositor blur behind floating modal dialogs when permitted. */
    public static void applyDialogBlur(Window w, Context ctx, int blurRadiusDp) {
        if (w == null || Build.VERSION.SDK_INT < 31) return;
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null && wm.isCrossWindowBlurEnabled()) {
                w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.setBlurBehindRadius(dp(ctx, blurRadiusDp));
                w.setAttributes(lp);
            }
        } catch (Throwable ignored) {}
    }

    /** Crisp monochrome slider matching obsidian liquid-glass cards. */
    public static void styleSeekBar(Context ctx, SeekBar sb) {
        sb.setSplitTrack(false);
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF232731));
        sb.setProgressBackgroundTintMode(PorterDuff.Mode.SRC_IN);
        int thumbSz = dp(ctx, 16);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(thumbSz, thumbSz);
        thumb.setColor(0xFFFFFFFF);
        thumb.setStroke(dp(ctx, 1.4f), 0x48000000);
        sb.setThumb(thumb);
        sb.setThumbOffset(thumbSz / 2);
        sb.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6));
    }

    /** Procedural convex liquid-glass drawable with radial droplet sheen, bottom bounce, and rim gradient. */
    public static final class GlassDrawable extends Drawable {
        private final float radius;
        private final float strokeW;
        private final int topFill, midFill, botFill;
        private final int topSheen, botBounce;
        private final int rim0, rim1, rim2, rim3;

        private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bouncePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();
        private final RectF rimRf = new RectF();
        private final Path clip = new Path();
        private int lastW = -1, lastH = -1;

        public GlassDrawable(float radius, float strokeW,
                             int topFill, int midFill, int botFill,
                             int topSheen, int botBounce,
                             int rim0, int rim1, int rim2, int rim3) {
            this.radius = radius;
            this.strokeW = strokeW;
            this.topFill = topFill;
            this.midFill = midFill;
            this.botFill = botFill;
            this.topSheen = topSheen;
            this.botBounce = botBounce;
            this.rim0 = rim0;
            this.rim1 = rim1;
            this.rim2 = rim2;
            this.rim3 = rim3;
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(strokeW);
        }

        @Override
        protected void onBoundsChange(Rect b) {
            super.onBoundsChange(b);
            int w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;
            rf.set(b.left, b.top, b.right, b.bottom);
            float half = strokeW * 0.5f;
            rimRf.set(b.left + half, b.top + half, b.right - half, b.bottom - half);
            float r = Math.min(radius, Math.min(w, h) * 0.5f);
            clip.reset();
            clip.addRoundRect(rf, r, r, Path.Direction.CW);
            if (w == lastW && h == lastH) return;
            lastW = w;
            lastH = h;

            bodyPaint.setShader(new LinearGradient(
                    0, b.top, 0, b.bottom,
                    new int[]{topFill, midFill, botFill},
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            if (Color.alpha(topSheen) > 0) {
                float sr = Math.max(w * 0.62f, h * 0.95f);
                sheenPaint.setShader(new RadialGradient(
                        b.left + w * 0.34f, b.top - h * 0.22f, Math.max(1f, sr),
                        new int[]{topSheen, 0x00FFFFFF},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            } else {
                sheenPaint.setShader(null);
            }
            if (Color.alpha(botBounce) > 0) {
                float br = Math.max(w * 0.48f, h * 0.72f);
                bouncePaint.setShader(new RadialGradient(
                        b.left + w * 0.68f, b.bottom + h * 0.25f, Math.max(1f, br),
                        new int[]{botBounce, 0x00FFFFFF},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            } else {
                bouncePaint.setShader(null);
            }
            rimPaint.setShader(new LinearGradient(
                    b.left + w * 0.35f, b.top, b.left + w * 0.65f, b.bottom,
                    new int[]{rim0, rim1, rim2, rim3},
                    new float[]{0f, 0.34f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas c) {
            if (rf.isEmpty()) return;
            float r = Math.min(radius, Math.min(rf.width(), rf.height()) * 0.5f);
            c.drawRoundRect(rf, r, r, bodyPaint);
            if (sheenPaint.getShader() != null || bouncePaint.getShader() != null) {
                int save = c.save();
                c.clipPath(clip);
                if (sheenPaint.getShader() != null) c.drawRect(rf, sheenPaint);
                if (bouncePaint.getShader() != null) c.drawRect(rf, bouncePaint);
                c.restoreToCount(save);
            }
            float rr = Math.max(0f, r - strokeW * 0.5f);
            c.drawRoundRect(rimRf, rr, rr, rimPaint);
        }

        @Override public void setAlpha(int alpha) { bodyPaint.setAlpha(alpha); rimPaint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { bodyPaint.setColorFilter(cf); }
        @Override @SuppressWarnings("deprecation")
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Restrained monochrome silver zenith reflection over true OLED black. */
    public static final class AuroraBackdrop extends View {
        private final Paint p1 = new Paint(Paint.ANTI_ALIAS_FLAG);

        public AuroraBackdrop(Context ctx) {
            super(ctx);
            setClickable(false);
            setFocusable(false);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            if (w <= 0 || h <= 0) return;
            p1.setShader(new RadialGradient(
                    w * 0.50f, -h * 0.28f, Math.max(w, h) * 0.96f,
                    new int[]{0x1DFFFFFF, 0x08D2D8E2, 0x00000000},
                    new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), p1);
        }
    }

    /** Glossy smoked liquid-glass floating orb for minimized windows. */
    public static final class BubbleChromeView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean hot;

        public BubbleChromeView(Context ctx) {
            super(ctx);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(0xEE0D0F14);
            glint.setStyle(Paint.Style.FILL);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dpf(ctx, 1.5f));
        }

        public void setHot(boolean hot) {
            if (this.hot != hot) {
                this.hot = hot;
                invalidate();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            if (w > 0 && h > 0) {
                ring.setShader(new LinearGradient(
                        w * 0.25f, 0, w * 0.75f, h,
                        new int[]{0xA6FFFFFF, 0x26FFFFFF, 0x52FFFFFF},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
                glint.setShader(new RadialGradient(
                        w * 0.34f, h * 0.22f, w * 0.55f,
                        new int[]{0x38FFFFFF, 0x00FFFFFF},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float r = Math.min(cx, cy) - ring.getStrokeWidth() * 0.7f;
            c.drawCircle(cx, cy, r, fill);
            c.drawCircle(cx, cy, r, glint);
            if (hot) {
                Shader saved = ring.getShader();
                ring.setShader(null);
                ring.setColor(DANGER);
                c.drawCircle(cx, cy, r, ring);
                ring.setShader(saved);
            } else {
                c.drawCircle(cx, cy, r, ring);
            }
        }
    }

    /** Monochrome liquid capsule switch with gentle overshoot bounce. */
    public static final class ToggleSwitch extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private boolean checked;
        private float frac;
        private ValueAnimator anim;

        public ToggleSwitch(Context ctx) {
            super(ctx);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dpf(ctx, 1f));
        }

        public void setChecked(boolean value, boolean animate) {
            if (this.checked == value && (!animate || anim == null)) {
                this.frac = value ? 1f : 0f;
                invalidate();
                return;
            }
            this.checked = value;
            if (anim != null) anim.cancel();
            if (!animate) {
                frac = value ? 1f : 0f;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(frac, value ? 1f : 0f);
            anim.setDuration(210);
            anim.setInterpolator(new OvershootInterpolator(1.3f));
            anim.addUpdateListener(a -> {
                frac = Math.max(0f, Math.min(1f, (Float) a.getAnimatedValue()));
                invalidate();
            });
            anim.start();
        }

        public boolean isChecked() { return checked; }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(dp(getContext(), 46), dp(getContext(), 27));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            float r = h * 0.5f;
            rect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
            track.setColor(blend(0xFF1F232C, 0xFFF4F5F7, frac));
            c.drawRoundRect(rect, r, r, track);
            stroke.setColor(blend(0x36FFFFFF, 0x60FFFFFF, frac));
            c.drawRoundRect(rect, r, r, stroke);

            float pad = dpf(getContext(), 3.0f);
            float kr = r - pad;
            float kx = pad + kr + frac * (w - 2f * (pad + kr));
            knob.setColor(blend(0xFFC8CED9, 0xFF0A0B0E, frac));
            c.drawCircle(kx, r, kr, knob);
        }

        private static int blend(int c1, int c2, float t) {
            int a = Math.round(Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * t);
            int r = Math.round(Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t);
            int g = Math.round(Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t);
            int b = Math.round(Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t);
            return Color.argb(a, r, g, b);
        }
    }

    /** Tactile spring squash-and-bounce press micro-interaction. */
    public static void addPressFeedback(View v) {
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().cancel();
                    view.animate().scaleX(0.94f).scaleY(0.94f).alpha(0.84f)
                            .setDuration(70)
                            .setInterpolator(new DecelerateInterpolator(2f))
                            .start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().cancel();
                    view.animate().scaleX(1f).scaleY(1f).alpha(1f)
                            .setDuration(240)
                            .setInterpolator(new OvershootInterpolator(2.1f))
                            .start();
                    break;
            }
            return false;
        });
    }

    public enum Glyph {
        BACK,
        ROTATE,
        MINIMIZE_PIP,
        EXPAND,
        OPACITY,
        CLOSE,
        CHEVRON_RIGHT,
        SEARCH,
        SHIZUKU_LINK,
        LAYERS,
        APPS,
        WINDOW_PREVIEW,
        DOWNLOAD
    }

    /** Crisp SF-Symbols-inspired 24x24 optical vector icons unified with Aurora Keep. */
    public static final class GlyphView extends View {
        private final Glyph glyph;
        private final Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stThin = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fl = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint soft = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rf = new RectF();
        private final float iconSizeDp;
        private int tint;
        private int pressBg = 0x00000000;
        private int idleBg = 0x00000000;
        private int pressTint;
        private boolean pressed;

        public GlyphView(Context ctx, Glyph glyph, int tint, float iconSizeDp, boolean interactive) {
            super(ctx);
            this.glyph = glyph;
            this.tint = tint;
            this.pressTint = tint;
            this.iconSizeDp = iconSizeDp;
            st.setStyle(Paint.Style.STROKE);
            st.setStrokeCap(Paint.Cap.ROUND);
            st.setStrokeJoin(Paint.Join.ROUND);
            st.setStrokeWidth(1.85f);
            stThin.setStyle(Paint.Style.STROKE);
            stThin.setStrokeCap(Paint.Cap.ROUND);
            stThin.setStrokeJoin(Paint.Join.ROUND);
            stThin.setStrokeWidth(1.55f);
            fl.setStyle(Paint.Style.FILL);
            soft.setStyle(Paint.Style.FILL);

            if (interactive) {
                setClickable(true);
                pressBg = 0x24FFFFFF;
                setOnTouchListener((v, ev) -> {
                    int a = ev.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) {
                        pressed = true;
                        v.setScaleX(0.89f);
                        v.setScaleY(0.89f);
                        invalidate();
                    } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                        pressed = false;
                        v.animate().scaleX(1f).scaleY(1f).setDuration(200)
                                .setInterpolator(new OvershootInterpolator(2.0f)).start();
                        invalidate();
                    }
                    return false;
                });
            }
        }

        public GlyphView withColors(int idleBg, int pressBg, int pressTint) {
            this.idleBg = idleBg;
            this.pressBg = pressBg;
            this.pressTint = pressTint;
            invalidate();
            return this;
        }

        public void setTint(int color) {
            this.tint = color;
            this.pressTint = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            int bg = pressed ? pressBg : idleBg;
            if ((bg >>> 24) != 0) {
                fl.setColor(bg);
                float pr = Math.min(w, h) * 0.42f;
                c.drawCircle(w * 0.5f, h * 0.5f, pr, fl);
            }

            float box = dpf(getContext(), iconSizeDp);
            float scale = box / 24f;
            int col = pressed ? pressTint : tint;
            st.setColor(col);
            st.setStrokeWidth(1.85f);
            stThin.setColor(col);
            fl.setColor(col);
            soft.setColor((col & 0x00FFFFFF) | 0x1E000000);

            c.save();
            c.translate((w - box) * 0.5f, (h - box) * 0.5f);
            c.scale(scale, scale);

            path.reset();
            switch (glyph) {
                case BACK:
                    path.moveTo(14.8f, 6.0f);
                    path.lineTo(8.8f, 12.0f);
                    path.lineTo(14.8f, 18.0f);
                    c.drawPath(path, st);
                    break;

                case ROTATE:
                    rf.set(4.5f, 4.5f, 19.5f, 19.5f);
                    c.drawArc(rf, -52f, 272f, false, st);
                    path.moveTo(15.4f, 3.3f);
                    path.lineTo(17.1f, 7.2f);
                    path.lineTo(13.0f, 7.6f);
                    c.drawPath(path, st);
                    rf.set(9.1f, 9.5f, 14.9f, 14.5f);
                    c.drawRoundRect(rf, 1.3f, 1.3f, soft);
                    break;

                case MINIMIZE_PIP:
                    rf.set(3.4f, 4.6f, 20.6f, 19.4f);
                    c.drawRoundRect(rf, 3.6f, 3.6f, soft);
                    c.drawRoundRect(rf, 3.6f, 3.6f, st);
                    c.drawLine(7.6f, 8.6f, 11.2f, 11.8f, stThin);
                    path.moveTo(8.6f, 12.0f);
                    path.lineTo(11.4f, 12.0f);
                    path.lineTo(11.4f, 9.3f);
                    c.drawPath(path, stThin);
                    rf.set(12.2f, 12.2f, 18.4f, 17.0f);
                    c.drawRoundRect(rf, 1.8f, 1.8f, fl);
                    break;

                case EXPAND:
                    path.moveTo(14.2f, 4.8f);
                    path.lineTo(19.2f, 4.8f);
                    path.lineTo(19.2f, 9.8f);
                    path.moveTo(19.0f, 5.0f);
                    path.lineTo(13.6f, 10.4f);
                    path.moveTo(9.8f, 19.2f);
                    path.lineTo(4.8f, 19.2f);
                    path.lineTo(4.8f, 14.2f);
                    path.moveTo(5.0f, 19.0f);
                    path.lineTo(10.4f, 13.6f);
                    c.drawPath(path, st);
                    break;

                case OPACITY:
                    // Sculpted liquid droplet split right-filled to read immediately as translucency
                    path.moveTo(12.0f, 3.6f);
                    path.cubicTo(12.0f, 3.6f, 18.4f, 10.2f, 18.4f, 14.5f);
                    path.arcTo(new RectF(5.6f, 8.1f, 18.4f, 20.9f), 0f, 180f, false);
                    path.cubicTo(5.6f, 10.2f, 12.0f, 3.6f, 12.0f, 3.6f);
                    path.close();
                    c.drawPath(path, soft);
                    int save = c.save();
                    c.clipPath(path);
                    c.drawRect(12.0f, 3.0f, 19.0f, 21.5f, fl);
                    c.restoreToCount(save);
                    c.drawPath(path, st);
                    break;

                case CLOSE:
                    c.drawLine(6.8f, 6.8f, 17.2f, 17.2f, st);
                    c.drawLine(17.2f, 6.8f, 6.8f, 17.2f, st);
                    break;

                case CHEVRON_RIGHT:
                    path.moveTo(9.4f, 6.5f);
                    path.lineTo(14.9f, 12.0f);
                    path.lineTo(9.4f, 17.5f);
                    c.drawPath(path, st);
                    break;

                case SEARCH:
                    c.drawCircle(10.8f, 10.8f, 6.0f, soft);
                    c.drawCircle(10.8f, 10.8f, 6.0f, st);
                    c.drawLine(15.3f, 15.3f, 19.5f, 19.5f, st);
                    break;

                case SHIZUKU_LINK:
                    // Isometric stacked layers matching Aurora Keep's Shizuku glyph
                    path.moveTo(12.0f, 4.2f);
                    path.lineTo(20.0f, 8.7f);
                    path.lineTo(12.0f, 13.2f);
                    path.lineTo(4.0f, 8.7f);
                    path.close();
                    c.drawPath(path, soft);
                    c.drawPath(path, st);
                    path.reset();
                    path.moveTo(4.4f, 12.8f);
                    path.lineTo(12.0f, 17.0f);
                    path.lineTo(19.6f, 12.8f);
                    c.drawPath(path, st);
                    path.reset();
                    path.moveTo(6.0f, 16.6f);
                    path.lineTo(12.0f, 19.9f);
                    path.lineTo(18.0f, 16.6f);
                    stThin.setColor((col & 0x00FFFFFF) | 0xA6000000);
                    c.drawPath(path, stThin);
                    break;

                case LAYERS:
                    // Twin overlapping floating glass window tiles symbolizing Display over apps
                    rf.set(4.0f, 4.6f, 15.6f, 15.2f);
                    c.drawRoundRect(rf, 3.0f, 3.0f, stThin);
                    rf.set(8.4f, 8.8f, 20.0f, 19.4f);
                    c.drawRoundRect(rf, 3.0f, 3.0f, soft);
                    c.drawRoundRect(rf, 3.0f, 3.0f, st);
                    break;

                case APPS:
                    float gr = 2.3f;
                    rf.set(3.8f, 3.8f, 10.6f, 10.6f);
                    c.drawRoundRect(rf, gr, gr, soft);
                    c.drawRoundRect(rf, gr, gr, st);
                    rf.set(13.4f, 3.8f, 20.2f, 10.6f);
                    c.drawRoundRect(rf, gr, gr, soft);
                    c.drawRoundRect(rf, gr, gr, st);
                    rf.set(3.8f, 13.4f, 10.6f, 20.2f);
                    c.drawRoundRect(rf, gr, gr, soft);
                    c.drawRoundRect(rf, gr, gr, st);
                    rf.set(13.4f, 13.4f, 20.2f, 20.2f);
                    c.drawRoundRect(rf, gr, gr, fl);
                    break;

                case WINDOW_PREVIEW:
                    rf.set(3.6f, 5.0f, 20.4f, 19.0f);
                    c.drawRoundRect(rf, 3.8f, 3.8f, soft);
                    c.drawRoundRect(rf, 3.8f, 3.8f, st);
                    rf.set(9.0f, 7.6f, 15.0f, 9.2f);
                    c.drawRoundRect(rf, 0.8f, 0.8f, fl);
                    break;

                case DOWNLOAD:
                    c.drawLine(12.0f, 4.4f, 12.0f, 14.6f, st);
                    path.moveTo(8.1f, 10.9f);
                    path.lineTo(12.0f, 14.9f);
                    path.lineTo(15.9f, 10.9f);
                    c.drawPath(path, st);
                    path.reset();
                    path.moveTo(4.8f, 15.2f);
                    path.lineTo(4.8f, 17.0f);
                    path.quadTo(4.8f, 19.2f, 7.0f, 19.2f);
                    path.lineTo(17.0f, 19.2f);
                    path.quadTo(19.2f, 19.2f, 19.2f, 17.0f);
                    path.lineTo(19.2f, 15.2f);
                    c.drawPath(path, st);
                    break;
            }
            c.restore();
        }
    }
}
