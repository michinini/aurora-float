package com.local.oneedge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Floating pop-up window backed by a Shizuku VirtualDisplay.
 * Uses a zero-copy OPAQUE SurfaceView by default (optional TextureView fallback),
 * dedicated minimize-to-bubble button with drag-down dismiss, independent one-finger
 * edge/corner resizing committed on release, and full app force-stop on close.
 */
public final class FloatingWindow {
    public interface Listener {
        void onClosed(FloatingWindow win);
        void onFocusRequested(FloatingWindow win);
    }

    private static final int EDGE_LEFT   = 1;
    private static final int EDGE_RIGHT  = 2;
    private static final int EDGE_BOTTOM = 4;
    private static final int MAX_PTRS    = 10;
    private static final long MOVE_MIN_INTERVAL_MS = 12L;

    private final Context ctx;
    private final WindowManager wm;
    private final Prefs prefs;
    private final AgentProtocol.Client agent;
    private final Listener listener;
    private final String pkg;
    private final String activity;
    private final Drawable appIcon;
    private final boolean useHwc;

    private final int headerH;
    private final int gripH;
    private final int chromeH;
    private final int cornerRadius;
    private final int minW;
    private final int minH;
    private int savedPortraitW;
    private int savedPortraitH;

    private final MotionEvent.PointerProperties[][] propsPool = new MotionEvent.PointerProperties[MAX_PTRS + 1][];
    private final MotionEvent.PointerCoords[][] coordsPool = new MotionEvent.PointerCoords[MAX_PTRS + 1][];
    private long lastMoveSentMs = 0L;

    private WindowManager.LayoutParams lp;
    private FrameLayout root;
    private FrameLayout headerView;
    private FrameLayout bottomGripView;
    private SurfaceView surfaceView;
    private TextureView textureView;
    private SurfaceTexture activeSt;
    private Surface localTextureSurface;
    private FrameBorderOverlay borderOverlay;
    private LinearLayout actionPopup;
    private LinearLayout opacityBar;
    private TextView ratio916Btn, ratio919Btn, ratio169Btn;
    private TextView sizeChip;
    private View pillHandle;

    private FrameLayout bubbleView;
    private UiKit.BubbleChromeView bubbleChrome;
    private WindowManager.LayoutParams bubbleLp;
    private FrameLayout dismissView;
    private UiKit.GlyphView dismissGlyph;

    private volatile int displayId = -1;
    private int vdW;
    private int vdH;
    private int vdDpi;
    private int savedX;
    private int savedY;
    private float windowAlpha = 1.0f;
    private boolean minimized = false;
    private volatile boolean closed = false;
    private boolean attached = false;

    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private java.util.concurrent.ScheduledExecutorService watchExec;
    private long displayCreatedMs = 0L;
    private boolean everSawTask = false;
    private int emptyPolls = 0;

