package com.local.oneedge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.SeekBar;

/** Visual design tokens, custom 24x24 optical vector glyphs, and minimalist controls for Aurora Float. */
public final class UiKit {
    public static final int BG           = 0xFF0B0D11;
    public static final int SURFACE      = 0xFF13161C;
    public static final int SURFACE_HIGH = 0xFF1C2029;
    public static final int SEG_ACTIVE   = 0xFF282E3A;
    public static final int DOCK_BG      = 0xEB12151B;
    public static final int HEADER_BG    = 0xF7161920;
    public static final int POPOVER_BG   = 0xF51D222C;
    public static final int WIN_BG       = 0xFF101217;

    // Restrained glacial aurora accents
    public static final int AURORA       = 0xFF6CE5D5;
    public static final int AURORA_SOFT  = 0x226CE5D5;
    public static final int AURORA_BLUE  = 0xFF5BC8F5;
    public static final int AURORA_VIO   = 0xFF8C82FF;
    public static final int PILL         = 0xFFBCC5D3;

    public static final int OK           = 0xFF68D39B;
    public static final int WARN         = 0xFFE9B468;
    public static final int DANGER       = 0xFFEA7F7F;
    public static final int DANGER_FILL  = 0x38EA7F7F;

    public static final int TEXT         = 0xFFEEF1F6;
    public static final int TEXT_DIM     = 0xFF8C94A3;
    public static final int TEXT_MUTED   = 0xFF5D6573;
    public static final int HAIRLINE     = 0x15FFFFFF;
    public static final int BORDER_DOCK  = 0x24FFFFFF;
    public static final int BORDER_WIN   = 0x33FFFFFF;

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

