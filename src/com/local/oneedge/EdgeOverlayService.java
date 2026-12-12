package com.local.oneedge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import rikka.shizuku.Shizuku;

public final class EdgeOverlayService extends Service {
    public static final String ACTION_START      = "com.local.oneedge.START";
    public static final String ACTION_STOP       = "com.local.oneedge.STOP";
    public static final String ACTION_REFRESH    = "com.local.oneedge.REFRESH";
    public static final String ACTION_OPEN_PANEL = "com.local.oneedge.OPEN_PANEL";
    public static final String ACTION_LAUNCH_PKG = "com.local.oneedge.LAUNCH_PKG";
    public static final String ACTION_CLOSE_ALL  = "com.local.oneedge.CLOSE_ALL";
    public static final String EXTRA_PKG         = "pkg";
    public static final String BROADCAST_STATE   = "com.local.oneedge.STATE";

    private static final String CHANNEL_ID = "aurora_float_service";
    private static final int NOTIF_ID = 4101;
    private static volatile boolean running = false;
    private static volatile boolean agentConnected = false;

    private WindowManager wm;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<FloatingWindow> windows = new ArrayList<>();

    private FrameLayout handleRoot;
    private View handleBar;
    private WindowManager.LayoutParams handleLp;

    private FrameLayout panelBackdrop;
    private LinearLayout panelCard;
    private boolean panelOpen = false;

    private static final long BIND_TIMEOUT_MS = 6500L;
    private static volatile String lastBindError = null;

    private volatile AgentProtocol.Client agent;
    private volatile boolean bindingAgent = false;
    private volatile long bindStartedMs = 0L;
    private volatile String pendingLaunchPkg = null;

    private final Runnable bindTimeoutTask = this::onBindTimeout;

