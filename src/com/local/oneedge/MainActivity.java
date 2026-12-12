package com.local.oneedge;

import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import rikka.shizuku.Shizuku;

/** OLED Black + Smoked Liquid Glass control hub for Aurora Float. */
public final class MainActivity extends Activity {
    private static final int REQ_SHIZUKU = 2001;
    private static final int REQ_UNKNOWN_SOURCES = 2002;
    private static final int REQ_NOTIF = 2003;
    private static final Typeface TF_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface TF_REG = Typeface.create("sans-serif", Typeface.NORMAL);

    private final Handler main = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private boolean islandExpanded = false;

    // Top spring-expanding Dynamic Pill overlay
    private View islandScrim;
    private FrameLayout islandShell;
    private LinearLayout islandCompact;
    private TextView islandMiniText;
    private View islandMiniDot;
    private LinearLayout islandExpandedBox;
    private TextView islandBigSub;
    private TextView islandPrimaryBtn;
    private TextView islandSecondBtn;

    private UiKit.ToggleSwitch masterSwitch;
    private UiKit.ToggleSwitch fitSwitch;
    private TextView masterSub;

    private View shizukuDot;
    private TextView shizukuSub;
    private TextView shizukuAction;
    private View overlayDot;
    private TextView overlaySub;

    private TextView favSub;
    private FrameLayout favPreviewStack;

    private TextView leftTab, rightTab;
    private TextView engSurfTab, engTexTab;
    private TextView sc60Tab, sc75Tab, sc100Tab;
    private TextView fps30Tab, fps60Tab, fpsAutoTab;

    private TextView updateSub;
    private AppUpdater.ReleaseInfo availableUpdate;
    private AppUpdater.ReleaseInfo pendingInstallUpdate;
    private Dialog updateDialog;
    private TextView updateDlgStatus;
    private TextView updateDlgAction;
    private View updateDlgBarFill;
    private View updateDlgBarTrack;

    private final Shizuku.OnRequestPermissionResultListener permListener = (code, result) -> main.post(() -> {
        if (masterSwitch == null || isFinishing() || isDestroyed()) return;
        refreshStatus(true);
        if (result == PackageManager.PERMISSION_GRANTED && EdgeOverlayService.isRunning()) {
            sendSvcAction(EdgeOverlayService.ACTION_REFRESH);
        }
    });

    private final Shizuku.OnBinderReceivedListener binderRx = () -> main.post(() -> {
        if (masterSwitch == null || isFinishing() || isDestroyed()) return;
        refreshStatus(false);
        if (EdgeOverlayService.isRunning()) {
            sendSvcAction(EdgeOverlayService.ACTION_REFRESH);
        }
    });

    private final Shizuku.OnBinderDeadListener binderDead = () -> main.post(() -> {
        if (masterSwitch == null || isFinishing() || isDestroyed()) return;
        refreshStatus(false);
    });