    public FloatingWindow(Context ctx, WindowManager wm, Prefs prefs, AgentProtocol.Client agent,
                          String pkg, String activity, Drawable appIcon, int offsetIndex, Listener listener) {
        this.ctx = ctx;
        this.wm = wm;
        this.prefs = prefs;
        this.agent = agent;
        this.pkg = pkg;
        this.activity = activity;
        this.appIcon = appIcon;
        this.listener = listener;
        this.useHwc = prefs.useHwcSurfaceView();

        for (int c = 1; c <= MAX_PTRS; c++) {
            propsPool[c] = new MotionEvent.PointerProperties[c];
            coordsPool[c] = new MotionEvent.PointerCoords[c];
            for (int i = 0; i < c; i++) {
                propsPool[c][i] = new MotionEvent.PointerProperties();
                coordsPool[c][i] = new MotionEvent.PointerCoords();
            }
        }

        this.headerH = UiKit.dp(ctx, 34);
        this.gripH = UiKit.dp(ctx, 16);
        this.chromeH = this.headerH + this.gripH;
        this.cornerRadius = UiKit.dp(ctx, 16);
        this.minW = UiKit.dp(ctx, 162);
        this.minH = UiKit.dp(ctx, 156);

        int sw = screenW();
        int sh = screenH();
        int shortScr = Math.min(sw, sh);
        int longScr = Math.max(sw, sh);
        int defPortW = clamp((int) (shortScr * 0.62f), minW, (int) (sw * 0.92f));
        int defPortH = clamp(Math.round(defPortW * (17f / 9f)) + chromeH, minH, (int) (longScr * 0.64f));
        int savedW = prefs.getLastWinW();
        int savedH = prefs.getLastWinH();
        int initW = savedW >= minW ? Math.min(savedW, (int) (sw * 0.94f)) : defPortW;
        int initH = savedH >= minH ? Math.min(savedH, (int) (sh * 0.86f)) : Math.min(defPortH, (int) (sh * 0.84f));
        this.savedPortraitW = initW <= initH ? initW : defPortW;
        this.savedPortraitH = initW <= initH ? initH : defPortH;

        int step = UiKit.dp(ctx, 18) * (offsetIndex % 3);
        int initX = Math.max(UiKit.dp(ctx, 8), (sw - initW) / 2 + step - UiKit.dp(ctx, 10));
        int initY = Math.max(statusBarH() + UiKit.dp(ctx, 12), (sh - initH) / 3 + step);

        lp = new WindowManager.LayoutParams(
                initW, initH,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_SPLIT_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.windowAnimations = 0;
        lp.x = initX;
        lp.y = initY;

        buildWindowView();
    }

    public String getPackageName() { return pkg; }
    public boolean isClosed() { return closed; }
    public boolean isMinimized() { return minimized; }
    public boolean isVisibleWindow() { return !closed && attached && !minimized; }

    public boolean overlaps(FloatingWindow other) {
        if (other == null || other == this || !isVisibleWindow() || !other.isVisibleWindow()) return false;
        return lp.x < other.lp.x + other.lp.width
                && lp.x + lp.width > other.lp.x
                && lp.y < other.lp.y + other.lp.height
                && lp.y + lp.height > other.lp.y;
    }

    public void show() {
        if (closed || attached) return;
        wm.addView(root, lp);
        attached = true;
        if (useHwc) {
            applyWindowAlpha(windowAlpha);
        } else {
            root.setScaleX(0.94f);
            root.setScaleY(0.94f);
            root.setAlpha(0f);
            root.animate().scaleX(1f).scaleY(1f).alpha(windowAlpha).setDuration(140).start();
        }
    }

    public void bringToFront() {
        if (closed) return;
        if (minimized) {
            restoreFromBubble();
            return;
        }
        if (attached) {
            try {
                wm.removeViewImmediate(root);
                wm.addView(root, lp);
            } catch (Throwable ignored) {}
        }
    }

    public void clampToScreen() {
        if (closed) return;
        int sw = screenW();
        int sh = screenH();
        lp.width = Math.max(minW, Math.min(lp.width, (int) (sw * 0.96f)));
        lp.height = Math.max(minH, Math.min(lp.height, (int) (sh * 0.88f)));
        if (minimized) {
            savedX = Math.max(-lp.width / 2, Math.min(savedX, sw - lp.width / 2));
            savedY = Math.max(statusBarH(), Math.min(savedY, sh - headerH - UiKit.dp(ctx, 20)));
            lp.x = offscreenX();
            lp.y = savedY;
        } else {
            lp.x = Math.max(-lp.width / 2, Math.min(lp.x, sw - lp.width / 2));
            lp.y = Math.max(statusBarH(), Math.min(lp.y, sh - headerH - UiKit.dp(ctx, 20)));
        }
        if (attached) {
            wm.updateViewLayout(root, lp);
            applyVirtualDisplaySize();
        }
        if (minimized && bubbleView != null && bubbleLp != null) {
            bubbleLp.x = clamp(bubbleLp.x, 0, sw - bubbleLp.width);
            bubbleLp.y = clamp(bubbleLp.y, statusBarH(), sh - bubbleLp.height);
            wm.updateViewLayout(bubbleView, bubbleLp);
        }
    }

    public void updateScaleAndDpi() {
        if (!closed && displayId > 0) {
            applyVirtualDisplaySize(true);
        }
    }

    /** Closes the window and terminates the running app completely. */
    public void close() {
        close(true);
    }

    private void close(boolean forceStopApp) {
        if (closed) return;
        closed = true;
        stopTaskWatchdog();
        hideDismissTarget();
        removeBubble();
        if (attached) {
            try { wm.removeViewImmediate(root); } catch (Throwable ignored) {}
            attached = false;
        }
        if (displayId > 0) {
            int did = displayId;
            displayId = -1;
            agent.releaseDisplay(did, pkg, forceStopApp);
        }
        releaseLocalTextureSurface();
        listener.onClosed(this);
    }

    /** Computes logical height in dp for near-square windows while staying in SCREENLAYOUT_SIZE_NORMAL. */
    private static float computeSquareTargetHeightDp(float aspect, float userScale) {
        float t = aspect <= 1.25f ? 1f : (1.50f - aspect) / 0.25f;
        float baseH = 390f + t * 175f; // up to ~565 dp logical height at density 200
        float targetH = clamp(Math.round(baseH * userScale), 340, 720);
        float estShort = Math.min(targetH, targetH * aspect);
        float estLong = Math.max(targetH, targetH * aspect);
        if (estShort >= 478f && estLong >= 634f) {
            targetH = Math.max(474f, 632f / Math.max(aspect, 1f / aspect));
        }
        return targetH;
    }

    /**
     * Returns {bufferW, bufferH, densityDpi} keeping aspect exact and phone-scaled in auto-fit mode.
     * When lockedDpi > 0, preserves densityDpi exactly so resizing never dispatches CONFIG_DENSITY
     * and forces apps like TikTok to recreate their Activity and restart video playback.
     */
    private int[] computeVirtualMetrics(int bodyW, int bodyH) {
        return computeVirtualMetrics(bodyW, bodyH, 0);
    }

    private int[] computeVirtualMetrics(int bodyW, int bodyH, int lockedDpi) {
        int safeW = Math.max(140, bodyW);
        int safeH = Math.max(140, bodyH);
        int scalePct = prefs.getRenderScalePct();
        if (!prefs.isAutoFit()) {
            float scale = scalePct / 100f;
            int bw = clamp(Math.round(safeW * scale), 140, 2400) & ~1;
            int bh = clamp(Math.round(safeH * scale), 140, 2400) & ~1;
            int dpi = lockedDpi > 0 ? lockedDpi : clamp(Math.round(prefs.getWindowDpi() * scale), 96, 420);
            return new int[]{bw, bh, dpi};
        }
        int maxLong = scalePct >= 95 ? 1680 : 1280;
        float userScale = 200f / prefs.getWindowDpi();
        if (lockedDpi > 0) {
            float aspect = (float) safeW / safeH;
            if (vdW > 0 && vdH > 0) {
                if (vdW <= vdH && aspect > 1.0f && aspect <= 1.06f) aspect = 1.0f;
                else if (vdW > vdH && aspect < 1.0f && aspect >= 0.94f) aspect = 1.01f;
            }
            float pxPerDp = lockedDpi / 160f;
            int bw, bh;
            if (aspect > 0.72f && aspect < 1.50f) {
                float targetH = computeSquareTargetHeightDp(aspect, userScale);
                bh = Math.round(targetH * pxPerDp);
                bw = Math.round(bh * aspect);
            } else {
                int refShortDp = clamp(Math.round(390f * userScale), 280, 540);
                int shortPx = Math.round(refShortDp * pxPerDp);
                if (aspect <= 1f) {
                    bw = shortPx;
                    bh = Math.round(shortPx / aspect);
                } else {
                    bh = shortPx;
                    bw = Math.round(shortPx * aspect);
                }
            }
            int longDim = Math.max(bw, bh);
            if (longDim > maxLong) {
                float down = (float) maxLong / longDim;
                bw = Math.round(bw * down);
                bh = Math.round(bh * down);
            }
            bw = clamp(bw, 140, 2400) & ~1;
            bh = clamp(bh, 140, 2400) & ~1;
            return new int[]{bw, bh, lockedDpi};
        }
        int shortView = Math.min(safeW, safeH);
        int targetShort = scalePct <= 60 ? 324 : (scalePct < 95 ? 420 : clamp(shortView, 480, 720));
        float factor = (float) targetShort / shortView;
        int bw = Math.round(safeW * factor);
        int bh = Math.round(safeH * factor);
        int longDim = Math.max(bw, bh);
        if (longDim > maxLong) {
            float down = (float) maxLong / longDim;
            bw = Math.round(bw * down);
            bh = Math.round(bh * down);
        }
        bw = clamp(bw, 140, 2400) & ~1;
        bh = clamp(bh, 140, 2400) & ~1;
        int finalShort = Math.min(bw, bh);
        float aspect = (float) bw / Math.max(1, bh);
        int dpi;
        if (aspect > 0.72f && aspect < 1.50f) {
            float targetH = computeSquareTargetHeightDp(aspect, userScale);
            dpi = clamp(Math.round(bh * 160f / targetH), 96, 420);
            // If 60% scale hits the 96 dpi floor, bump the buffer gently so text stays readable and spacious
            int neededH = Math.round(targetH * 104f / 160f);
            if (bh < neededH && scalePct < 95) {
                float up = (float) neededH / bh;
                int nbw = clamp(Math.round(bw * up), 140, 1280) & ~1;
                int nbh = clamp(Math.round(bh * up), 140, 1280) & ~1;
                bw = nbw;
                bh = nbh;
                dpi = clamp(Math.round(bh * 160f / targetH), 96, 420);
            }
        } else {
            // Portrait (9:16 / 9:19) or true landscape video (16:9): match real smartphone short side (~390 dp)
            int refShortDp = clamp(Math.round(390f * userScale), 280, 540);
            dpi = clamp(Math.round(finalShort * 160f / refShortDp), 96, 420);
        }
        return new int[]{bw, bh, dpi};
    }

    private void attachOrCreateDisplay(Surface surface, int viewW, int viewH) {
        int prevW = vdW, prevH = vdH, prevDpi = vdDpi;
        int bw, bh, dpi;
        if (displayId > 0 && prevW > 0 && prevH > 0 && prevDpi > 0) {
            bw = prevW;
            bh = prevH;
            dpi = prevDpi;
        } else {
            int[] m = computeVirtualMetrics(viewW, viewH, 0);
            bw = m[0];
            bh = m[1];
            dpi = m[2];
        }
        vdW = bw;
        vdH = bh;
        vdDpi = dpi;
        if (useHwc && surfaceView != null) {
            surfaceView.getHolder().setFixedSize(bw, bh);
            applyHwcAlpha(minimized ? 0f : windowAlpha);
        } else if (activeSt != null) {
            try { activeSt.setDefaultBufferSize(bw, bh); } catch (Throwable ignored) {}
        }
        if (displayId < 0) {
            int created = agent.createDisplay(pkg, bw, bh, dpi, prefs.getTargetFps(), surface);
            if (created > 0) {
                displayId = created;
                agent.launchApp(displayId, pkg, activity);
                startTaskWatchdog();
            } else {
                Toast.makeText(ctx, "Could not start display. Check Shizuku.", Toast.LENGTH_SHORT).show();
                close(false);
            }
        } else {
            agent.setSurface(displayId, surface);
            if (bw != prevW || bh != prevH || dpi != prevDpi) {
                agent.resizeDisplay(displayId, bw, bh, dpi);
            }
        }
    }

    private void startTaskWatchdog() {
        stopTaskWatchdog();
        displayCreatedMs = android.os.SystemClock.uptimeMillis();
        everSawTask = false;
        emptyPolls = 0;
        java.util.concurrent.ScheduledExecutorService exec =
                java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "aurora-task-watch");
                    t.setDaemon(true);
                    return t;
                });
        watchExec = exec;
        exec.scheduleWithFixedDelay(() -> {
            try {
                int did = displayId;
                if (closed || did <= 0) return;
                int st = agent.hasLiveTask(did);
                if (st == 1) {
                    everSawTask = true;
                    emptyPolls = 0;
                } else if (st == 0) {
                    emptyPolls++;
                    long age = android.os.SystemClock.uptimeMillis() - displayCreatedMs;
                    if ((everSawTask && emptyPolls >= 2) || (!everSawTask && age >= 7000L && emptyPolls >= 2)) {
                        mainHandler.post(() -> close(false));
                    }
                }
            } catch (Throwable ignored) {}
        }, 2500L, 900L, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void stopTaskWatchdog() {
        java.util.concurrent.ScheduledExecutorService exec = watchExec;
        watchExec = null;
        if (exec != null) {
            try { exec.shutdownNow(); } catch (Throwable ignored) {}
        }
    }

    private void buildWindowView() {
        root = new FrameLayout(ctx);
        root.setBackgroundColor(useHwc ? Color.TRANSPARENT : UiKit.WIN_BG);
        root.setElevation(0f);
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadius);
            }
        });
        root.setClipToOutline(true);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        headerView = buildHeader();
        col.addView(headerView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, headerH));

        View displayView = useHwc ? buildSurfaceViewBody() : buildTextureViewBody();
        displayView.setOnTouchListener(this::handleDisplayTouch);
        col.addView(displayView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Slim bottom grip sits below the app surface so playback scrubbers remain untouched
        bottomGripView = new FrameLayout(ctx);
        bottomGripView.setBackgroundColor(UiKit.HEADER_BG);
        View gripDash = new View(ctx);
        gripDash.setBackground(UiKit.roundRect(0x42D4DCE8, UiKit.dpf(ctx, 2)));
        FrameLayout.LayoutParams gdLp = new FrameLayout.LayoutParams(UiKit.dp(ctx, 32), UiKit.dp(ctx, 2.2f));
        gdLp.gravity = Gravity.CENTER;
        bottomGripView.addView(gripDash, gdLp);
        bottomGripView.setOnTouchListener(new ResizeTouchListener(EDGE_BOTTOM));
        col.addView(bottomGripView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, gripH));

        root.addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        actionPopup = buildActionPopup();
        FrameLayout.LayoutParams apLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        apLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        apLp.topMargin = headerH + UiKit.dp(ctx, 5);
        actionPopup.setVisibility(View.GONE);
        root.addView(actionPopup, apLp);

        opacityBar = buildOpacityBar();
        FrameLayout.LayoutParams opLp = new FrameLayout.LayoutParams(
                Math.min(UiKit.dp(ctx, 196), lp.width - UiKit.dp(ctx, 16)),
                FrameLayout.LayoutParams.WRAP_CONTENT);
        opLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        opLp.topMargin = headerH + UiKit.dp(ctx, 76);
        opacityBar.setVisibility(View.GONE);
        root.addView(opacityBar, opLp);

        sizeChip = new TextView(ctx);
        sizeChip.setTextColor(UiKit.TEXT);
        sizeChip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 11f);
        sizeChip.setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 4), UiKit.dp(ctx, 10), UiKit.dp(ctx, 4));
        sizeChip.setBackground(UiKit.roundRectStroke(0xE6141820, UiKit.dpf(ctx, 12), UiKit.dp(ctx, 1), UiKit.AURORA));
        sizeChip.setVisibility(View.GONE);
        FrameLayout.LayoutParams chipLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        chipLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        chipLp.topMargin = headerH + UiKit.dp(ctx, 10);
        root.addView(sizeChip, chipLp);

        addResizeHandles();

        borderOverlay = new FrameBorderOverlay(ctx, cornerRadius);
        root.addView(borderOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private View buildSurfaceViewBody() {
        surfaceView = new SurfaceView(ctx);
        int[] initM = computeVirtualMetrics(lp.width, lp.height - chromeH);
        SurfaceHolder holder = surfaceView.getHolder();
        holder.setFormat(PixelFormat.OPAQUE);
        holder.setFixedSize(initM[0], initM[1]);
        holder.addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder h) {
                int vw = surfaceView.getWidth() > 0 ? surfaceView.getWidth() : lp.width;
                int vh = surfaceView.getHeight() > 0 ? surfaceView.getHeight() : (lp.height - chromeH);
                attachOrCreateDisplay(h.getSurface(), vw, vh);
            }

            @Override
            public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {
                applyHwcAlpha(minimized ? 0f : windowAlpha);
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder h) {
                if (displayId > 0 && !closed) {
                    agent.setSurface(displayId, null);
                }
            }
        });
        return surfaceView;
    }

    private View buildTextureViewBody() {
        textureView = new TextureView(ctx);
        textureView.setOpaque(windowAlpha >= 0.99f);
        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
                activeSt = st;
                releaseLocalTextureSurface();
                int[] m = computeVirtualMetrics(width, height);
                st.setDefaultBufferSize(m[0], m[1]);
                localTextureSurface = new Surface(st);
                attachOrCreateDisplay(localTextureSurface, width, height);
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
                activeSt = st;
                if (vdW > 0 && vdH > 0) {
                    try { st.setDefaultBufferSize(vdW, vdH); } catch (Throwable ignored) {}
                }
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                if (displayId > 0 && !closed) {
                    agent.setSurface(displayId, null);
                }
                releaseLocalTextureSurface();
                activeSt = null;
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        return textureView;
    }

    private boolean handleDisplayTouch(View v, MotionEvent ev) {
        if (closed || displayId < 0) return false;
        int actionMasked = ev.getActionMasked();
        if (actionMasked == MotionEvent.ACTION_DOWN) {
            hideActionMenus();
            lastMoveSentMs = 0L;
        } else if (actionMasked == MotionEvent.ACTION_MOVE) {
            long t = ev.getEventTime();
            if (t - lastMoveSentMs < MOVE_MIN_INTERVAL_MS) return true;
            lastMoveSentMs = t;
        }
        int vw = v.getWidth();
        int vh = v.getHeight();
        if (vw <= 0 || vh <= 0 || vdW <= 0 || vdH <= 0) return true;
        MotionEvent mapped = mapMotionEvent(ev, (float) vdW / vw, (float) vdH / vh);
        if (mapped == null) return true;
        try {
            agent.injectMotion(displayId, mapped);
        } finally {
            mapped.recycle();
        }
        return true;
    }

    private void applyWindowAlpha(float alpha) {
        windowAlpha = alpha;
        if (!minimized) {
            applyRenderedAlpha(alpha);
        }
    }

    private void applyRenderedAlpha(float alpha) {
        if (useHwc) {
            headerView.setAlpha(alpha);
            bottomGripView.setAlpha(alpha);
            borderOverlay.setAlpha(alpha);
            applyHwcAlpha(alpha);
        } else {
            boolean opaque = alpha >= 0.99f;
            if (textureView != null && textureView.isOpaque() != opaque) {
                textureView.setOpaque(opaque);
            }
            root.setAlpha(alpha);
        }
    }

    private void applyHwcAlpha(float alpha) {
        if (!useHwc || surfaceView == null) return;
        try {
            SurfaceControl sc = surfaceView.getSurfaceControl();
            if (sc != null && sc.isValid()) {
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    tx.setAlpha(sc, alpha).apply();
                }
            }
        } catch (Throwable ignored) {}
    }

    private FrameLayout buildHeader() {
        FrameLayout header = new FrameLayout(ctx);
        header.setBackgroundColor(UiKit.HEADER_BG);

        int btnW = UiKit.dp(ctx, 27);
        int iconTint = 0xFFB9C2D0;

        UiKit.GlyphView backBtn = new UiKit.GlyphView(ctx, UiKit.Glyph.BACK, iconTint, 15.5f, true);
        backBtn.setOnClickListener(v -> {
            if (displayId > 0) agent.injectKey(displayId, KeyEvent.KEYCODE_BACK);
        });
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(btnW, headerH);
        backLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        backLp.leftMargin = UiKit.dp(ctx, 4);
        header.addView(backBtn, backLp);

        UiKit.GlyphView rotBtn = new UiKit.GlyphView(ctx, UiKit.Glyph.ROTATE, iconTint, 14f, true);
        rotBtn.setOnClickListener(v -> toggleOrientation());
        FrameLayout.LayoutParams rotLp = new FrameLayout.LayoutParams(btnW, headerH);
        rotLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        rotLp.leftMargin = UiKit.dp(ctx, 31);
        header.addView(rotBtn, rotLp);

        // Center satin drag pill; tap for opacity, aspect ratio & fullscreen popover
        pillHandle = new View(ctx);
        pillHandle.setBackground(UiKit.roundRect(UiKit.PILL, UiKit.dpf(ctx, 2.5f)));
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(UiKit.dp(ctx, 28), UiKit.dp(ctx, 3.6f));
        pillLp.gravity = Gravity.CENTER;
        header.addView(pillHandle, pillLp);

        // Dedicated collapse-to-bubble button
        UiKit.GlyphView minBtn = new UiKit.GlyphView(ctx, UiKit.Glyph.MINIMIZE_PIP, 0xFFCDEEE9, 15.2f, true)
                .withColors(0x00000000, UiKit.AURORA_SOFT, UiKit.AURORA);
        minBtn.setOnClickListener(v -> minimizeToBubble());
        FrameLayout.LayoutParams minLp = new FrameLayout.LayoutParams(btnW, headerH);
        minLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        minLp.rightMargin = UiKit.dp(ctx, 31);
        header.addView(minBtn, minLp);

        // Close & force-stop app button
        UiKit.GlyphView closeBtn = new UiKit.GlyphView(ctx, UiKit.Glyph.CLOSE, iconTint, 14f, true)
                .withColors(0x00000000, UiKit.DANGER_FILL, UiKit.DANGER);
        closeBtn.setOnClickListener(v -> close(true));
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(btnW, headerH);
        closeLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        closeLp.rightMargin = UiKit.dp(ctx, 4);
        header.addView(closeBtn, closeLp);

        final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        header.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startX, startY;
            boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = ev.getRawX();
                        downRawY = ev.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        dragging = false;
                        pillHandle.setBackground(UiKit.roundRect(UiKit.AURORA, UiKit.dpf(ctx, 2.5f)));
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - downRawX;
                        float dy = ev.getRawY() - downRawY;
                        if (!dragging && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                            dragging = true;
                            hideActionMenus();
                        }
                        if (dragging && attached) {
                            int sw = screenW();
                            int sh = screenH();
                            lp.x = clamp(startX + (int) dx, -lp.width + UiKit.dp(ctx, 64), sw - UiKit.dp(ctx, 64));
                            lp.y = clamp(startY + (int) dy, statusBarH(), sh - headerH - UiKit.dp(ctx, 16));
                            wm.updateViewLayout(root, lp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        pillHandle.setBackground(UiKit.roundRect(UiKit.PILL, UiKit.dpf(ctx, 2.5f)));
                        if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                            if (dragging) {
                                listener.onFocusRequested(FloatingWindow.this);
                            } else {
                                toggleActionPopup();
                                if (actionPopup.getVisibility() == View.VISIBLE) {
                                    listener.onFocusRequested(FloatingWindow.this);
                                }
                            }
                        }
                        return true;
                }
                return false;
            }
        });

        return header;
    }

    private LinearLayout buildActionPopup() {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(UiKit.dp(ctx, 7), UiKit.dp(ctx, 4), UiKit.dp(ctx, 7), UiKit.dp(ctx, 5));
        box.setBackground(UiKit.roundRectStroke(UiKit.POPOVER_BG, UiKit.dpf(ctx, 16), UiKit.dp(ctx, 1), UiKit.BORDER_DOCK));

        LinearLayout iconRow = new LinearLayout(ctx);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconRow.setGravity(Gravity.CENTER);
        int sz = UiKit.dp(ctx, 32);
        UiKit.GlyphView bOp = new UiKit.GlyphView(ctx, UiKit.Glyph.OPACITY, UiKit.TEXT, 16f, true);
        bOp.setOnClickListener(v -> {
            syncPopoverWidth();
            opacityBar.setVisibility(opacityBar.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        });

        UiKit.GlyphView bMin = new UiKit.GlyphView(ctx, UiKit.Glyph.MINIMIZE_PIP, UiKit.TEXT, 16f, true);
        bMin.setOnClickListener(v -> minimizeToBubble());

        UiKit.GlyphView bExp = new UiKit.GlyphView(ctx, UiKit.Glyph.EXPAND, UiKit.AURORA, 15.5f, true)
                .withColors(0x00000000, UiKit.AURORA_SOFT, UiKit.AURORA);
        bExp.setOnClickListener(v -> expandToFullscreen());

        UiKit.GlyphView bClose = new UiKit.GlyphView(ctx, UiKit.Glyph.CLOSE, UiKit.DANGER, 15f, true)
                .withColors(0x00000000, UiKit.DANGER_FILL, UiKit.DANGER);
        bClose.setOnClickListener(v -> close(true));

        for (View b : new View[]{bOp, bMin, bExp, bClose}) {
            iconRow.addView(b, new LinearLayout.LayoutParams(sz, sz));
        }
        // Explicit WRAP_CONTENT width prevents LinearLayout from ignoring iconRow during measure and clipping the close icon
        box.addView(iconRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View sep = new View(ctx);
        sep.setBackgroundColor(UiKit.HAIRLINE);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1);
        sepLp.leftMargin = UiKit.dp(ctx, 6);
        sepLp.rightMargin = UiKit.dp(ctx, 6);
        sepLp.topMargin = UiKit.dp(ctx, 2);
        sepLp.bottomMargin = UiKit.dp(ctx, 3);
        box.addView(sep, sepLp);

        LinearLayout ratioRow = new LinearLayout(ctx);
        ratioRow.setOrientation(LinearLayout.HORIZONTAL);
        ratioRow.setGravity(Gravity.CENTER);
        ratio916Btn = makeRatioChip("9:16", 9f / 16f);
        ratio919Btn = makeRatioChip("9:19", 9f / 19f);
        ratio169Btn = makeRatioChip("16:9", 16f / 9f);
        ratioRow.addView(ratio916Btn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        ratioRow.addView(ratio919Btn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        ratioRow.addView(ratio169Btn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(ratioRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private void syncPopoverWidth() {
        int maxInner = Math.max(UiKit.dp(ctx, 132), lp.width - UiKit.dp(ctx, 16));
        if (opacityBar != null) {
            FrameLayout.LayoutParams opLp = (FrameLayout.LayoutParams) opacityBar.getLayoutParams();
            int target = Math.min(UiKit.dp(ctx, 196), maxInner);
            if (opLp.width != target) {
                opLp.width = target;
                opacityBar.setLayoutParams(opLp);
            }
        }
    }

    private TextView makeRatioChip(String label, float targetWOverH) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 10.5f);
        tv.setSingleLine(true);
        tv.setTextColor(UiKit.TEXT_DIM);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 4), UiKit.dp(ctx, 8), UiKit.dp(ctx, 4));
        UiKit.addPressFeedback(tv);
        tv.setOnClickListener(v -> {
            hideActionMenus();
            snapAspect(targetWOverH);
        });
        return tv;
    }

    private void updateRatioHighlights() {
        if (ratio916Btn == null) return;
        float r = (float) lp.width / Math.max(1, lp.height - chromeH);
        styleRatioChip(ratio916Btn, Math.abs(r - (9f / 16f)) < 0.05f);
        styleRatioChip(ratio919Btn, Math.abs(r - (9f / 19f)) < 0.05f);
        styleRatioChip(ratio169Btn, Math.abs(r - (16f / 9f)) < 0.14f);
    }

    private void styleRatioChip(TextView tv, boolean active) {
        tv.setTextColor(active ? UiKit.AURORA : UiKit.TEXT_DIM);
        tv.setBackground(active ? UiKit.roundRect(UiKit.AURORA_SOFT, UiKit.dpf(ctx, 9)) : null);
    }

    /** Snaps the window body cleanly to wOverH while staying close to the user's current window size. */
    private void snapAspect(float wOverH) {
        if (closed || !attached) return;
        int sw = screenW();
        int sh = screenH();
        int maxW = (int) (sw * 0.94f);
        int maxBodyH = (int) (sh * 0.86f) - chromeH;
        int minBodyH = Math.max(120, minH - chromeH);
        int curW = lp.width;
        int curBodyH = Math.max(minBodyH, lp.height - chromeH);
        int newW, newBodyH;

        if (wOverH < 1f) {
            // Portrait video (9:16 or 9:19): keep current height when already tall, otherwise scale neatly
            int refH = curW <= curBodyH ? curBodyH : savedPortraitH - chromeH;
            newBodyH = clamp(refH, minBodyH, maxBodyH);
            newW = Math.round(newBodyH * wOverH);
            if (newW < minW) {
                newW = minW;
                newBodyH = clamp(Math.round(newW / wOverH), minBodyH, maxBodyH);
                newW = clamp(Math.round(newBodyH * wOverH), minW, maxW);
            } else if (newW > maxW) {
                newW = maxW;
                newBodyH = clamp(Math.round(newW / wOverH), minBodyH, maxBodyH);
            }
            savedPortraitW = newW;
            savedPortraitH = newBodyH + chromeH;
        } else {
            // Landscape video (16:9): fit cleanly within current width or comfortable wide span
            int refW = curW > curBodyH ? curW : (sw < sh ? (int) (sw * 0.92f) : (int) (sw * 0.58f));
            newW = clamp(refW, minW, maxW);
            newBodyH = Math.round(newW / wOverH);
            if (newBodyH < minBodyH) {
                newBodyH = minBodyH;
                newW = clamp(Math.round(newBodyH * wOverH), minW, maxW);
            } else if (newBodyH > maxBodyH) {
                newBodyH = maxBodyH;
                newW = clamp(Math.round(newBodyH * wOverH), minW, maxW);
            }
        }
        int newH = newBodyH + chromeH;
        int cx = lp.x + lp.width / 2;
        lp.width = newW;
        lp.height = newH;
        lp.x = clamp(cx - newW / 2, UiKit.dp(ctx, 6), Math.max(UiKit.dp(ctx, 6), sw - newW - UiKit.dp(ctx, 6)));
        lp.y = clamp(lp.y, statusBarH() + UiKit.dp(ctx, 6), Math.max(statusBarH(), sh - newH - UiKit.dp(ctx, 16)));
        wm.updateViewLayout(root, lp);
        prefs.setLastWinSize(lp.width, lp.height);
        applyVirtualDisplaySize();
    }

    private LinearLayout buildOpacityBar() {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 5), UiKit.dp(ctx, 12), UiKit.dp(ctx, 5));
        box.setBackground(UiKit.roundRectStroke(UiKit.POPOVER_BG, UiKit.dpf(ctx, 16), UiKit.dp(ctx, 1), UiKit.BORDER_DOCK));

        TextView pct = new TextView(ctx);
        pct.setText("100%");
        pct.setTextColor(UiKit.TEXT_DIM);
        pct.setTextSize(11f);
        pct.setMinWidth(UiKit.dp(ctx, 34));
        pct.setGravity(Gravity.END);

        SeekBar sb = new SeekBar(ctx);
        sb.setMax(65);
        sb.setProgress(65);
        UiKit.styleSeekBar(ctx, sb);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int p = 35 + progress;
                applyWindowAlpha(p / 100f);
                pct.setText(p + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        box.addView(sb, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(pct);
        return box;
    }

    private void addResizeHandles() {
        int edgeThick = UiKit.dp(ctx, 9);
        int cornerSize = UiKit.dp(ctx, 21);

        View left = new View(ctx);
        FrameLayout.LayoutParams lLp = new FrameLayout.LayoutParams(edgeThick, FrameLayout.LayoutParams.MATCH_PARENT);
        lLp.gravity = Gravity.START;
        lLp.topMargin = headerH + UiKit.dp(ctx, 4);
        lLp.bottomMargin = cornerSize;
        left.setOnTouchListener(new ResizeTouchListener(EDGE_LEFT));
        root.addView(left, lLp);

        View right = new View(ctx);
        FrameLayout.LayoutParams rLp = new FrameLayout.LayoutParams(edgeThick, FrameLayout.LayoutParams.MATCH_PARENT);
        rLp.gravity = Gravity.END;
        rLp.topMargin = headerH + UiKit.dp(ctx, 4);
        rLp.bottomMargin = cornerSize;
        right.setOnTouchListener(new ResizeTouchListener(EDGE_RIGHT));
        root.addView(right, rLp);

        View bl = new View(ctx);
        FrameLayout.LayoutParams blLp = new FrameLayout.LayoutParams(cornerSize, cornerSize);
        blLp.gravity = Gravity.BOTTOM | Gravity.START;
        bl.setOnTouchListener(new ResizeTouchListener(EDGE_LEFT | EDGE_BOTTOM));
        root.addView(bl, blLp);

        View br = new View(ctx);
        FrameLayout.LayoutParams brLp = new FrameLayout.LayoutParams(cornerSize, cornerSize);
        brLp.gravity = Gravity.BOTTOM | Gravity.END;
        br.setOnTouchListener(new ResizeTouchListener(EDGE_RIGHT | EDGE_BOTTOM));
        root.addView(br, brLp);
    }

    private void toggleOrientation() {
        if (closed || !attached) return;
        int sw = screenW();
        int sh = screenH();
        int bodyW = lp.width;
        int bodyH = lp.height - chromeH;
        int newW, newH;
        if (bodyW <= bodyH) {
            savedPortraitW = lp.width;
            savedPortraitH = lp.height;
            newW = sw < sh ? (int) (sw * 0.94f) : (int) (sw * 0.60f);
            newH = clamp((newW * 9) / 16 + chromeH, minH, (int) (sh * 0.86f));
        } else {
            newW = clamp(savedPortraitW > 0 ? savedPortraitW : (int) (Math.min(sw, sh) * 0.78f), minW, (int) (sw * 0.94f));
            newH = clamp(savedPortraitH > 0 ? savedPortraitH : (int) (Math.max(sw, sh) * 0.54f), minH, (int) (sh * 0.86f));
        }
        int cx = lp.x + lp.width / 2;
        lp.width = newW;
        lp.height = newH;
        lp.x = clamp(cx - newW / 2, UiKit.dp(ctx, 6), Math.max(UiKit.dp(ctx, 6), sw - newW - UiKit.dp(ctx, 6)));
        lp.y = clamp(lp.y, statusBarH() + UiKit.dp(ctx, 6), Math.max(statusBarH(), sh - newH - UiKit.dp(ctx, 16)));
        wm.updateViewLayout(root, lp);
        prefs.setLastWinSize(lp.width, lp.height);
        applyVirtualDisplaySize();
    }

    private final class ResizeTouchListener implements View.OnTouchListener {
        private final int edges;
        private float downX, downY;
        private int startX, startW, startH;

        ResizeTouchListener(int edges) {
            this.edges = edges;
        }

        @Override
        public boolean onTouch(View v, MotionEvent ev) {
            int maxW = (int) (screenW() * 0.96f);
            int maxH = (int) (screenH() * 0.90f);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getRawX();
                    downY = ev.getRawY();
                    startX = lp.x;
                    startW = lp.width;
                    startH = lp.height;
                    hideActionMenus();
                    borderOverlay.setResizing(true);
                    updateSizeChip();
                    sizeChip.setVisibility(View.VISIBLE);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int dx = Math.round(ev.getRawX() - downX);
                    int dy = Math.round(ev.getRawY() - downY);
                    if ((edges & EDGE_RIGHT) != 0) lp.width = clamp(startW + dx, minW, maxW);
                    if ((edges & EDGE_LEFT) != 0) {
                        int nw = clamp(startW - dx, minW, maxW);
                        lp.x = startX + (startW - nw);
                        lp.width = nw;
                    }
                    if ((edges & EDGE_BOTTOM) != 0) lp.height = clamp(startH + dy, minH, maxH);
                    if (attached) wm.updateViewLayout(root, lp);
                    updateSizeChip();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    borderOverlay.setResizing(false);
                    sizeChip.setVisibility(View.GONE);
                    prefs.setLastWinSize(lp.width, lp.height);
                    applyVirtualDisplaySize();
                    return true;
            }
            return false;
        }
    }

    private void updateSizeChip() {
        sizeChip.setText(lp.width + " × " + (lp.height - chromeH));
    }

    private void applyVirtualDisplaySize() {
        applyVirtualDisplaySize(false);
    }

    private void applyVirtualDisplaySize(boolean forceRecalcDpi) {
        if (closed || displayId < 0) return;
        int bodyW = lp.width;
        int bodyH = lp.height - chromeH;
        if (!forceRecalcDpi && prefs.isAutoFit() && vdW > 0 && vdH > 0) {
            float curAspect = (float) vdW / vdH;
            float newAspect = (float) Math.max(140, bodyW) / Math.max(140, bodyH);
            if (Math.abs(newAspect - curAspect) / curAspect < 0.08f) {
                return;
            }
        }
        int[] m = computeVirtualMetrics(bodyW, bodyH, forceRecalcDpi ? 0 : vdDpi);
        int bw = m[0], bh = m[1], dpi = m[2];
        if (bw == vdW && bh == vdH && dpi == vdDpi) return;
        vdW = bw;
        vdH = bh;
        vdDpi = dpi;
        if (useHwc && surfaceView != null) {
            surfaceView.getHolder().setFixedSize(bw, bh);
        } else if (activeSt != null) {
            try { activeSt.setDefaultBufferSize(bw, bh); } catch (Throwable ignored) {}
        }
        agent.resizeDisplay(displayId, bw, bh, dpi);
    }

    private int offscreenX() {
        return Math.max(screenW(), screenH()) + Math.max(lp.width, UiKit.dp(ctx, 320)) + UiKit.dp(ctx, 180);
    }

    private void minimizeToBubble() {
        if (closed || minimized) return;
        hideActionMenus();
        minimized = true;
        savedX = lp.x;
        savedY = lp.y;
        // Park the visible window offscreen instead of removing it so the SurfaceView and VirtualDisplay
        // stay live (STATE_ON), avoiding black flashes, lag, and video playback restarts on restore.
        if (attached) {
            lp.x = offscreenX();
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            lp.alpha = 0f;
            applyRenderedAlpha(0f);
            try { wm.updateViewLayout(root, lp); } catch (Throwable ignored) {}
        }
        int sz = UiKit.dp(ctx, 54);
        bubbleView = new FrameLayout(ctx);
        bubbleChrome = new UiKit.BubbleChromeView(ctx);
        bubbleView.addView(bubbleChrome, new FrameLayout.LayoutParams(sz, sz));

        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(appIcon);
        int iconSz = UiKit.dp(ctx, 32);
        iv.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        iv.setClipToOutline(true);
        FrameLayout.LayoutParams iLp = new FrameLayout.LayoutParams(iconSz, iconSz);
        iLp.gravity = Gravity.CENTER;
        bubbleView.addView(iv, iLp);

        bubbleLp = new WindowManager.LayoutParams(
                sz, sz,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
        );
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.windowAnimations = 0;
        int sw = screenW();
        bubbleLp.x = prefs.isRightSide() ? sw - sz - UiKit.dp(ctx, 10) : UiKit.dp(ctx, 10);
        bubbleLp.y = clamp(savedY, statusBarH() + UiKit.dp(ctx, 16), screenH() - sz - UiKit.dp(ctx, 36));

        final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        final int hitRadius = UiKit.dp(ctx, 56);
        bubbleView.setOnTouchListener(new View.OnTouchListener() {
            float dx0, dy0;
            int sx, sy;
            boolean moved;
            boolean overDismiss;

            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dx0 = ev.getRawX(); dy0 = ev.getRawY();
                        sx = bubbleLp.x; sy = bubbleLp.y;
                        moved = false;
                        overDismiss = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - dx0;
                        float dy = ev.getRawY() - dy0;
                        if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                            moved = true;
                            showDismissTarget();
                        }
                        if (moved && bubbleView != null) {
                            int cw = screenW();
                            int ch = screenH();
                            bubbleLp.x = clamp(sx + (int) dx, 0, cw - sz);
                            bubbleLp.y = clamp(sy + (int) dy, statusBarH(), ch - sz);
                            wm.updateViewLayout(bubbleView, bubbleLp);

                            float bcx = bubbleLp.x + sz * 0.5f;
                            float bcy = bubbleLp.y + sz * 0.5f;
                            float dcx = cw * 0.5f;
                            float dcy = ch - UiKit.dp(ctx, 72);
                            boolean hot = Math.hypot(bcx - dcx, bcy - dcy) <= hitRadius;
                            if (hot != overDismiss) {
                                overDismiss = hot;
                                updateDismissHot(hot);
                                if (hot) tickHaptic();
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        hideDismissTarget();
                        if (!moved && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                            restoreFromBubble();
                        } else if (overDismiss && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                            close(true);
                        } else if (bubbleView != null) {
                            bubbleChrome.setHot(false);
                            bubbleLp.x = (bubbleLp.x + sz / 2 < screenW() / 2)
                                    ? UiKit.dp(ctx, 8)
                                    : screenW() - sz - UiKit.dp(ctx, 8);
                            wm.updateViewLayout(bubbleView, bubbleLp);
                        }
                        return true;
                }
                return false;
            }
        });
        wm.addView(bubbleView, bubbleLp);
    }

    private void showDismissTarget() {
        if (dismissView != null) return;
        int dsz = UiKit.dp(ctx, 52);
        dismissView = new FrameLayout(ctx);
        dismissView.setBackground(UiKit.roundRectStroke(0xD9151921, dsz * 0.5f, UiKit.dp(ctx, 1.2f), UiKit.BORDER_DOCK));
        dismissGlyph = new UiKit.GlyphView(ctx, UiKit.Glyph.CLOSE, UiKit.TEXT_DIM, 18f, false);
        dismissView.addView(dismissGlyph, new FrameLayout.LayoutParams(dsz, dsz));

        WindowManager.LayoutParams dlp = new WindowManager.LayoutParams(
                dsz, dsz,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
        );
        dlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        dlp.y = UiKit.dp(ctx, 46);
        dismissView.setAlpha(0f);
        dismissView.setScaleX(0.8f);
        dismissView.setScaleY(0.8f);
        wm.addView(dismissView, dlp);
        dismissView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(130).start();
    }

    private void updateDismissHot(boolean hot) {
        if (bubbleChrome != null) bubbleChrome.setHot(hot);
        if (dismissView == null) return;
        int dsz = UiKit.dp(ctx, 52);
        dismissView.setBackground(UiKit.roundRectStroke(
                hot ? UiKit.DANGER_FILL : 0xD9151921,
                dsz * 0.5f,
                UiKit.dp(ctx, hot ? 1.6f : 1.2f),
                hot ? UiKit.DANGER : UiKit.BORDER_DOCK
        ));
        dismissGlyph.setTint(hot ? UiKit.DANGER : UiKit.TEXT_DIM);
        dismissView.animate().scaleX(hot ? 1.15f : 1f).scaleY(hot ? 1.15f : 1f).setDuration(100).start();
    }

    private void hideDismissTarget() {
        if (dismissView != null) {
            try { wm.removeViewImmediate(dismissView); } catch (Throwable ignored) {}
            dismissView = null;
            dismissGlyph = null;
        }
    }

    private void restoreFromBubble() {
        if (closed || !minimized) return;
        minimized = false;
        hideDismissTarget();
        removeBubble();
        int sw = screenW();
        int sh = screenH();
        lp.x = clamp(savedX, -lp.width + UiKit.dp(ctx, 64), sw - UiKit.dp(ctx, 64));
        lp.y = clamp(savedY, statusBarH(), sh - headerH - UiKit.dp(ctx, 16));
        lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        lp.alpha = 1f;
        if (attached) {
            try { wm.updateViewLayout(root, lp); } catch (Throwable ignored) {}
            applyRenderedAlpha(windowAlpha);
        } else {
            show();
        }
        listener.onFocusRequested(this);
    }

    private void removeBubble() {
        if (bubbleView != null) {
            try { wm.removeViewImmediate(bubbleView); } catch (Throwable ignored) {}
            bubbleView = null;
            bubbleChrome = null;
        }
    }

    private void expandToFullscreen() {
        if (closed) return;
        int did = displayId;
        displayId = -1;
        if (did > 0) {
            agent.moveToMain(did, pkg, activity);
        }
        close(false);
    }

    private void toggleActionPopup() {
        if (actionPopup.getVisibility() == View.VISIBLE) {
            hideActionMenus();
        } else {
            syncPopoverWidth();
            updateRatioHighlights();
            actionPopup.setVisibility(View.VISIBLE);
        }
    }

    private void hideActionMenus() {
        if (actionPopup != null) actionPopup.setVisibility(View.GONE);
        if (opacityBar != null) opacityBar.setVisibility(View.GONE);
    }

    private void releaseLocalTextureSurface() {
        if (localTextureSurface != null) {
            try { localTextureSurface.release(); } catch (Throwable ignored) {}
            localTextureSurface = null;
        }
    }

    private void tickHaptic() {
        try {
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK));
            }
        } catch (Throwable ignored) {}
    }

    private MotionEvent mapMotionEvent(MotionEvent src, float sx, float sy) {
        int count = Math.min(src.getPointerCount(), MAX_PTRS);
        if (count <= 0) return null;
        MotionEvent.PointerProperties[] props = propsPool[count];
        MotionEvent.PointerCoords[] coords = coordsPool[count];
        for (int i = 0; i < count; i++) {
            src.getPointerProperties(i, props[i]);
            src.getPointerCoords(i, coords[i]);
            coords[i].x *= sx;
            coords[i].y *= sy;
        }
        return MotionEvent.obtain(
                src.getDownTime(), src.getEventTime(), src.getAction(),
                count, props, coords, src.getMetaState(), src.getButtonState(),
                1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        );
    }

    private int screenW() { return ctx.getResources().getDisplayMetrics().widthPixels; }
    private int screenH() { return ctx.getResources().getDisplayMetrics().heightPixels; }
    private int statusBarH() {
        int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? ctx.getResources().getDimensionPixelSize(id) : UiKit.dp(ctx, 28);
    }
    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private static final class FrameBorderOverlay extends View {
        private final float radius;
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final RectF cornerOval = new RectF();
        private Shader auroraShader;
        private boolean resizing;

        FrameBorderOverlay(Context ctx, float radius) {
            super(ctx);
            this.radius = radius;
            setClickable(false);
            setFocusable(false);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(UiKit.dpf(ctx, 1.1f));
            borderPaint.setColor(UiKit.BORDER_WIN);

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            arcPaint.setStrokeWidth(UiKit.dpf(ctx, 2.5f));
            arcPaint.setColor(0x55D4DCE8);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            if (w > 0 && h > 0) {
                auroraShader = new LinearGradient(
                        0, 0, w, h,
                        new int[]{UiKit.AURORA, UiKit.AURORA_BLUE, UiKit.AURORA_VIO},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
                if (resizing) {
                    borderPaint.setShader(auroraShader);
                    arcPaint.setShader(auroraShader);
                }
            }
        }

        void setResizing(boolean r) {
            if (this.resizing != r) {
                this.resizing = r;
                borderPaint.setShader(r ? auroraShader : null);
                arcPaint.setShader(r ? auroraShader : null);
                borderPaint.setColor(r ? UiKit.AURORA : UiKit.BORDER_WIN);
                borderPaint.setStrokeWidth(UiKit.dpf(getContext(), r ? 2.2f : 1.1f));
                arcPaint.setColor(r ? UiKit.AURORA : 0x55D4DCE8);
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float inset = borderPaint.getStrokeWidth() * 0.5f;
            float w = getWidth();
            float h = getHeight();
            rect.set(inset, inset, w - inset, h - inset);
            c.drawRoundRect(rect, radius, radius, borderPaint);

            float arcInset = UiKit.dpf(getContext(), 2.4f);
            float d = (radius - arcInset) * 2f;
            cornerOval.set(w - arcInset - d, h - arcInset - d, w - arcInset, h - arcInset);
            c.drawArc(cornerOval, 18f, 54f, false, arcPaint);
            cornerOval.set(arcInset, h - arcInset - d, arcInset + d, h - arcInset);
            c.drawArc(cornerOval, 108f, 54f, false, arcPaint);
        }
    }
}