    private void onBindTimeout() {
        if (!bindingAgent || (agent != null && agent.isAlive())) return;
        bindingAgent = false;
        bindStartedMs = 0L;
        lastBindError = "Service timed out · check Security settings";
        try { Shizuku.unbindUserService(serviceArgs, userSvcConn, false); } catch (Throwable ignored) {}
        String pending = pendingLaunchPkg;
        pendingLaunchPkg = null;
        sendStateBroadcast();
        if (pending != null) {
            Toast.makeText(
                    EdgeOverlayService.this,
                    "Shizuku service timed out. Enable USB debugging (Security settings) & restart Shizuku.",
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private Shizuku.UserServiceArgs serviceArgs;
    private final ServiceConnection userSvcConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            main.removeCallbacks(bindTimeoutTask);
            bindingAgent = false;
            bindStartedMs = 0L;
            String pingRes = null;
            if (binder != null && binder.pingBinder()) {
                AgentProtocol.Client c = new AgentProtocol.Client(binder);
                pingRes = c.ping();
                if (AgentProtocol.PONG.equals(pingRes)) {
                    agent = c;
                    agentConnected = true;
                    lastBindError = null;
                    main.post(() -> {
                        sendStateBroadcast();
                        if (pendingLaunchPkg != null) {
                            String p = pendingLaunchPkg;
                            pendingLaunchPkg = null;
                            openFloatingApp(p);
                        }
                    });
                    return;
                }
            }
            agentConnected = false;
            lastBindError = (pingRes != null && pingRes.startsWith("ERR:"))
                    ? ("Service init failed (" + pingRes.substring(4) + ")")
                    : "Service handshake failed · restart Shizuku";
            try { Shizuku.unbindUserService(serviceArgs, userSvcConn, false); } catch (Throwable ignored) {}
            final String errMsg = lastBindError;
            main.post(() -> {
                pendingLaunchPkg = null;
                sendStateBroadcast();
                Toast.makeText(EdgeOverlayService.this, errMsg, Toast.LENGTH_LONG).show();
            });
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            main.removeCallbacks(bindTimeoutTask);
            bindingAgent = false;
            bindStartedMs = 0L;
            agent = null;
            agentConnected = false;
            main.post(EdgeOverlayService.this::sendStateBroadcast);
        }
    };

    private final Shizuku.OnBinderReceivedListener binderRx = () -> main.post(() -> ensureAgentBound(false));
    private final Shizuku.OnBinderDeadListener binderDead = () -> {
        main.removeCallbacks(bindTimeoutTask);
        agent = null;
        agentConnected = false;
        bindingAgent = false;
        bindStartedMs = 0L;
        lastBindError = null;
        main.post(this::sendStateBroadcast);
    };

    public static boolean isRunning() { return running; }
    public static boolean isAgentConnected() { return agentConnected; }
    public static String getLastBindError() { return lastBindError; }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = new Prefs(this);
        UpdateCheckJob.schedule(this);
        serviceArgs = new Shizuku.UserServiceArgs(new ComponentName(getPackageName(), DisplayUserService.class.getName()))
                .daemon(false)
                .processNameSuffix("display")
                .debuggable(false)
                .version(8);

        createNotificationChannel();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, buildNotification());
        }
        running = true;
        lastBindError = null;
        prefs.setEnabled(true);

        Shizuku.addBinderReceivedListenerSticky(binderRx);
        Shizuku.addBinderDeadListener(binderDead);
        if (Settings.canDrawOverlays(this)) {
            attachHandle();
        }
        ensureAgentBound(false);
        sendStateBroadcast();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Enable Display over other apps first", Toast.LENGTH_SHORT).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            prefs.setEnabled(false);
            stopSelf();
            return START_NOT_STICKY;
        } else if (ACTION_REFRESH.equals(action)) {
            applyHandleStyle();
            for (FloatingWindow w : new ArrayList<>(windows)) {
                w.updateScaleAndDpi();
            }
            if (panelOpen) {
                closePanel(false);
                openPanel();
            }
            ensureAgentBound(true);
        } else if (ACTION_OPEN_PANEL.equals(action)) {
            if (!panelOpen) openPanel();
        } else if (ACTION_CLOSE_ALL.equals(action)) {
            closeAllWindows();
        } else if (ACTION_LAUNCH_PKG.equals(action) && intent != null) {
            String pkg = intent.getStringExtra(EXTRA_PKG);
            if (pkg != null) openFloatingApp(pkg);
        } else {
            if (handleRoot == null) attachHandle();
            ensureAgentBound(false);
        }
        return START_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        main.postDelayed(() -> {
            applyHandleStyle();
            if (panelOpen) closePanel(false);
            for (FloatingWindow w : new ArrayList<>(windows)) {
                w.clampToScreen();
            }
        }, 80);
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(bindTimeoutTask);
        running = false;
        agentConnected = false;
        bindingAgent = false;
        bindStartedMs = 0L;
        lastBindError = null;
        closePanel(false);
        closeAllWindows();
        detachHandle();
        Shizuku.removeBinderReceivedListener(binderRx);
        Shizuku.removeBinderDeadListener(binderDead);
        try {
            if (agent != null && agent.isAlive()) {
                agent.destroyAll(true);
            }
            Shizuku.unbindUserService(serviceArgs, userSvcConn, true);
        } catch (Throwable ignored) {}
        agent = null;
        sendStateBroadcast();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private void ensureAgentBound(boolean forceRetry) {
        if (agent != null && agent.isAlive()) {
            agentConnected = true;
            lastBindError = null;
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (bindingAgent) {
            if (!forceRetry && bindStartedMs > 0L && (now - bindStartedMs) < BIND_TIMEOUT_MS) {
                return;
            }
            main.removeCallbacks(bindTimeoutTask);
            bindingAgent = false;
            try { Shizuku.unbindUserService(serviceArgs, userSvcConn, false); } catch (Throwable ignored) {}
        }
        try {
            if (!Shizuku.pingBinder()) return;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return;
            bindingAgent = true;
            bindStartedMs = now;
            lastBindError = null;
            main.removeCallbacks(bindTimeoutTask);
            main.postDelayed(bindTimeoutTask, BIND_TIMEOUT_MS);
            Shizuku.bindUserService(serviceArgs, userSvcConn);
            sendStateBroadcast();
        } catch (Throwable t) {
            main.removeCallbacks(bindTimeoutTask);
            bindingAgent = false;
            bindStartedMs = 0L;
            lastBindError = "Bind error: " + t.getClass().getSimpleName();
            sendStateBroadcast();
        }
    }

    private void attachHandle() {
        if (handleRoot != null) return;
        handleRoot = new FrameLayout(this);
        handleBar = new View(this);
        handleRoot.addView(handleBar);

        handleLp = new WindowManager.LayoutParams(
                UiKit.dp(this, 20),
                UiKit.dp(this, prefs.getHandleHeightDp() + 24),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        setupHandleGestures();
        wm.addView(handleRoot, handleLp);
        applyHandleStyle();
    }

    private void applyHandleStyle() {
        if (handleRoot == null || handleBar == null || handleLp == null) return;
        boolean right = prefs.isRightSide();
        int barW = UiKit.dp(this, prefs.getHandleWidthDp());
        int barH = UiKit.dp(this, prefs.getHandleHeightDp());
        int touchW = Math.max(UiKit.dp(this, 19), barW + UiKit.dp(this, 13));
        int touchH = barH + UiKit.dp(this, 24);
        int sh = getResources().getDisplayMetrics().heightPixels;

        handleLp.width = touchW;
        handleLp.height = touchH;
        handleLp.gravity = Gravity.TOP | (right ? Gravity.END : Gravity.START);
        handleLp.x = 0;
        handleLp.y = Math.max(UiKit.dp(this, 42), Math.min((int) (sh * prefs.getHandleYRatio()), sh - touchH - UiKit.dp(this, 36)));

        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(barW, barH);
        bLp.gravity = Gravity.CENTER_VERTICAL | (right ? Gravity.END : Gravity.START);
        int edgeMargin = UiKit.dp(this, 1.5f);
        bLp.rightMargin = right ? edgeMargin : 0;
        bLp.leftMargin = right ? 0 : edgeMargin;
        handleBar.setLayoutParams(bLp);
        handleBar.setBackground(UiKit.roundRectStroke(
                0xF2FFFFFF,
                barW * 0.6f,
                Math.max(1, UiKit.dp(this, 0.7f)),
                0x52000000
        ));
        handleBar.setAlpha(prefs.getHandleAlphaPct() / 100f);
        wm.updateViewLayout(handleRoot, handleLp);
    }

    private void setupHandleGestures() {
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        final int swipeThreshold = UiKit.dp(this, 16);
        handleRoot.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startY;
            boolean repositioning;
            boolean opened;
            final Runnable longPressTask = () -> {
                repositioning = true;
                handleBar.setBackground(UiKit.roundRect(UiKit.ACCENT, UiKit.dpf(EdgeOverlayService.this, 6)));
                handleBar.setAlpha(1f);
                vibrateTick();
            };

            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                boolean right = prefs.isRightSide();
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = ev.getRawX();
                        downY = ev.getRawY();
                        startY = handleLp.y;
                        repositioning = false;
                        opened = false;
                        main.postDelayed(longPressTask, 270);
                        handleBar.animate().alpha(0.95f).scaleX(1.22f).setDuration(85).start();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - downX;
                        float dy = ev.getRawY() - downY;
                        if (repositioning) {
                            int sh = getResources().getDisplayMetrics().heightPixels;
                            handleLp.y = Math.max(UiKit.dp(EdgeOverlayService.this, 40),
                                    Math.min(startY + (int) dy, sh - handleLp.height - UiKit.dp(EdgeOverlayService.this, 36)));
                            wm.updateViewLayout(handleRoot, handleLp);
                            return true;
                        }
                        float inward = right ? -dx : dx;
                        if (!opened && inward >= swipeThreshold && Math.abs(inward) > Math.abs(dy) * 0.8f) {
                            main.removeCallbacks(longPressTask);
                            opened = true;
                            vibrateTick();
                            openPanel();
                        } else if (Math.abs(dy) > Math.abs(dx) * 1.4f && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                            main.removeCallbacks(longPressTask);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        main.removeCallbacks(longPressTask);
                        if (repositioning) {
                            int sh = getResources().getDisplayMetrics().heightPixels;
                            prefs.setHandleYRatio((float) handleLp.y / Math.max(1, sh));
                            applyHandleStyle();
                        } else {
                            float dxu = ev.getRawX() - downX;
                            float dyu = ev.getRawY() - downY;
                            handleBar.animate().alpha(prefs.getHandleAlphaPct() / 100f).scaleX(1f).setDuration(130).start();
                            if (!opened && ev.getActionMasked() == MotionEvent.ACTION_UP
                                    && Math.abs(dxu) < slop && Math.abs(dyu) < slop) {
                                openPanel();
                            }
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void detachHandle() {
        if (handleRoot != null) {
            try { wm.removeViewImmediate(handleRoot); } catch (Throwable ignored) {}
            handleRoot = null;
        }
    }

    private void openPanel() {
        if (panelOpen) return;
        panelOpen = true;
        ensureAgentBound(false);
        boolean right = prefs.isRightSide();
        int sh = getResources().getDisplayMetrics().heightPixels;

        panelBackdrop = new FrameLayout(this);
        panelBackdrop.setBackgroundColor(0x01000000);
        panelBackdrop.setOnClickListener(v -> closePanel(true));

        panelCard = new LinearLayout(this);
        panelCard.setOrientation(LinearLayout.VERTICAL);
        panelCard.setGravity(Gravity.CENTER_HORIZONTAL);
        panelCard.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 10), UiKit.dp(this, 8), UiKit.dp(this, 10));
        panelCard.setBackground(UiKit.glassDock(this, 26));
        panelCard.setElevation(UiKit.dpf(this, 8));
        panelCard.setClickable(true);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout appsCol = new LinearLayout(this);
        appsCol.setOrientation(LinearLayout.VERTICAL);
        appsCol.setGravity(Gravity.CENTER_HORIZONTAL);

        PackageManager pm = getPackageManager();
        List<String> favs = prefs.getFavorites();
        int rendered = 0;
        for (String pkg : favs) {
            if (pm.getLaunchIntentForPackage(pkg) == null) continue;
            Drawable icon;
            CharSequence label;
            try {
                icon = pm.getApplicationIcon(pkg);
                label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            } catch (Throwable t) {
                continue;
            }
            rendered++;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 5), UiKit.dp(this, 4), UiKit.dp(this, 5));
            UiKit.addPressFeedback(item);

            FrameLayout iconWrap = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(icon);
            iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), UiKit.dpf(EdgeOverlayService.this, 11));
                }
            });
            iv.setClipToOutline(true);
            int isz = UiKit.dp(this, 40);
            iconWrap.addView(iv, new FrameLayout.LayoutParams(isz, isz));

            if (findWindow(pkg) != null) {
                View activeInd = new View(this);
                activeInd.setBackground(UiKit.roundRect(UiKit.OK, UiKit.dpf(this, 3)));
                FrameLayout.LayoutParams aLp = new FrameLayout.LayoutParams(UiKit.dp(this, 12), UiKit.dp(this, 2.8f));
                aLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                iconWrap.addView(activeInd, aLp);
            }

            TextView tv = new TextView(this);
            tv.setText(label);
            tv.setTextColor(0xFFD6DCE7);
            tv.setTextSize(9.5f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setMaxWidth(UiKit.dp(this, 52));
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(0, UiKit.dp(this, 2.5f), 0, 0);

            item.addView(iconWrap);
            item.addView(tv);
            item.setOnClickListener(v -> {
                closePanel(false);
                openFloatingApp(pkg);
            });
            appsCol.addView(item);
        }

        if (rendered == 0) {
            UiKit.GlyphView addIcon = new UiKit.GlyphView(this, UiKit.Glyph.APPS, UiKit.TEXT_DIM, 22f, true);
            addIcon.setOnClickListener(v -> {
                closePanel(false);
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            });
            appsCol.addView(addIcon, new LinearLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 48)));
        }

        sv.addView(appsCol);
        int maxListH = (int) (sh * 0.60f);
        int desiredH = rendered == 0 ? UiKit.dp(this, 52) : rendered * UiKit.dp(this, 63);
        panelCard.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Math.min(maxListH, desiredH)));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                UiKit.dp(this, 68), FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER_VERTICAL | (right ? Gravity.END : Gravity.START);
        int sideMargin = UiKit.dp(this, 10);
        cardLp.rightMargin = right ? sideMargin : 0;
        cardLp.leftMargin = right ? 0 : sideMargin;
        panelBackdrop.addView(panelCard, cardLp);

        WindowManager.LayoutParams bpLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        wm.addView(panelBackdrop, bpLp);

        float startShift = right ? UiKit.dpf(this, 76) : -UiKit.dpf(this, 76);
        panelCard.setTranslationX(startShift);
        panelCard.setAlpha(0f);
        panelCard.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(240)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.15f))
                .start();
    }

    private void closePanel(boolean animate) {
        if (!panelOpen || panelBackdrop == null) return;
        panelOpen = false;
        final View backdrop = panelBackdrop;
        final View card = panelCard;
        panelBackdrop = null;
        panelCard = null;
        if (animate && card != null) {
            float shift = prefs.isRightSide() ? UiKit.dpf(this, 72) : -UiKit.dpf(this, 72);
            card.animate().translationX(shift).alpha(0f).setDuration(110)
                    .withEndAction(() -> {
                        try { wm.removeViewImmediate(backdrop); } catch (Throwable ignored) {}
                    }).start();
        } else {
            try { wm.removeViewImmediate(backdrop); } catch (Throwable ignored) {}
        }
    }

    private void openFloatingApp(String pkg) {
        FloatingWindow existing = findWindow(pkg);
        if (existing != null) {
            if (existing.isMinimized()) {
                existing.bringToFront();
            } else {
                bringToFrontIfOverlapped(existing);
            }
            return;
        }
        if (agent == null || !agent.isAlive()) {
            pendingLaunchPkg = pkg;
            ensureAgentBound(false);
            try {
                if (!Shizuku.pingBinder()) {
                    pendingLaunchPkg = null;
                    Toast.makeText(this, "Start Shizuku first", Toast.LENGTH_SHORT).show();
                } else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    pendingLaunchPkg = null;
                    startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    Toast.makeText(this, "Grant Shizuku access in Aurora Float", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Connecting to Shizuku...", Toast.LENGTH_SHORT).show();
                }
            } catch (Throwable ignored) {}
            return;
        }

        PackageManager pm = getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(pkg);
        if (launch == null || launch.getComponent() == null) {
            ResolveInfo ri = pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg), 0);
            if (ri == null) {
                Toast.makeText(this, "Cannot launch app", Toast.LENGTH_SHORT).show();
                return;
            }
            launch = new Intent().setClassName(pkg, ri.activityInfo.name);
        }
        Drawable icon;
        try { icon = pm.getApplicationIcon(pkg); } catch (Throwable t) { icon = getApplicationInfo().loadIcon(pm); }

        if (windows.size() >= 3) {
            windows.get(0).close();
        }

        FloatingWindow fw = new FloatingWindow(
                this, wm, prefs, agent,
                pkg, launch.getComponent().getClassName(),
                icon, windows.size(),
                new FloatingWindow.Listener() {
                    @Override
                    public void onClosed(FloatingWindow win) {
                        windows.remove(win);
                        keepHandleOnTop();
                    }
                    @Override
                    public void onFocusRequested(FloatingWindow win) {
                        bringToFrontIfOverlapped(win);
                    }
                }
        );
        windows.add(fw);
        fw.show();
        keepHandleOnTop();
    }

    private void bringToFrontIfOverlapped(FloatingWindow win) {
        int idx = windows.indexOf(win);
        if (idx < 0 || idx == windows.size() - 1) return;
        boolean overlapped = false;
        for (int i = idx + 1; i < windows.size(); i++) {
            if (win.overlaps(windows.get(i))) {
                overlapped = true;
                break;
            }
        }
        if (!overlapped) return;
        windows.remove(idx);
        windows.add(win);
        win.bringToFront();
        keepHandleOnTop();
    }

    private void keepHandleOnTop() {
        if (handleRoot != null && handleLp != null) {
            try {
                wm.removeViewImmediate(handleRoot);
                wm.addView(handleRoot, handleLp);
            } catch (Throwable ignored) {}
        }
    }

    private FloatingWindow findWindow(String pkg) {
        Iterator<FloatingWindow> it = windows.iterator();
        while (it.hasNext()) {
            FloatingWindow w = it.next();
            if (w.isClosed()) it.remove();
            else if (pkg.equals(w.getPackageName())) return w;
        }
        return null;
    }

    private void closeAllWindows() {
        for (FloatingWindow w : new ArrayList<>(windows)) {
            w.close();
        }
        windows.clear();
    }

    private void sendStateBroadcast() {
        Intent i = new Intent(BROADCAST_STATE);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }

    private void vibrateTick() {
        try {
            Vibrator vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vib != null && vib.hasVibrator()) {
                vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK));
            }
        } catch (Throwable ignored) {}
    }

    private void createNotificationChannel() {
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Edge handle", NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent openPi = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), piFlags);
        PendingIntent closePi = PendingIntent.getService(this, 3, new Intent(this, EdgeOverlayService.class).setAction(ACTION_CLOSE_ALL), piFlags);
        PendingIntent stopPi = PendingIntent.getService(this, 4, new Intent(this, EdgeOverlayService.class).setAction(ACTION_STOP), piFlags);

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_aurora)
                .setContentTitle("Aurora Float")
                .setContentText("Edge handle active")
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, "Close windows", closePi).build())
                .addAction(new Notification.Action.Builder(null, "Stop", stopPi).build())
                .build();
    }
}