    private final BroadcastReceiver stateRx = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (masterSwitch != null && !isFinishing() && !isDestroyed()) {
                refreshStatus(true);
            }
        }
    };

    private final BroadcastReceiver installStatusRx = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            boolean ok = intent.getBooleanExtra(AppUpdater.EXTRA_OK, false);
            String msg = intent.getStringExtra(AppUpdater.EXTRA_MESSAGE);
            if (ok) {
                dismissUpdateDialog();
                return;
            }
            if (updateDlgAction != null) {
                updateDlgAction.setEnabled(true);
                updateDlgAction.setAlpha(1f);
                updateDlgAction.setText("Update");
            }
            if (updateDlgBarTrack != null) updateDlgBarTrack.setVisibility(View.GONE);
            if ("cancelled".equals(msg)) {
                setUpdateDialogStatus("Cancelled.", UiKit.TEXT_DIM);
            } else if (msg != null && !msg.isEmpty()) {
                setUpdateDialogStatus(msg, UiKit.DANGER);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        // Inflate views before registering sticky Shizuku callbacks so early dispatches never see null views.
        setContentView(buildUi());
        Shizuku.addBinderReceivedListenerSticky(binderRx);
        Shizuku.addBinderDeadListener(binderDead);
        Shizuku.addRequestPermissionResultListener(permListener);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateRx, new IntentFilter(EdgeOverlayService.BROADCAST_STATE), Context.RECEIVER_NOT_EXPORTED);
            registerReceiver(installStatusRx, new IntentFilter(AppUpdater.BROADCAST_INSTALL_STATUS), Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateRx, new IntentFilter(EdgeOverlayService.BROADCAST_STATE));
            registerReceiver(installStatusRx, new IntentFilter(AppUpdater.BROADCAST_INSTALL_STATUS));
        }
        refreshStatus(false);
        UpdateCheckJob.schedule(this);
        UpdateCheckJob.requestNotificationOnce(this, REQ_NOTIF);
        boolean openUpd = getIntent() != null && getIntent().getBooleanExtra(UpdateCheckJob.EXTRA_OPEN_UPDATE, false);
        if (openUpd) UpdateCheckJob.cancelNotification(this);
        checkForUpdates(openUpd);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra(UpdateCheckJob.EXTRA_OPEN_UPDATE, false)) {
            UpdateCheckJob.cancelNotification(this);
            if (availableUpdate != null) showUpdateDialog(availableUpdate);
            else checkForUpdates(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppUpdater.setForegroundActivity(this);
        refreshStatus(false);
        if (pendingInstallUpdate != null && getPackageManager().canRequestPackageInstalls()) {
            AppUpdater.ReleaseInfo u = pendingInstallUpdate;
            pendingInstallUpdate = null;
            if (updateDialog == null || !updateDialog.isShowing()) {
                showUpdateDialog(u);
            }
            startUpdateDownload(u);
        }
    }

    @Override
    protected void onPause() {
        AppUpdater.setForegroundActivity(null);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (islandExpanded) {
            setIslandExpanded(false, true);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(binderRx);
        Shizuku.removeBinderDeadListener(binderDead);
        Shizuku.removeRequestPermissionResultListener(permListener);
        try { unregisterReceiver(stateRx); } catch (Throwable ignored) {}
        try { unregisterReceiver(installStatusRx); } catch (Throwable ignored) {}
        dismissUpdateDialog();
        super.onDestroy();
    }

    private View buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(UiKit.BG);

        frame.addView(new UiKit.AuroraBackdrop(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 240)));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int side = UiKit.dp(this, 18);
        col.setPadding(side, UiKit.dp(this, 66), side, UiKit.dp(this, 36));

        // Master Liquid Glass service toggle card
        LinearLayout masterGroup = vStack();
        masterGroup.setBackground(UiKit.glassDock(this, 24));
        LinearLayout masterRow = makeTapRow(this::toggleEdgeService);
        masterRow.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 16), UiKit.dp(this, 16), UiKit.dp(this, 16));
        LinearLayout masterText = vStack();
        masterText.addView(text("Edge handle", 16f, UiKit.TEXT, TF_MEDIUM));
        masterSub = text("Off", 12.2f, UiKit.TEXT_DIM, TF_REG);
        masterSub.setPadding(0, UiKit.dp(this, 1.5f), 0, 0);
        masterText.addView(masterSub);
        masterRow.addView(masterText, weight1());
        masterSwitch = new UiKit.ToggleSwitch(this);
        masterRow.addView(masterSwitch);
        masterGroup.addView(masterRow);
        col.addView(masterGroup);

        // SYSTEM
        col.addView(sectionHeader("SYSTEM"));
        LinearLayout accessGroup = makeGroup();

        LinearLayout shRow = makeTapRow(this::requestShizuku);
        shRow.addView(leadingIcon(UiKit.Glyph.SHIZUKU_LINK));
        LinearLayout shCol = vStack();
        shCol.addView(text("Shizuku", 14.5f, UiKit.TEXT, TF_REG));
        LinearLayout shLine = hRow();
        shLine.setPadding(0, UiKit.dp(this, 2), 0, 0);
        shizukuDot = statusDot();
        shLine.addView(shizukuDot);
        shizukuSub = text("Checking", 12f, UiKit.TEXT_DIM, TF_REG);
        shizukuSub.setMaxLines(2);
        shizukuSub.setEllipsize(TextUtils.TruncateAt.END);
        shLine.addView(shizukuSub);
        shCol.addView(shLine);
        shRow.addView(shCol, weight1());
        shizukuAction = text("", 12.2f, UiKit.TEXT, TF_MEDIUM);
        shRow.addView(shizukuAction);
        accessGroup.addView(shRow);

        accessGroup.addView(insetDivider());

        LinearLayout ovRow = makeTapRow(this::openOverlaySettings);
        ovRow.addView(leadingIcon(UiKit.Glyph.LAYERS));
        LinearLayout ovCol = vStack();
        ovCol.addView(text("Overlay", 14.5f, UiKit.TEXT, TF_REG));
        LinearLayout ovLine = hRow();
        ovLine.setPadding(0, UiKit.dp(this, 2), 0, 0);
        overlayDot = statusDot();
        ovLine.addView(overlayDot);
        overlaySub = text("Checking", 12f, UiKit.TEXT_DIM, TF_REG);
        ovLine.addView(overlaySub);
        ovCol.addView(ovLine);
        ovRow.addView(ovCol, weight1());
        ovRow.addView(chevron());
        accessGroup.addView(ovRow);
        col.addView(accessGroup);

        // APPS
        col.addView(sectionHeader("APPS"));
        LinearLayout appsGroup = makeGroup();

        LinearLayout favRow = makeTapRow(this::showAppPicker);
        favRow.addView(leadingIcon(UiKit.Glyph.APPS));
        LinearLayout favCol = vStack();
        favCol.addView(text("Pinned apps", 14.5f, UiKit.TEXT, TF_REG));
        favSub = text("", 12f, UiKit.TEXT_DIM, TF_REG);
        favSub.setPadding(0, UiKit.dp(this, 1), 0, 0);
        favCol.addView(favSub);
        favRow.addView(favCol, weight1());

        favPreviewStack = new FrameLayout(this);
        LinearLayout.LayoutParams fpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 26));
        fpLp.rightMargin = UiKit.dp(this, 6);
        favRow.addView(favPreviewStack, fpLp);
        favRow.addView(chevron());
        appsGroup.addView(favRow);

        appsGroup.addView(insetDivider());

        LinearLayout prevRow = makeTapRow(this::launchPreview);
        prevRow.addView(leadingIcon(UiKit.Glyph.WINDOW_PREVIEW));
        LinearLayout prevCol = vStack();
        prevCol.addView(text("Test window", 14.5f, UiKit.TEXT, TF_REG));
        TextView prevSub = text("Open Settings floating", 12f, UiKit.TEXT_DIM, TF_REG);
        prevSub.setPadding(0, UiKit.dp(this, 1), 0, 0);
        prevCol.addView(prevSub);
        prevRow.addView(prevCol, weight1());
        prevRow.addView(chevron());
        appsGroup.addView(prevRow);
        col.addView(appsGroup);

        // HANDLE
        col.addView(sectionHeader("HANDLE"));
        LinearLayout handleGroup = makeGroup();
        int gp = UiKit.dp(this, 16);

        LinearLayout sideBox = segRow("Side");
        LinearLayout sideSeg = makeSegTrack();
        leftTab = makeSegOption("Left", () -> { prefs.setRightSide(false); updateSegments(); notifyRefresh(); });
        rightTab = makeSegOption("Right", () -> { prefs.setRightSide(true); updateSegments(); notifyRefresh(); });
        sideSeg.addView(leftTab, segWidth(66));
        sideSeg.addView(rightTab, segWidth(66));
        sideBox.addView(sideSeg);
        handleGroup.addView(sideBox);

        handleGroup.addView(fullDivider());
        handleGroup.addView(sliderRow("Length", 44, 140, prefs.getHandleHeightDp(), " dp", v -> {
            prefs.setHandleHeightDp(v);
            notifyRefresh();
        }));
        handleGroup.addView(fullDivider());
        handleGroup.addView(sliderRow("Width", 3, 9, prefs.getHandleWidthDp(), " dp", v -> {
            prefs.setHandleWidthDp(v);
            notifyRefresh();
        }));
        handleGroup.addView(fullDivider());
        handleGroup.addView(sliderRow("Opacity", 18, 100, prefs.getHandleAlphaPct(), "%", v -> {
            prefs.setHandleAlphaPct(v);
            notifyRefresh();
        }));
        col.addView(handleGroup);
        col.addView(footnote("Hold the edge handle to slide vertically."));

        // WINDOW
        col.addView(sectionHeader("WINDOW"));
        LinearLayout winGroup = makeGroup();

        LinearLayout rendBox = segRow("Renderer");
        LinearLayout rendSeg = makeSegTrack();
        engSurfTab = makeSegOption("Surface", () -> { prefs.setUseHwcSurfaceView(true); updateSegments(); });
        engTexTab = makeSegOption("Texture", () -> { prefs.setUseHwcSurfaceView(false); updateSegments(); });
        rendSeg.addView(engSurfTab, segWidth(74));
        rendSeg.addView(engTexTab, segWidth(74));
        rendBox.addView(rendSeg);
        winGroup.addView(rendBox);

        winGroup.addView(fullDivider());

        LinearLayout scaleBox = segRow("Scale");
        LinearLayout scaleSeg = makeSegTrack();
        sc60Tab = makeSegOption("60%", () -> { prefs.setRenderScalePct(60); updateSegments(); notifyRefresh(); });
        sc75Tab = makeSegOption("75%", () -> { prefs.setRenderScalePct(75); updateSegments(); notifyRefresh(); });
        sc100Tab = makeSegOption("100%", () -> { prefs.setRenderScalePct(100); updateSegments(); notifyRefresh(); });
        scaleSeg.addView(sc60Tab, segWidth(48));
        scaleSeg.addView(sc75Tab, segWidth(48));
        scaleSeg.addView(sc100Tab, segWidth(52));
        scaleBox.addView(scaleSeg);
        winGroup.addView(scaleBox);

        winGroup.addView(fullDivider());

        LinearLayout fpsBox = segRow("FPS cap");
        LinearLayout fpsSeg = makeSegTrack();
        fps30Tab = makeSegOption("30", () -> { prefs.setTargetFps(30); updateSegments(); });
        fps60Tab = makeSegOption("60", () -> { prefs.setTargetFps(60); updateSegments(); });
        fpsAutoTab = makeSegOption("Max", () -> { prefs.setTargetFps(0); updateSegments(); });
        fpsSeg.addView(fps30Tab, segWidth(46));
        fpsSeg.addView(fps60Tab, segWidth(46));
        fpsSeg.addView(fpsAutoTab, segWidth(52));
        fpsBox.addView(fpsSeg);
        winGroup.addView(fpsBox);

        winGroup.addView(fullDivider());
        LinearLayout fitRow = makeTapRow(() -> {
            boolean next = !prefs.isAutoFit();
            prefs.setAutoFit(next);
            fitSwitch.setChecked(next, true);
            notifyRefresh();
        });
        fitRow.setPadding(gp, UiKit.dp(this, 12), gp, UiKit.dp(this, 12));
        LinearLayout fitCol = vStack();
        fitCol.addView(text("Fit layout", 14.5f, UiKit.TEXT, TF_REG));
        TextView fitSub = text("Keep phone proportions", 12f, UiKit.TEXT_DIM, TF_REG);
        fitSub.setPadding(0, UiKit.dp(this, 1), 0, 0);
        fitCol.addView(fitSub);
        fitRow.addView(fitCol, weight1());
        fitSwitch = new UiKit.ToggleSwitch(this);
        fitRow.addView(fitSwitch);
        winGroup.addView(fitRow);

        winGroup.addView(fullDivider());
        winGroup.addView(sliderRow("DPI", 130, 300, prefs.getWindowDpi(), "", v -> {
            prefs.setWindowDpi(v);
            notifyRefresh();
        }));
        col.addView(winGroup);
        col.addView(footnote("Tap the top bar pill in any window for aspect ratios and opacity."));

        // ABOUT
        col.addView(sectionHeader("ABOUT"));
        LinearLayout updGroup = makeGroup();
        LinearLayout updRow = makeTapRow(() -> {
            if (availableUpdate != null) showUpdateDialog(availableUpdate);
            else checkForUpdates(true);
        });
        updRow.addView(leadingIcon(UiKit.Glyph.DOWNLOAD));
        LinearLayout updCol = vStack();
        updCol.addView(text("Updates", 14.5f, UiKit.TEXT, TF_REG));
        updateSub = text("v" + AppUpdater.getCurrentVersion(this), 12f, UiKit.TEXT_DIM, TF_REG);
        updateSub.setPadding(0, UiKit.dp(this, 2), 0, 0);
        updCol.addView(updateSub);
        updRow.addView(updCol, weight1());
        updRow.addView(chevron());
        updGroup.addView(updRow);
        col.addView(updGroup);

        sv.addView(col);
        frame.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildDynamicPillOverlay(frame);
        return frame;
    }

    private void buildDynamicPillOverlay(FrameLayout root) {
        islandScrim = new View(this);
        islandScrim.setBackgroundColor(0x66000000);
        islandScrim.setAlpha(0f);
        islandScrim.setVisibility(View.GONE);
        islandScrim.setOnClickListener(v -> setIslandExpanded(false, true));
        root.addView(islandScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        islandShell = new FrameLayout(this);
        islandShell.setBackground(UiKit.glassIsland(this, 20));
        islandShell.setElevation(UiKit.dpf(this, 16));
        islandShell.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                float r = islandExpanded ? UiKit.dpf(MainActivity.this, 26) : view.getHeight() * 0.5f;
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        islandShell.setClipToOutline(true);

        islandCompact = hRow();
        islandCompact.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 7), UiKit.dp(this, 13), UiKit.dp(this, 7));
        ImageView miniMark = new ImageView(this);
        miniMark.setImageResource(R.drawable.ic_launcher);
        int miSz = UiKit.dp(this, 22);
        LinearLayout.LayoutParams miLp = new LinearLayout.LayoutParams(miSz, miSz);
        miLp.rightMargin = UiKit.dp(this, 8);
        islandCompact.addView(miniMark, miLp);

        islandMiniText = text("Aurora Float", 13.4f, UiKit.TEXT, TF_MEDIUM);
        islandMiniText.setLetterSpacing(-0.015f);
        islandMiniText.setSingleLine(true);
        islandCompact.addView(islandMiniText);

        islandMiniDot = new View(this);
        int dsz = UiKit.dp(this, 6.5f);
        LinearLayout.LayoutParams mdLp = new LinearLayout.LayoutParams(dsz, dsz);
        mdLp.leftMargin = UiKit.dp(this, 8);
        islandCompact.addView(islandMiniDot, mdLp);
        islandCompact.setOnClickListener(v -> setIslandExpanded(true, true));
        islandShell.addView(islandCompact, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        islandExpandedBox = vStack();
        islandExpandedBox.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 14), UiKit.dp(this, 16), UiKit.dp(this, 14));
        islandExpandedBox.setVisibility(View.GONE);

        LinearLayout top = hRow();
        ImageView bigMark = new ImageView(this);
        bigMark.setImageResource(R.drawable.ic_launcher);
        int biSz = UiKit.dp(this, 38);
        LinearLayout.LayoutParams biLp = new LinearLayout.LayoutParams(biSz, biSz);
        biLp.rightMargin = UiKit.dp(this, 12);
        top.addView(bigMark, biLp);

        LinearLayout meta = vStack();
        meta.addView(text("Aurora Float", 15f, UiKit.TEXT, TF_MEDIUM));
        islandBigSub = text("Off", 12f, UiKit.TEXT_DIM, TF_REG);
        islandBigSub.setPadding(0, UiKit.dp(this, 1.5f), 0, 0);
        meta.addView(islandBigSub);
        top.addView(meta, weight1());

        FrameLayout closeBtn = new FrameLayout(this);
        closeBtn.setBackground(UiKit.glassDroplet(this, 14));
        closeBtn.addView(new UiKit.GlyphView(this, UiKit.Glyph.CLOSE, UiKit.TEXT_DIM, 13f, false),
                new FrameLayout.LayoutParams(UiKit.dp(this, 18), UiKit.dp(this, 18), Gravity.CENTER));
        UiKit.addPressFeedback(closeBtn);
        closeBtn.setOnClickListener(v -> setIslandExpanded(false, true));
        top.addView(closeBtn, new LinearLayout.LayoutParams(UiKit.dp(this, 28), UiKit.dp(this, 28)));
        islandExpandedBox.addView(top);

        LinearLayout acts = hRow();
        acts.setPadding(0, UiKit.dp(this, 13), 0, 0);
        islandPrimaryBtn = text("Enable", 12.8f, UiKit.ACCENT_INK, TF_MEDIUM);
        islandPrimaryBtn.setGravity(Gravity.CENTER);
        islandPrimaryBtn.setBackground(UiKit.glassWhitePill(this, 15));
        islandPrimaryBtn.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 8), UiKit.dp(this, 14), UiKit.dp(this, 8));
        UiKit.addPressFeedback(islandPrimaryBtn);
        islandPrimaryBtn.setOnClickListener(v -> {
            setIslandExpanded(false, true);
            toggleEdgeService();
        });
        acts.addView(islandPrimaryBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        islandSecondBtn = text("Test", 12.5f, UiKit.TEXT, TF_MEDIUM);
        islandSecondBtn.setGravity(Gravity.CENTER);
        islandSecondBtn.setBackground(UiKit.glassDroplet(this, 15));
        islandSecondBtn.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 8), UiKit.dp(this, 14), UiKit.dp(this, 8));
        UiKit.addPressFeedback(islandSecondBtn);
        islandSecondBtn.setOnClickListener(v -> {
            setIslandExpanded(false, true);
            if (availableUpdate != null) showUpdateDialog(availableUpdate);
            else launchPreview();
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sLp.leftMargin = UiKit.dp(this, 8);
        acts.addView(islandSecondBtn, sLp);
        islandExpandedBox.addView(acts);

        int screenW = getResources().getDisplayMetrics().widthPixels;
        int expW = Math.min(UiKit.dp(this, 356), Math.max(UiKit.dp(this, 280), screenW - UiKit.dp(this, 36)));
        islandShell.addView(islandExpandedBox, new FrameLayout.LayoutParams(expW, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams shLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        shLp.topMargin = UiKit.dp(this, 10);
        root.addView(islandShell, shLp);
    }

    private void setIslandExpanded(boolean open, boolean animate) {
        if (islandExpanded == open && animate) return;
        islandExpanded = open;
        islandShell.setBackground(open ? UiKit.glassDock(this, 26) : UiKit.glassIsland(this, 20));
        islandCompact.setVisibility(open ? View.GONE : View.VISIBLE);
        islandExpandedBox.setVisibility(open ? View.VISIBLE : View.GONE);
        islandShell.invalidateOutline();
        if (open) {
            islandScrim.setVisibility(View.VISIBLE);
            if (animate) {
                islandScrim.animate().cancel();
                islandScrim.animate().alpha(1f).setDuration(190).start();
                islandShell.setPivotY(0f);
                islandShell.setScaleX(0.68f);
                islandShell.setScaleY(0.58f);
                islandShell.animate().cancel();
                islandShell.animate().scaleX(1f).scaleY(1f)
                        .setDuration(290)
                        .setInterpolator(new OvershootInterpolator(1.35f))
                        .start();
            } else {
                islandScrim.setAlpha(1f);
            }
        } else {
            if (animate) {
                islandScrim.animate().cancel();
                islandScrim.animate().alpha(0f).setDuration(160)
                        .withEndAction(() -> islandScrim.setVisibility(View.GONE)).start();
                islandShell.setScaleX(1.16f);
                islandShell.setScaleY(1.12f);
                islandShell.animate().cancel();
                islandShell.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220)
                        .setInterpolator(new DecelerateInterpolator(2.2f))
                        .start();
            } else {
                islandScrim.setAlpha(0f);
                islandScrim.setVisibility(View.GONE);
            }
        }
    }

    private void toggleEdgeService() {
        if (EdgeOverlayService.isRunning()) {
            sendSvcAction(EdgeOverlayService.ACTION_STOP);
        } else if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings();
        } else {
            startForegroundService(new Intent(this, EdgeOverlayService.class).setAction(EdgeOverlayService.ACTION_START));
        }
    }

    private void checkForUpdates(boolean manual) {
        if (manual && updateSub != null) {
            updateSub.setText("Checking...");
            updateSub.setTextColor(UiKit.TEXT_DIM);
        }
        AppUpdater.checkLatest(this, manual, new AppUpdater.CheckCallback() {
            @Override
            public void onUpdateAvailable(AppUpdater.ReleaseInfo info) {
                if (isFinishing() || isDestroyed()) return;
                availableUpdate = info;
                if (updateSub != null) {
                    updateSub.setText("v" + info.version + " available");
                    updateSub.setTextColor(UiKit.OK);
                }
                refreshStatus(false);
                showUpdateDialog(info);
            }

            @Override
            public void onUpToDate(String currentVersion) {
                if (isFinishing() || isDestroyed()) return;
                availableUpdate = null;
                if (updateSub != null) {
                    updateSub.setText(manual ? "Up to date · v" + currentVersion : "v" + currentVersion);
                    updateSub.setTextColor(UiKit.TEXT_DIM);
                }
                refreshStatus(false);
            }

            @Override
            public void onError(String reason) {
                if (isFinishing() || isDestroyed() || !manual) return;
                if (updateSub != null) {
                    updateSub.setText("GitHub unreachable");
                    updateSub.setTextColor(UiKit.WARN);
                }
            }
        });
    }

    private void showUpdateDialog(AppUpdater.ReleaseInfo info) {
        UpdateCheckJob.markNotified(this, info.tag);
        UpdateCheckJob.cancelNotification(this);
        dismissUpdateDialog();
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCanceledOnTouchOutside(false);

        LinearLayout sheet = vStack();
        sheet.setBackground(UiKit.glassCard(this, 26));
        sheet.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 14));

        sheet.addView(text("Update ready", 17.5f, UiKit.TEXT, TF_MEDIUM));

        String sizeStr = AppUpdater.formatBytes(info.sizeBytes);
        String meta = "v" + AppUpdater.getCurrentVersion(this) + "  →  v" + info.version
                + (sizeStr.isEmpty() ? "" : "  ·  " + sizeStr);
        TextView metaTv = text(meta, 12.5f, UiKit.OK, TF_MEDIUM);
        metaTv.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 12));
        sheet.addView(metaTv);

        if (info.notes != null && !info.notes.isEmpty()) {
            ScrollView notesScroll = new ScrollView(this);
            notesScroll.setVerticalScrollBarEnabled(false);
            TextView notesTv = text(info.notes, 13f, UiKit.TEXT_DIM, TF_REG);
            notesTv.setLineSpacing(UiKit.dpf(this, 2.5f), 1f);
            notesScroll.addView(notesTv);
            int maxNotesH = (int) (getResources().getDisplayMetrics().heightPixels * 0.26f);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            notesScroll.measure(
                    View.MeasureSpec.makeMeasureSpec((int) (getResources().getDisplayMetrics().widthPixels * 0.76f), View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            if (notesScroll.getMeasuredHeight() > maxNotesH) nLp.height = maxNotesH;
            nLp.bottomMargin = UiKit.dp(this, 12);
            sheet.addView(notesScroll, nLp);
        }

        FrameLayout barTrack = new FrameLayout(this);
        barTrack.setBackground(UiKit.roundRect(UiKit.SURFACE_HIGH, UiKit.dpf(this, 3)));
        barTrack.setVisibility(View.GONE);
        View barFill = new View(this);
        barFill.setBackground(UiKit.roundRect(UiKit.TEXT, UiKit.dpf(this, 3)));
        barTrack.addView(barFill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 5));
        bLp.bottomMargin = UiKit.dp(this, 8);
        sheet.addView(barTrack, bLp);

        TextView statusTv = text("", 12f, UiKit.TEXT_DIM, TF_REG);
        statusTv.setVisibility(View.GONE);
        statusTv.setPadding(0, 0, 0, UiKit.dp(this, 6));
        sheet.addView(statusTv);

        LinearLayout footer = hRow();
        footer.setGravity(Gravity.END);
        footer.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 2));

        TextView later = text("Later", 14f, UiKit.TEXT_DIM, TF_MEDIUM);
        later.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));
        later.setOnClickListener(v -> {
            if (!AppUpdater.isDownloading()) {
                pendingInstallUpdate = null;
                AppUpdater.dismissTag(info.tag);
                dismissUpdateDialog();
            }
        });

        TextView action = text("Update", 13.8f, UiKit.ACCENT_INK, TF_MEDIUM);
        action.setBackground(UiKit.glassWhitePill(this, 16));
        action.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 9), UiKit.dp(this, 20), UiKit.dp(this, 9));
        UiKit.addPressFeedback(action);
        action.setOnClickListener(v -> handleUpdateTap(info));
        footer.addView(later);
        footer.addView(action);
        sheet.addView(footer);

        showSheetDialog(dlg, sheet, 0.88f);
        updateDialog = dlg;
        updateDlgStatus = statusTv;
        updateDlgAction = action;
        updateDlgBarFill = barFill;
        updateDlgBarTrack = barTrack;
        dlg.setOnDismissListener(d -> {
            updateDialog = null;
            updateDlgStatus = null;
            updateDlgAction = null;
            updateDlgBarFill = null;
            updateDlgBarTrack = null;
        });
    }

    private void handleUpdateTap(AppUpdater.ReleaseInfo info) {
        if (AppUpdater.isDownloading()) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            pendingInstallUpdate = info;
            setUpdateDialogStatus("Allow installing updates, then return here.", UiKit.WARN);
            try {
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())), REQ_UNKNOWN_SOURCES);
            } catch (Throwable t) {
                Toast.makeText(this, "Enable Install unknown apps in Settings.", Toast.LENGTH_LONG).show();
            }
            return;
        }
        startUpdateDownload(info);
    }

    private void startUpdateDownload(AppUpdater.ReleaseInfo info) {
        if (updateDlgAction != null) {
            updateDlgAction.setEnabled(false);
            updateDlgAction.setAlpha(0.55f);
            updateDlgAction.setText("Downloading");
        }
        if (updateDlgBarTrack != null) {
            updateDlgBarTrack.setVisibility(View.VISIBLE);
            setUpdateBarFraction(0f);
        }
        setUpdateDialogStatus("Connecting...", UiKit.TEXT_DIM);

        AppUpdater.downloadAndInstall(this, info, new AppUpdater.ProgressCallback() {
            @Override
            public void onProgress(int percent, long downloadedBytes, long totalBytes) {
                if (isFinishing() || isDestroyed()) return;
                if (percent >= 0) {
                    setUpdateBarFraction(percent / 100f);
                    setUpdateDialogStatus(percent + "%", UiKit.TEXT_DIM);
                } else {
                    setUpdateDialogStatus(AppUpdater.formatBytes(downloadedBytes), UiKit.TEXT_DIM);
                }
            }

            @Override
            public void onInstalling() {
                if (isFinishing() || isDestroyed()) return;
                setUpdateBarFraction(1f);
                if (updateDlgAction != null) updateDlgAction.setText("Installing");
                setUpdateDialogStatus("Opening installer...", UiKit.OK);
            }

            @Override
            public void onError(String reason) {
                if (isFinishing() || isDestroyed()) return;
                if (updateDlgBarTrack != null) updateDlgBarTrack.setVisibility(View.GONE);
                if (updateDlgAction != null) {
                    updateDlgAction.setEnabled(true);
                    updateDlgAction.setAlpha(1f);
                    updateDlgAction.setText("Retry");
                }
                setUpdateDialogStatus(reason, UiKit.DANGER);
            }
        });
    }

    private void setUpdateDialogStatus(String msg, int color) {
        if (updateDlgStatus == null) return;
        updateDlgStatus.setText(msg);
        updateDlgStatus.setTextColor(color);
        updateDlgStatus.setVisibility(View.VISIBLE);
    }

    private void setUpdateBarFraction(float frac) {
        if (updateDlgBarTrack == null || updateDlgBarFill == null) return;
        int trackW = updateDlgBarTrack.getWidth();
        if (trackW <= 0) {
            updateDlgBarTrack.post(() -> setUpdateBarFraction(frac));
            return;
        }
        ViewGroup.LayoutParams flp = updateDlgBarFill.getLayoutParams();
        flp.width = Math.max(0, Math.round(trackW * Math.max(0f, Math.min(1f, frac))));
        updateDlgBarFill.setLayoutParams(flp);
    }

    private void dismissUpdateDialog() {
        if (updateDialog != null) {
            try { updateDialog.dismiss(); } catch (Throwable ignored) {}
            updateDialog = null;
        }
    }

    private void showAppPicker() {
        PackageManager pm = getPackageManager();
        List<ResolveInfo> resolved = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Collections.sort(resolved, (a, b) -> a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString()));

        Set<String> selected = prefs.getFavoriteSet();
        List<ResolveInfo> apps = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (ResolveInfo ri : resolved) {
            String p = ri.activityInfo.packageName;
            if (!p.equals(getPackageName()) && !seen.contains(p)) {
                seen.add(p);
                apps.add(ri);
            }
        }

        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = vStack();
        sheet.setBackground(UiKit.glassCard(this, 26));
        sheet.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 18), UiKit.dp(this, 16), UiKit.dp(this, 12));

        LinearLayout head = hRow();
        head.setPadding(UiKit.dp(this, 4), 0, UiKit.dp(this, 4), UiKit.dp(this, 12));
        head.addView(text("Pinned apps", 17f, UiKit.TEXT, TF_MEDIUM), weight1());
        TextView countLabel = text(selected.size() + " selected", 12f, UiKit.TEXT_DIM, TF_REG);
        head.addView(countLabel);
        sheet.addView(head);

        LinearLayout searchWrap = hRow();
        searchWrap.setBackground(UiKit.roundRectStroke(UiKit.SURFACE_HIGH, UiKit.dpf(this, 14), 1, 0x1EFFFFFF));
        searchWrap.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 2), UiKit.dp(this, 12), UiKit.dp(this, 2));
        UiKit.GlyphView sIcon = new UiKit.GlyphView(this, UiKit.Glyph.SEARCH, UiKit.TEXT_MUTED, 15.5f, false);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20));
        siLp.rightMargin = UiKit.dp(this, 8);
        searchWrap.addView(sIcon, siLp);

        EditText search = new EditText(this);
        search.setHint("Search");
        search.setHintTextColor(UiKit.TEXT_MUTED);
        search.setTextColor(UiKit.TEXT);
        search.setTextSize(14f);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setPadding(0, UiKit.dp(this, 9), 0, UiKit.dp(this, 9));
        searchWrap.addView(search, weight1());
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.bottomMargin = UiKit.dp(this, 10);
        sheet.addView(searchWrap, swLp);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout listCol = vStack();
        sv.addView(listCol);
        int listH = (int) (getResources().getDisplayMetrics().heightPixels * 0.48f);
        sheet.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listH));

        Runnable populate = () -> {
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            listCol.removeAllViews();
            for (ResolveInfo ri : apps) {
                String pkg = ri.activityInfo.packageName;
                String name = ri.loadLabel(pm).toString();
                if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q) && !pkg.toLowerCase(Locale.ROOT).contains(q)) {
                    continue;
                }
                LinearLayout row = hRow();
                row.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 8.5f), UiKit.dp(this, 6), UiKit.dp(this, 8.5f));

                ImageView iv = new ImageView(this);
                iv.setImageDrawable(ri.loadIcon(pm));
                iv.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), UiKit.dpf(MainActivity.this, 10));
                    }
                });
                iv.setClipToOutline(true);
                int isz = UiKit.dp(this, 34);
                LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(isz, isz);
                iLp.rightMargin = UiKit.dp(this, 12);
                row.addView(iv, iLp);

                TextView label = text(name, 14f, UiKit.TEXT, TF_REG);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(label, weight1());

                View dot = new View(this);
                int dsz = UiKit.dp(this, 18);
                styleCheckDot(dot, selected.contains(pkg));
                LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dsz, dsz);
                dLp.leftMargin = UiKit.dp(this, 10);
                row.addView(dot, dLp);

                row.setOnClickListener(v -> {
                    boolean now = !selected.remove(pkg);
                    if (now) selected.add(pkg);
                    styleCheckDot(dot, now);
                    countLabel.setText(selected.size() + " selected");
                });
                listCol.addView(row);
            }
        };
        populate.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { populate.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        LinearLayout footer = hRow();
        footer.setGravity(Gravity.END);
        footer.setPadding(0, UiKit.dp(this, 10), 0, UiKit.dp(this, 2));

        TextView cancel = text("Cancel", 14f, UiKit.TEXT_DIM, TF_MEDIUM);
        cancel.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));
        cancel.setOnClickListener(v -> dlg.dismiss());

        TextView save = text("Save", 13.8f, UiKit.ACCENT_INK, TF_MEDIUM);
        save.setBackground(UiKit.glassWhitePill(this, 16));
        save.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 9), UiKit.dp(this, 20), UiKit.dp(this, 9));
        UiKit.addPressFeedback(save);
        save.setOnClickListener(v -> {
            prefs.setFavorites(new ArrayList<>(selected));
            dlg.dismiss();
            refreshStatus(false);
            notifyRefresh();
        });
        footer.addView(cancel);
        footer.addView(save);
        sheet.addView(footer);
        showSheetDialog(dlg, sheet, 0.90f);
    }

    private void showSheetDialog(Dialog dlg, View content, float widthRatio) {
        dlg.setContentView(content);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams wlp = w.getAttributes();
            wlp.width = (int) (getResources().getDisplayMetrics().widthPixels * widthRatio);
            wlp.dimAmount = 0.66f;
            w.setAttributes(wlp);
            UiKit.applyDialogBlur(w, this, 18);
        }
        dlg.show();
    }

    private void styleCheckDot(View dot, boolean checked) {
        float r = UiKit.dpf(this, 9);
        if (checked) {
            dot.setBackground(UiKit.roundRectStroke(UiKit.TEXT, r, UiKit.dp(this, 4), 0xFF232730));
        } else {
            dot.setBackground(UiKit.roundRectStroke(Color.TRANSPARENT, r, UiKit.dp(this, 1.5f), 0x3DFFFFFF));
        }
    }

    private void refreshStatus(boolean animateSwitch) {
        if (masterSwitch == null) return;
        updateSegments();

        boolean on = EdgeOverlayService.isRunning();
        masterSwitch.setChecked(on, animateSwitch);
        fitSwitch.setChecked(prefs.isAutoFit(), animateSwitch);
        masterSub.setText(on ? "On" : "Off");
        masterSub.setTextColor(on ? UiKit.OK : UiKit.TEXT_DIM);

        boolean ovOk = Settings.canDrawOverlays(this);
        setDotColor(overlayDot, ovOk ? UiKit.OK : UiKit.WARN);
        overlaySub.setText(ovOk ? "Allowed" : "Required");

        boolean shAlive = false;
        boolean shPerm = false;
        try {
            shAlive = Shizuku.pingBinder();
            if (shAlive) shPerm = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {}

        String bindErr = EdgeOverlayService.isRunning() ? EdgeOverlayService.getLastBindError() : null;
        if (EdgeOverlayService.isAgentConnected()) {
            setDotColor(shizukuDot, UiKit.OK);
            shizukuSub.setText(EdgeOverlayService.isUsingDirectBridge() ? "Connected · Direct" : "Connected");
            shizukuAction.setText("");
        } else if (shAlive && shPerm && bindErr != null) {
            setDotColor(shizukuDot, UiKit.WARN);
            shizukuSub.setText(bindErr);
            shizukuAction.setText("Retry");
        } else if (shAlive && shPerm) {
            setDotColor(shizukuDot, UiKit.OK);
            if (!EdgeOverlayService.isRunning()) {
                shizukuSub.setText("Ready");
            } else {
                shizukuSub.setText(EdgeOverlayService.isDirectBinding() ? "Connecting (direct)..." : "Connecting...");
            }
            shizukuAction.setText(EdgeOverlayService.isRunning() ? "Retry" : "");
        } else if (shAlive) {
            setDotColor(shizukuDot, UiKit.WARN);
            shizukuSub.setText("Grant access");
            shizukuAction.setText("Grant");
        } else {
            setDotColor(shizukuDot, UiKit.DANGER);
            shizukuSub.setText("Stopped");
            shizukuAction.setText("Open");
        }

        List<String> favs = prefs.getFavorites();
        favSub.setText(favs.size() == 1 ? "1 pinned" : favs.size() + " pinned");
        updateFavPreviewStack(favs);

        // Sync top Dynamic Pill status
        if (availableUpdate != null) {
            islandMiniText.setText("v" + availableUpdate.version + " ready");
            setDotColor(islandMiniDot, UiKit.TEXT);
        } else {
            islandMiniText.setText("Aurora Float");
            int dot = on ? UiKit.OK : ((shAlive && shPerm && ovOk) ? UiKit.TEXT_MUTED : UiKit.WARN);
            setDotColor(islandMiniDot, dot);
        }
        islandBigSub.setText((on ? "Active" : "Off") + " · " + favs.size() + " pinned");
        islandPrimaryBtn.setText(on ? "Turn off" : "Turn on");
        islandPrimaryBtn.setTextColor(on ? 0xFFFFB8B8 : UiKit.ACCENT_INK);
        islandPrimaryBtn.setBackground(on ? UiKit.glassDangerPill(this, 15) : UiKit.glassWhitePill(this, 15));
        islandSecondBtn.setText(availableUpdate != null ? "Update" : "Test window");
    }

    private void updateFavPreviewStack(List<String> favs) {
        favPreviewStack.removeAllViews();
        PackageManager pm = getPackageManager();
        int sz = UiKit.dp(this, 24);
        int step = UiKit.dp(this, 15);
        int shown = 0;
        for (String pkg : favs) {
            if (shown >= 3) break;
            Drawable d;
            try {
                if (pm.getLaunchIntentForPackage(pkg) == null) continue;
                d = pm.getApplicationIcon(pkg);
            } catch (Throwable t) {
                continue;
            }
            FrameLayout ring = new FrameLayout(this);
            ring.setBackground(UiKit.roundRectStroke(UiKit.SURFACE, sz * 0.5f, 1, 0x28FFFFFF));
            int pad = UiKit.dp(this, 1.5f);
            ring.setPadding(pad, pad, pad, pad);
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(d);
            iv.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            iv.setClipToOutline(true);
            ring.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            FrameLayout.LayoutParams rLp = new FrameLayout.LayoutParams(sz, sz);
            rLp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
            rLp.leftMargin = shown * step;
            favPreviewStack.addView(ring, rLp);
            shown++;
        }
        favPreviewStack.setVisibility(shown > 0 ? View.VISIBLE : View.GONE);
    }

    private void updateSegments() {
        boolean r = prefs.isRightSide();
        styleSeg(leftTab, !r);
        styleSeg(rightTab, r);

        boolean surf = prefs.useHwcSurfaceView();
        styleSeg(engSurfTab, surf);
        styleSeg(engTexTab, !surf);

        int sc = prefs.getRenderScalePct();
        styleSeg(sc60Tab, sc <= 60);
        styleSeg(sc75Tab, sc > 60 && sc < 95);
        styleSeg(sc100Tab, sc >= 95);

        int fps = prefs.getTargetFps();
        styleSeg(fps30Tab, fps > 0 && fps <= 30);
        styleSeg(fps60Tab, fps > 30 && fps <= 60);
        styleSeg(fpsAutoTab, fps == 0 || fps > 60);
    }

    private void launchPreview() {
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings();
            return;
        }
        try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                requestShizuku();
                return;
            }
        } catch (Throwable ignored) {}
        startForegroundService(new Intent(this, EdgeOverlayService.class)
                .setAction(EdgeOverlayService.ACTION_LAUNCH_PKG)
                .putExtra(EdgeOverlayService.EXTRA_PKG, "com.android.settings"));
    }

    private void requestShizuku() {
        try {
            if (!Shizuku.pingBinder()) {
                Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                if (i != null) startActivity(i);
                else Toast.makeText(this, "Shizuku is not installed", Toast.LENGTH_SHORT).show();
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(REQ_SHIZUKU);
            } else if (EdgeOverlayService.isRunning()) {
                sendSvcAction(EdgeOverlayService.ACTION_REFRESH);
            }
        } catch (Throwable t) {
            Toast.makeText(this, "Could not reach Shizuku", Toast.LENGTH_SHORT).show();
        }
    }

    private void openOverlaySettings() {
        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
    }

    private void notifyRefresh() {
        if (EdgeOverlayService.isRunning()) sendSvcAction(EdgeOverlayService.ACTION_REFRESH);
    }

    private void sendSvcAction(String action) {
        startService(new Intent(this, EdgeOverlayService.class).setAction(action));
    }

    private TextView sectionHeader(String label) {
        TextView tv = text(label, 10.8f, UiKit.TEXT_MUTED, TF_MEDIUM);
        tv.setLetterSpacing(0.09f);
        tv.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 18), 0, UiKit.dp(this, 7));
        return tv;
    }

    private TextView footnote(String msg) {
        TextView tv = text(msg, 11.6f, UiKit.TEXT_MUTED, TF_REG);
        tv.setLineSpacing(UiKit.dpf(this, 2.2f), 1f);
        tv.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 7), UiKit.dp(this, 6), 0);
        return tv;
    }

    private LinearLayout makeGroup() {
        LinearLayout g = vStack();
        g.setBackground(UiKit.glassCard(this, 22));
        return g;
    }

    private LinearLayout makeTapRow(Runnable onClick) {
        LinearLayout r = hRow();
        r.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12.5f), UiKit.dp(this, 14), UiKit.dp(this, 12.5f));
        r.setClickable(true);
        r.setOnClickListener(v -> onClick.run());
        UiKit.addPressFeedback(r);
        return r;
    }

    private LinearLayout segRow(String title) {
        LinearLayout r = hRow();
        r.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10.5f), UiKit.dp(this, 12), UiKit.dp(this, 10.5f));
        r.addView(text(title, 14.3f, UiKit.TEXT, TF_REG), weight1());
        return r;
    }

    private interface IntSink { void accept(int value); }

    private LinearLayout sliderRow(String title, int min, int max, int current, String unit, IntSink sink) {
        LinearLayout box = vStack();
        box.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 11), UiKit.dp(this, 16), UiKit.dp(this, 8));

        LinearLayout top = hRow();
        top.addView(text(title, 14.2f, UiKit.TEXT, TF_REG), weight1());
        TextView readout = text(current + unit, 12.4f, UiKit.TEXT_DIM, TF_MEDIUM);
        readout.setFontFeatureSettings("tnum");
        top.addView(readout);
        box.addView(top);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, Math.min(max - min, current - min)));
        UiKit.styleSeekBar(this, sb);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                readout.setText(v + unit);
                if (fromUser) sink.accept(v);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(this, 2);
        box.addView(sb, sLp);
        return box;
    }

    private LinearLayout makeSegTrack() {
        LinearLayout t = hRow();
        int pad = UiKit.dp(this, 3);
        t.setPadding(pad, pad, pad, pad);
        t.setBackground(UiKit.roundRectStroke(0xFF0A0B0F, UiKit.dpf(this, 12), 1, 0x1AFFFFFF));
        return t;
    }

    private TextView makeSegOption(String label, Runnable onClick) {
        TextView tv = text(label, 12f, UiKit.TEXT_DIM, TF_MEDIUM);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private void styleSeg(TextView tv, boolean active) {
        if (tv == null) return;
        tv.setBackground(active ? UiKit.glassDroplet(this, 9) : null);
        tv.setTextColor(active ? UiKit.TEXT : UiKit.TEXT_DIM);
    }

    private View leadingIcon(UiKit.Glyph g) {
        UiKit.GlyphView gv = new UiKit.GlyphView(this, g, 0xFFB5BCC8, 18.5f, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 24), UiKit.dp(this, 24));
        lp.rightMargin = UiKit.dp(this, 13);
        gv.setLayoutParams(lp);
        return gv;
    }

    private View chevron() {
        UiKit.GlyphView gv = new UiKit.GlyphView(this, UiKit.Glyph.CHEVRON_RIGHT, UiKit.TEXT_MUTED, 14.5f, false);
        gv.setLayoutParams(new LinearLayout.LayoutParams(UiKit.dp(this, 18), UiKit.dp(this, 18)));
        return gv;
    }

    private View statusDot() {
        View d = new View(this);
        int sz = UiKit.dp(this, 6);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.rightMargin = UiKit.dp(this, 6);
        d.setLayoutParams(lp);
        return d;
    }

    private void setDotColor(View d, int color) {
        d.setBackground(UiKit.roundRect(color, UiKit.dpf(this, 4)));
    }

    private View insetDivider() {
        View d = new View(this);
        d.setBackgroundColor(UiKit.HAIRLINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = UiKit.dp(this, 53);
        d.setLayoutParams(lp);
        return d;
    }

    private View fullDivider() {
        View d = new View(this);
        d.setBackgroundColor(UiKit.HAIRLINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = UiKit.dp(this, 16);
        lp.rightMargin = UiKit.dp(this, 16);
        d.setLayoutParams(lp);
        return d;
    }

    private LinearLayout hRow() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout vStack() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(String s, float sp, int color, Typeface tf) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setTypeface(tf);
        return tv;
    }

    private LinearLayout.LayoutParams weight1() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private LinearLayout.LayoutParams segWidth(int widthDp) {
        return new LinearLayout.LayoutParams(UiKit.dp(this, widthDp), ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