    /** Thin dark track and crisp matte thumb matching obsidian UI surfaces. */
    public static void styleSeekBar(Context ctx, SeekBar sb) {
        sb.setSplitTrack(false);
        sb.setProgressTintList(ColorStateList.valueOf(AURORA));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF2B313E));
        sb.setProgressBackgroundTintMode(PorterDuff.Mode.SRC_IN);
        int thumbSz = dp(ctx, 16);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(thumbSz, thumbSz);
        thumb.setColor(0xFFF3F6FA);
        thumb.setStroke(dp(ctx, 1.5f), 0x400B0D11);
        sb.setThumb(thumb);
        sb.setThumbOffset(thumbSz / 2);
        sb.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6));
    }

    /** Subtle radial top wash inspired by the aurora sky without loud neon glow. */
    public static final class AuroraBackdrop extends View {
        private final Paint p1 = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint p2 = new Paint(Paint.ANTI_ALIAS_FLAG);

        public AuroraBackdrop(Context ctx) {
            super(ctx);
            setClickable(false);
            setFocusable(false);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            if (w <= 0 || h <= 0) return;
            p1.setShader(new android.graphics.RadialGradient(
                    w * 0.22f, -h * 0.10f, w * 0.72f,
                    new int[]{0x224CE8C8, 0x0A4CC9F0, 0x000B0D11},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            p2.setShader(new android.graphics.RadialGradient(
                    w * 0.84f, h * 0.04f, w * 0.58f,
                    new int[]{0x1D8B80FF, 0x000B0D11},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), p1);
            c.drawRect(0, 0, getWidth(), getHeight(), p2);
        }
    }

    /** Circular frosted bubble ring with a fine diagonal aurora gradient edge. */
    public static final class BubbleChromeView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean hot;

        public BubbleChromeView(Context ctx) {
            super(ctx);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(0xF2141820);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dpf(ctx, 1.8f));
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
                        0, 0, w, h,
                        new int[]{AURORA, AURORA_BLUE, AURORA_VIO},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float r = Math.min(cx, cy) - ring.getStrokeWidth() * 0.7f;
            c.drawCircle(cx, cy, r, fill);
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

    /** Tactile sliding pill switch with crisp spring-like deceleration. */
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
            anim.setDuration(170);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                frac = (Float) a.getAnimatedValue();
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
            track.setColor(blend(0xFF252A35, AURORA, frac));
            c.drawRoundRect(rect, r, r, track);
            stroke.setColor(blend(0x28FFFFFF, 0x00FFFFFF, frac));
            c.drawRoundRect(rect, r, r, stroke);

            float pad = dpf(getContext(), 3.2f);
            float kr = r - pad;
            float kx = pad + kr + frac * (w - 2f * (pad + kr));
            knob.setColor(blend(0xFFB5BDCB, 0xFF0A1417, frac));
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

    public static void addPressFeedback(View v) {
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.92f).scaleY(0.92f).alpha(0.72f).setDuration(70).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start();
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

    /**
     * Hand-crafted 24x24 viewport vector icons drawn cleanly with rounded caps,
     * consistent optical weight, and subtle press highlight pills.
     */
    public static final class GlyphView extends View {
        private final Glyph glyph;
        private final Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fl = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rf = new RectF();
        private float iconSizeDp;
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
            fl.setStyle(Paint.Style.FILL);

            if (interactive) {
                setClickable(true);
                pressBg = 0x1FFFFFFF;
                setOnTouchListener((v, ev) -> {
                    int a = ev.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) {
                        pressed = true;
                        v.setScaleX(0.90f);
                        v.setScaleY(0.90f);
                        invalidate();
                    } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                        pressed = false;
                        v.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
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
                float pr = Math.min(w, h) * 0.40f;
                c.drawCircle(w * 0.5f, h * 0.5f, pr, fl);
            }

            float box = dpf(getContext(), iconSizeDp);
            float scale = box / 24f;
            int col = pressed ? pressTint : tint;
            st.setColor(col);
            fl.setColor(col);

            c.save();
            c.translate((w - box) * 0.5f, (h - box) * 0.5f);
            c.scale(scale, scale);

            path.reset();
            switch (glyph) {
                case BACK:
                    // Balanced curved-tip left chevron
                    st.setStrokeWidth(2.0f);
                    path.moveTo(14.8f, 6.2f);
                    path.lineTo(9.0f, 12.0f);
                    path.lineTo(14.8f, 17.8f);
                    c.drawPath(path, st);
                    break;

                case ROTATE:
                    // Crisp open orbit + docked rounded frame aspect flip arrow
                    st.setStrokeWidth(1.85f);
                    rf.set(4.6f, 4.6f, 19.4f, 19.4f);
                    c.drawArc(rf, -42f, 268f, false, st);
                    path.moveTo(16.6f, 5.2f);
                    path.lineTo(20.1f, 6.4f);
                    path.lineTo(19.0f, 10.0f);
                    c.drawPath(path, st);
                    break;

                case MINIMIZE_PIP:
                    // Refined rounded window shell with soft tint + folded-in mini pill badge
                    st.setStrokeWidth(1.75f);
                    fl.setColor((col & 0x00FFFFFF) | 0x20000000);
                    rf.set(3.2f, 4.5f, 20.8f, 19.5f);
                    c.drawRoundRect(rf, 3.6f, 3.6f, fl);
                    c.drawRoundRect(rf, 3.6f, 3.6f, st);
                    // Delicate inward diagonal arrow toward bottom-right pill
                    st.setStrokeWidth(1.65f);
                    c.drawLine(7.4f, 8.6f, 11.2f, 12.0f, st);
                    path.moveTo(8.5f, 12.2f);
                    path.lineTo(11.4f, 12.2f);
                    path.lineTo(11.4f, 9.4f);
                    c.drawPath(path, st);
                    // Solid rounded mini-bubble tile tucked in the corner
                    fl.setColor(col);
                    rf.set(12.3f, 12.2f, 18.6f, 17.2f);
                    c.drawRoundRect(rf, 2.0f, 2.0f, fl);
                    break;

                case EXPAND:
                    // Clean two-corner diagonal expansion mark
                    st.setStrokeWidth(1.9f);
                    path.moveTo(14.2f, 5.0f);
                    path.lineTo(19.0f, 5.0f);
                    path.lineTo(19.0f, 9.8f);
                    path.moveTo(18.6f, 5.4f);
                    path.lineTo(13.6f, 10.4f);
                    path.moveTo(9.8f, 19.0f);
                    path.lineTo(5.0f, 19.0f);
                    path.lineTo(5.0f, 14.2f);
                    path.moveTo(5.4f, 18.6f);
                    path.lineTo(10.4f, 13.6f);
                    c.drawPath(path, st);
                    break;

                case OPACITY:
                    // Precision transparency droplet/split orb
                    st.setStrokeWidth(1.85f);
                    rf.set(4.5f, 4.5f, 19.5f, 19.5f);
                    c.drawOval(rf, st);
                    fl.setColor(col);
                    c.drawArc(rf, -90f, 180f, true, fl);
                    fl.setColor((col & 0x00FFFFFF) | 0x38000000);
                    c.drawArc(rf, 90f, 180f, true, fl);
                    break;

                case CLOSE:
                    // Optically centered compact cross
                    st.setStrokeWidth(2.0f);
                    c.drawLine(7.2f, 7.2f, 16.8f, 16.8f, st);
                    c.drawLine(16.8f, 7.2f, 7.2f, 16.8f, st);
                    break;

                case CHEVRON_RIGHT:
                    st.setStrokeWidth(1.9f);
                    path.moveTo(9.4f, 6.6f);
                    path.lineTo(14.8f, 12.0f);
                    path.lineTo(9.4f, 17.4f);
                    c.drawPath(path, st);
                    break;

                case SEARCH:
                    st.setStrokeWidth(1.9f);
                    c.drawCircle(10.8f, 10.8f, 6.2f, st);
                    c.drawLine(15.5f, 15.5f, 19.5f, 19.5f, st);
                    break;

                case SHIZUKU_LINK:
                    // Dual-node interlocking bridge icon
                    st.setStrokeWidth(1.85f);
                    rf.set(3.5f, 8.2f, 12.6f, 15.8f);
                    c.drawRoundRect(rf, 3.8f, 3.8f, st);
                    rf.set(11.4f, 8.2f, 20.5f, 15.8f);
                    c.drawRoundRect(rf, 3.8f, 3.8f, st);
                    break;

                case LAYERS:
                    // Clean stacked floating sheets
                    st.setStrokeWidth(1.8f);
                    fl.setColor((col & 0x00FFFFFF) | 0x20000000);
                    path.moveTo(12.0f, 4.2f);
                    path.lineTo(20.0f, 8.8f);
                    path.lineTo(12.0f, 13.4f);
                    path.lineTo(4.0f, 8.8f);
                    path.close();
                    c.drawPath(path, fl);
                    c.drawPath(path, st);
                    path.reset();
                    path.moveTo(4.6f, 13.2f);
                    path.lineTo(12.0f, 17.4f);
                    path.lineTo(19.4f, 13.2f);
                    c.drawPath(path, st);
                    break;

                case APPS:
                    // Soft 2x2 rounded squircle tiles with highlighted bottom-right tile
                    st.setStrokeWidth(1.75f);
                    rf.set(4.0f, 4.0f, 10.4f, 10.4f);
                    c.drawRoundRect(rf, 2.3f, 2.3f, st);
                    rf.set(13.6f, 4.0f, 20.0f, 10.4f);
                    c.drawRoundRect(rf, 2.3f, 2.3f, st);
                    rf.set(4.0f, 13.6f, 10.4f, 20.0f);
                    c.drawRoundRect(rf, 2.3f, 2.3f, st);
                    fl.setColor(AURORA);
                    rf.set(13.2f, 13.2f, 20.4f, 20.4f);
                    c.drawRoundRect(rf, 2.5f, 2.5f, fl);
                    break;

                case WINDOW_PREVIEW:
                    // Clean elevated browser/window tile with top pill
                    st.setStrokeWidth(1.75f);
                    fl.setColor((col & 0x00FFFFFF) | 0x1A000000);
                    rf.set(3.5f, 5.0f, 20.5f, 19.0f);
                    c.drawRoundRect(rf, 3.6f, 3.6f, fl);
                    c.drawRoundRect(rf, 3.6f, 3.6f, st);
                    fl.setColor(col);
                    rf.set(9.2f, 7.6f, 14.8f, 9.2f);
                    c.drawRoundRect(rf, 0.8f, 0.8f, fl);
                    break;

                case DOWNLOAD:
                    st.setStrokeWidth(1.85f);
                    c.drawLine(12.0f, 4.5f, 12.0f, 14.8f, st);
                    path.reset();
                    path.moveTo(8.0f, 11.0f);
                    path.lineTo(12.0f, 15.2f);
                    path.lineTo(16.0f, 11.0f);
                    c.drawPath(path, st);
                    path.reset();
                    path.moveTo(5.0f, 16.5f);
                    path.lineTo(5.0f, 18.0f);
                    path.quadTo(5.0f, 19.5f, 6.6f, 19.5f);
                    path.lineTo(17.4f, 19.5f);
                    path.quadTo(19.0f, 19.5f, 19.0f, 18.0f);
                    path.lineTo(19.0f, 16.5f);
                    c.drawPath(path, st);
                    break;
            }
            c.restore();
        }
    }
}
