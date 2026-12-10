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

public final class MainActivity extends Activity {
    private static final int REQ_SHIZUKU = 2001;
    private static final int REQ_UNKNOWN_SOURCES = 2002;
    private static final Typeface TF_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface TF_REG = Typeface.create("sans-serif", Typeface.NORMAL);

    private Prefs prefs;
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

    private final Shizuku.OnRequestPermissionResultListener permListener = (code, result) -> runOnUiThread(() -> {
        refreshStatus(true);
        if (result == PackageManager.PERMISSION_GRANTED && EdgeOverlayService.isRunning()) {
            sendSvcAction(EdgeOverlayService.ACTION_REFRESH);
        }
    });

    private final BroadcastReceiver stateRx = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshStatus(true);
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
                setUpdateDialogStatus("Update cancelled.", UiKit.TEXT_DIM);
            } else if (msg != null && !msg.isEmpty()) {
                setUpdateDialogStatus(msg, UiKit.DANGER);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        Shizuku.addRequestPermissionResultListener(permListener);
        setContentView(buildUi());
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateRx, new IntentFilter(EdgeOverlayService.BROADCAST_STATE), Context.RECEIVER_NOT_EXPORTED);
            registerReceiver(installStatusRx, new IntentFilter(AppUpdater.BROADCAST_INSTALL_STATUS), Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateRx, new IntentFilter(EdgeOverlayService.BROADCAST_STATE));
            registerReceiver(installStatusRx, new IntentFilter(AppUpdater.BROADCAST_INSTALL_STATUS));
        }
        refreshStatus(false);
        checkForUpdates(false);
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
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener);
        try { unregisterReceiver(stateRx); } catch (Throwable ignored) {}
        try { unregisterReceiver(installStatusRx); } catch (Throwable ignored) {}
        dismissUpdateDialog();
        super.onDestroy();
    }

    private View buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(UiKit.BG);

        UiKit.AuroraBackdrop glow = new UiKit.AuroraBackdrop(this);
        frame.addView(glow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 220)));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int side = UiKit.dp(this, 18);
        col.setPadding(side, UiKit.dp(this, 24), side, UiKit.dp(this, 36));

        // Editorial header: inline mark + wordmark + quiet version tag
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(UiKit.dp(this, 2), 0, UiKit.dp(this, 2), UiKit.dp(this, 22));

        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_launcher);
        int mSz = UiKit.dp(this, 34);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(mSz, mSz);
        mLp.rightMargin = UiKit.dp(this, 12);
        topBar.addView(mark, mLp);

        TextView wordmark = text("Aurora Float", 21f, UiKit.TEXT, TF_MEDIUM);
        wordmark.setLetterSpacing(-0.02f);
        topBar.addView(wordmark, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView ver = text(AppUpdater.getCurrentVersion(this), 12f, UiKit.TEXT_MUTED, TF_REG);
        ver.setOnClickListener(v -> checkForUpdates(true));
        topBar.addView(ver);
        col.addView(topBar);

        // Master service toggle row
        LinearLayout masterGroup = makeGroup();
        LinearLayout masterRow = makeTapRow(() -> {
            if (EdgeOverlayService.isRunning()) {
                sendSvcAction(EdgeOverlayService.ACTION_STOP);
            } else if (!Settings.canDrawOverlays(this)) {
                openOverlaySettings();
            } else {
                startForegroundService(new Intent(this, EdgeOverlayService.class).setAction(EdgeOverlayService.ACTION_START));
            }
        });
        masterRow.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 15), UiKit.dp(this, 16), UiKit.dp(this, 15));
        LinearLayout masterText = vStack();
        masterText.addView(text("Edge handle", 15.5f, UiKit.TEXT, TF_MEDIUM));
        masterSub = text("Off", 12.5f, UiKit.TEXT_DIM, TF_REG);
        masterSub.setPadding(0, UiKit.dp(this, 1), 0, 0);
        masterText.addView(masterSub);
        masterRow.addView(masterText, weight1());

        masterSwitch = new UiKit.ToggleSwitch(this);
        masterRow.addView(masterSwitch);
        masterGroup.addView(masterRow);
        col.addView(masterGroup);

        // ACCESS group
        col.addView(sectionHeader("ACCESS"));
        LinearLayout accessGroup = makeGroup();

        LinearLayout shRow = makeTapRow(this::requestShizuku);
        shRow.addView(leadingIcon(UiKit.Glyph.SHIZUKU_LINK, UiKit.TEXT_DIM));
        LinearLayout shCol = vStack();
        shCol.addView(text("Shizuku", 14.5f, UiKit.TEXT, TF_REG));
        LinearLayout shStatusLine = new LinearLayout(this);
        shStatusLine.setOrientation(LinearLayout.HORIZONTAL);
        shStatusLine.setGravity(Gravity.CENTER_VERTICAL);
        shStatusLine.setPadding(0, UiKit.dp(this, 2), 0, 0);
        shizukuDot = statusDot();
        shStatusLine.addView(shizukuDot);
        shizukuSub = text("Checking", 12f, UiKit.TEXT_DIM, TF_REG);
        shStatusLine.addView(shizukuSub);
        shCol.addView(shStatusLine);
        shRow.addView(shCol, weight1());
        shizukuAction = text("", 12.5f, UiKit.AURORA, TF_MEDIUM);
        shRow.addView(shizukuAction);
        accessGroup.addView(shRow);

        accessGroup.addView(insetDivider());

        LinearLayout ovRow = makeTapRow(this::openOverlaySettings);
        ovRow.addView(leadingIcon(UiKit.Glyph.LAYERS, UiKit.TEXT_DIM));
        LinearLayout ovCol = vStack();
        ovCol.addView(text("Display over apps", 14.5f, UiKit.TEXT, TF_REG));
        LinearLayout ovStatusLine = new LinearLayout(this);
        ovStatusLine.setOrientation(LinearLayout.HORIZONTAL);
        ovStatusLine.setGravity(Gravity.CENTER_VERTICAL);
        ovStatusLine.setPadding(0, UiKit.dp(this, 2), 0, 0);
        overlayDot = statusDot();
        ovStatusLine.addView(overlayDot);
        overlaySub = text("Checking", 12f, UiKit.TEXT_DIM, TF_REG);
        ovStatusLine.addView(overlaySub);
        ovCol.addView(ovStatusLine);
        ovRow.addView(ovCol, weight1());
        ovRow.addView(chevron());
        accessGroup.addView(ovRow);
        col.addView(accessGroup);

        // APPS group
        col.addView(sectionHeader("APPS"));
        LinearLayout appsGroup = makeGroup();

        LinearLayout favRow = makeTapRow(this::showAppPicker);
        favRow.addView(leadingIcon(UiKit.Glyph.APPS, UiKit.TEXT_DIM));
        LinearLayout favCol = vStack();
        favCol.addView(text("Sidebar apps", 14.5f, UiKit.TEXT, TF_REG));
        favSub = text("", 12f, UiKit.TEXT_DIM, TF_REG);
        favSub.setPadding(0, UiKit.dp(this, 1), 0, 0);
        favCol.addView(favSub);
        favRow.addView(favCol, weight1());

        favPreviewStack = new FrameLayout(this);
        LinearLayout.LayoutParams fpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 26));
        fpLp.rightMargin = UiKit.dp(this, 4);
        favRow.addView(favPreviewStack, fpLp);
        favRow.addView(chevron());
        appsGroup.addView(favRow);

        appsGroup.addView(insetDivider());

        LinearLayout prevRow = makeTapRow(this::launchPreview);
        prevRow.addView(leadingIcon(UiKit.Glyph.WINDOW_PREVIEW, UiKit.TEXT_DIM));
        LinearLayout prevCol = vStack();
        prevCol.addView(text("Open preview", 14.5f, UiKit.TEXT, TF_REG));
        TextView prevSub = text("Launches Settings in a window", 12f, UiKit.TEXT_DIM, TF_REG);
        prevSub.setPadding(0, UiKit.dp(this, 1), 0, 0);
        prevCol.addView(prevSub);
        prevRow.addView(prevCol, weight1());
        prevRow.addView(chevron());
        appsGroup.addView(prevRow);
        col.addView(appsGroup);

        // HANDLE group
        col.addView(sectionHeader("HANDLE"));
        LinearLayout handleGroup = makeGroup();
        int gp = UiKit.dp(this, 16);

        LinearLayout sideBox = new LinearLayout(this);
        sideBox.setOrientation(LinearLayout.HORIZONTAL);
        sideBox.setGravity(Gravity.CENTER_VERTICAL);
        sideBox.setPadding(gp, UiKit.dp(this, 12), gp, UiKit.dp(this, 12));
        sideBox.addView(text("Position", 14.5f, UiKit.TEXT, TF_REG), weight1());
        LinearLayout sideSeg = makeSegTrack();
        leftTab = makeSegOption("Left", () -> { prefs.setRightSide(false); updateSegments(); notifyRefresh(); });
        rightTab = makeSegOption("Right", () -> { prefs.setRightSide(true); updateSegments(); notifyRefresh(); });
        sideSeg.addView(leftTab, segWidth(68));
        sideSeg.addView(rightTab, segWidth(68));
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
        col.addView(footnote("Press and hold the handle on screen to slide it up or down."));

        // WINDOW group
        col.addView(sectionHeader("WINDOW"));
        LinearLayout winGroup = makeGroup();

        LinearLayout rendBox = segRow("Renderer");
        LinearLayout rendSeg = makeSegTrack();
        engSurfTab = makeSegOption("Surface", () -> { prefs.setUseHwcSurfaceView(true); updateSegments(); });
        engTexTab = makeSegOption("Texture", () -> { prefs.setUseHwcSurfaceView(false); updateSegments(); });
        rendSeg.addView(engSurfTab, segWidth(76));
        rendSeg.addView(engTexTab, segWidth(76));
        rendBox.addView(rendSeg);
        winGroup.addView(rendBox);

        winGroup.addView(fullDivider());

        LinearLayout scaleBox = segRow("Scale");
        LinearLayout scaleSeg = makeSegTrack();
        sc60Tab = makeSegOption("60%", () -> { prefs.setRenderScalePct(60); updateSegments(); notifyRefresh(); });
        sc75Tab = makeSegOption("75%", () -> { prefs.setRenderScalePct(75); updateSegments(); notifyRefresh(); });
        sc100Tab = makeSegOption("100%", () -> { prefs.setRenderScalePct(100); updateSegments(); notifyRefresh(); });
        scaleSeg.addView(sc60Tab, segWidth(50));
        scaleSeg.addView(sc75Tab, segWidth(50));
        scaleSeg.addView(sc100Tab, segWidth(54));
        scaleBox.addView(scaleSeg);
        winGroup.addView(scaleBox);

        winGroup.addView(fullDivider());

        LinearLayout fpsBox = segRow("Frame cap");
        LinearLayout fpsSeg = makeSegTrack();
        fps30Tab = makeSegOption("30", () -> { prefs.setTargetFps(30); updateSegments(); });
        fps60Tab = makeSegOption("60", () -> { prefs.setTargetFps(60); updateSegments(); });
        fpsAutoTab = makeSegOption("Auto", () -> { prefs.setTargetFps(0); updateSegments(); });
        fpsSeg.addView(fps30Tab, segWidth(46));
        fpsSeg.addView(fps60Tab, segWidth(46));
        fpsSeg.addView(fpsAutoTab, segWidth(54));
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
        TextView fitSub = text("Keep phone proportions when small", 12f, UiKit.TEXT_DIM, TF_REG);
        fitSub.setPadding(0, UiKit.dp(this, 1), 0, 0);
        fitCol.addView(fitSub);
        fitRow.addView(fitCol, weight1());
        fitSwitch = new UiKit.ToggleSwitch(this);
        fitRow.addView(fitSwitch);
        winGroup.addView(fitRow);

        winGroup.addView(fullDivider());
        winGroup.addView(sliderRow("Density", 130, 300, prefs.getWindowDpi(), " dpi", v -> {
            prefs.setWindowDpi(v);
            notifyRefresh();
        }));
        col.addView(winGroup);
        col.addView(footnote("Tap the top pill inside a window for 9:16, 9:19, 16:9 and opacity. Closing a window stops the app."));

        col.addView(sectionHeader("UPDATES"));
        LinearLayout updGroup = makeGroup();
        LinearLayout updRow = makeTapRow(() -> {
            if (availableUpdate != null) {
                showUpdateDialog(availableUpdate);
            } else {
                checkForUpdates(true);
            }
        });
        updRow.addView(leadingIcon(UiKit.Glyph.DOWNLOAD, UiKit.TEXT_DIM));
        LinearLayout updCol = vStack();
        updCol.addView(text("App updates", 14.5f, UiKit.TEXT, TF_REG));
        updateSub = text("Version " + AppUpdater.getCurrentVersion(this), 12f, UiKit.TEXT_DIM, TF_REG);
        updateSub.setPadding(0, UiKit.dp(this, 2), 0, 0);
        updCol.addView(updateSub);
        updRow.addView(updCol, weight1());
        updRow.addView(chevron());
        updGroup.addView(updRow);
        col.addView(updGroup);

        sv.addView(col);
        frame.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return frame;
    }

    private void checkForUpdates(boolean manual) {
        if (manual && updateSub != null) {
            updateSub.setText("Checking for updates...");
            updateSub.setTextColor(UiKit.TEXT_DIM);
        }
        AppUpdater.checkLatest(this, manual, new AppUpdater.CheckCallback() {
            @Override
            public void onUpdateAvailable(AppUpdater.ReleaseInfo info) {
                if (isFinishing() || isDestroyed()) return;
                availableUpdate = info;
                if (updateSub != null) {
                    updateSub.setText("Version " + info.version + " available");
                    updateSub.setTextColor(UiKit.AURORA);
                }
                showUpdateDialog(info);
            }

            @Override
            public void onUpToDate(String currentVersion) {
                if (isFinishing() || isDestroyed()) return;
                availableUpdate = null;
                if (updateSub != null) {
                    updateSub.setText(manual ? "Up to date (" + currentVersion + ")" : "Version " + currentVersion);
                    updateSub.setTextColor(UiKit.TEXT_DIM);
                }
            }

            @Override
            public void onError(String reason) {
                if (isFinishing() || isDestroyed() || !manual) return;
                if (updateSub != null) {
                    updateSub.setText("Could not reach GitHub");
                    updateSub.setTextColor(UiKit.WARN);
                }
            }
        });
    }

    private void showUpdateDialog(AppUpdater.ReleaseInfo info) {
        dismissUpdateDialog();
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCanceledOnTouchOutside(false);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(UiKit.roundRectStroke(UiKit.SURFACE, UiKit.dpf(this, 24), UiKit.dp(this, 1), UiKit.BORDER_DOCK));
        sheet.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 14));

        sheet.addView(text("Update available", 17.5f, UiKit.TEXT, TF_MEDIUM));

        String sizeStr = AppUpdater.formatBytes(info.sizeBytes);
        String meta = AppUpdater.getCurrentVersion(this) + "  →  " + info.version
                + (sizeStr.isEmpty() ? "" : "  ·  " + sizeStr);
        TextView metaTv = text(meta, 12.5f, UiKit.AURORA, TF_MEDIUM);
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
            if (notesScroll.getMeasuredHeight() > maxNotesH) {
                nLp.height = maxNotesH;
            }
            nLp.bottomMargin = UiKit.dp(this, 12);
            sheet.addView(notesScroll, nLp);
        }

        FrameLayout barTrack = new FrameLayout(this);
        barTrack.setBackground(UiKit.roundRect(UiKit.SURFACE_HIGH, UiKit.dpf(this, 3)));
        barTrack.setVisibility(View.GONE);
        View barFill = new View(this);
        barFill.setBackground(UiKit.roundRect(UiKit.AURORA, UiKit.dpf(this, 3)));
        barTrack.addView(barFill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 5));
        bLp.bottomMargin = UiKit.dp(this, 8);
        sheet.addView(barTrack, bLp);

        TextView statusTv = text("", 12f, UiKit.TEXT_DIM, TF_REG);
        statusTv.setVisibility(View.GONE);
        statusTv.setPadding(0, 0, 0, UiKit.dp(this, 6));
        sheet.addView(statusTv);

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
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

        TextView action = text("Update", 14f, 0xFF0A1417, TF_MEDIUM);
        action.setBackground(UiKit.roundRect(UiKit.AURORA, UiKit.dpf(this, 16)));
        action.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 9), UiKit.dp(this, 20), UiKit.dp(this, 9));
        action.setOnClickListener(v -> handleUpdateTap(info));
        footer.addView(later);
        footer.addView(action);
        sheet.addView(footer);

        dlg.setContentView(sheet);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams wlp = w.getAttributes();
            wlp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f);
            wlp.dimAmount = 0.62f;
            w.setAttributes(wlp);
        }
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
        dlg.show();
    }

    private void handleUpdateTap(AppUpdater.ReleaseInfo info) {
        if (AppUpdater.isDownloading()) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            pendingInstallUpdate = info;
            setUpdateDialogStatus("Allow Aurora Float to install updates, then return here.", UiKit.WARN);
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivityForResult(i, REQ_UNKNOWN_SOURCES);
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
                    setUpdateDialogStatus("Downloading " + percent + "%", UiKit.TEXT_DIM);
                } else {
                    setUpdateDialogStatus("Downloading " + AppUpdater.formatBytes(downloadedBytes), UiKit.TEXT_DIM);
                }
            }

            @Override
            public void onInstalling() {
                if (isFinishing() || isDestroyed()) return;
                setUpdateBarFraction(1f);
                if (updateDlgAction != null) updateDlgAction.setText("Installing");
                setUpdateDialogStatus("Opening installer...", UiKit.AURORA);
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

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(UiKit.roundRectStroke(UiKit.SURFACE, UiKit.dpf(this, 24), UiKit.dp(this, 1), UiKit.BORDER_DOCK));
        sheet.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 18), UiKit.dp(this, 16), UiKit.dp(this, 12));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(UiKit.dp(this, 4), 0, UiKit.dp(this, 4), UiKit.dp(this, 14));
        head.addView(text("Sidebar apps", 17f, UiKit.TEXT, TF_MEDIUM), weight1());
        TextView countLabel = text(selected.size() + " selected", 12f, UiKit.TEXT_DIM, TF_REG);
        head.addView(countLabel);
        sheet.addView(head);

        LinearLayout searchWrap = new LinearLayout(this);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(UiKit.roundRect(UiKit.SURFACE_HIGH, UiKit.dpf(this, 14)));
        searchWrap.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 2), UiKit.dp(this, 12), UiKit.dp(this, 2));
        UiKit.GlyphView sIcon = new UiKit.GlyphView(this, UiKit.Glyph.SEARCH, UiKit.TEXT_MUTED, 15.5f, false);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20));
        siLp.rightMargin = UiKit.dp(this, 8);
        searchWrap.addView(sIcon, siLp);

        EditText search = new EditText(this);
        search.setHint("Filter apps");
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
        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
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
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 8), UiKit.dp(this, 6), UiKit.dp(this, 8));

                ImageView iv = new ImageView(this);
                iv.setImageDrawable(ri.loadIcon(pm));
                int isz = UiKit.dp(this, 32);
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
                    boolean now;
                    if (selected.contains(pkg)) {
                        selected.remove(pkg);
                        now = false;
                    } else {
                        selected.add(pkg);
                        now = true;
                    }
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

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        footer.setPadding(0, UiKit.dp(this, 10), 0, UiKit.dp(this, 2));

        TextView cancel = text("Cancel", 14f, UiKit.TEXT_DIM, TF_MEDIUM);
        cancel.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));
        cancel.setOnClickListener(v -> dlg.dismiss());

        TextView save = text("Save", 14f, 0xFF0A1417, TF_MEDIUM);
        save.setBackground(UiKit.roundRect(UiKit.AURORA, UiKit.dpf(this, 16)));
        save.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 9), UiKit.dp(this, 20), UiKit.dp(this, 9));
        save.setOnClickListener(v -> {
            prefs.setFavorites(new ArrayList<>(selected));
            dlg.dismiss();
            refreshStatus(false);
            notifyRefresh();
        });
        footer.addView(cancel);
        footer.addView(save);
        sheet.addView(footer);

        dlg.setContentView(sheet);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams wlp = w.getAttributes();
            wlp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.90f);
            wlp.dimAmount = 0.62f;
            w.setAttributes(wlp);
        }
        dlg.show();
    }

    private void styleCheckDot(View dot, boolean checked) {
        float r = UiKit.dpf(this, 9);
        if (checked) {
            dot.setBackground(UiKit.roundRectStroke(UiKit.AURORA, r, UiKit.dp(this, 4), 0xFF1C292A));
        } else {
            dot.setBackground(UiKit.roundRectStroke(Color.TRANSPARENT, r, UiKit.dp(this, 1.5f), 0x3DFFFFFF));
        }
    }

    private void refreshStatus(boolean animateSwitch) {
        updateSegments();

        boolean on = EdgeOverlayService.isRunning();
        masterSwitch.setChecked(on, animateSwitch);
        fitSwitch.setChecked(prefs.isAutoFit(), animateSwitch);
        masterSub.setText(on ? "Active" : "Off");
        masterSub.setTextColor(on ? UiKit.AURORA : UiKit.TEXT_DIM);

        boolean ovOk = Settings.canDrawOverlays(this);
        setDotColor(overlayDot, ovOk ? UiKit.OK : UiKit.WARN);
        overlaySub.setText(ovOk ? "Allowed" : "Required");

        boolean shAlive = false;
        boolean shPerm = false;
        try {
            shAlive = Shizuku.pingBinder();
            if (shAlive) shPerm = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {}

        if (EdgeOverlayService.isAgentConnected()) {
            setDotColor(shizukuDot, UiKit.OK);
            shizukuSub.setText("Connected");
            shizukuAction.setText("");
        } else if (shAlive && shPerm) {
            setDotColor(shizukuDot, UiKit.OK);
            shizukuSub.setText("Ready");
            shizukuAction.setText("");
        } else if (shAlive) {
            setDotColor(shizukuDot, UiKit.WARN);
            shizukuSub.setText("Permission needed");
            shizukuAction.setText("Allow");
        } else {
            setDotColor(shizukuDot, UiKit.DANGER);
            shizukuSub.setText("Not running");
            shizukuAction.setText("Open");
        }

        List<String> favs = prefs.getFavorites();
        favSub.setText(favs.size() == 1 ? "1 pinned" : favs.size() + " pinned");
        updateFavPreviewStack(favs);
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
            ring.setBackground(UiKit.roundRect(UiKit.SURFACE, sz * 0.5f));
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
        Intent i = new Intent(this, EdgeOverlayService.class)
                .setAction(EdgeOverlayService.ACTION_LAUNCH_PKG)
                .putExtra(EdgeOverlayService.EXTRA_PKG, "com.android.settings");
        startForegroundService(i);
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

    // --- Compact layout primitives ---

    private TextView sectionHeader(String label) {
        TextView tv = text(label, 11f, UiKit.TEXT_MUTED, TF_MEDIUM);
        tv.setLetterSpacing(0.09f);
        tv.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 20), 0, UiKit.dp(this, 7));
        return tv;
    }

    private TextView footnote(String msg) {
        TextView tv = text(msg, 11.5f, UiKit.TEXT_MUTED, TF_REG);
        tv.setLineSpacing(UiKit.dpf(this, 2.5f), 1f);
        tv.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 7), UiKit.dp(this, 6), 0);
        return tv;
    }

    private LinearLayout makeGroup() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(UiKit.roundRectStroke(UiKit.SURFACE, UiKit.dpf(this, 18), UiKit.dp(this, 1), UiKit.HAIRLINE));
        return g;
    }

    private LinearLayout makeTapRow(Runnable onClick) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 13), UiKit.dp(this, 14), UiKit.dp(this, 13));
        r.setClickable(true);
        r.setOnClickListener(v -> onClick.run());
        UiKit.addPressFeedback(r);
        return r;
    }

    private LinearLayout segRow(String title) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 11), UiKit.dp(this, 12), UiKit.dp(this, 11));
        r.addView(text(title, 14.5f, UiKit.TEXT, TF_REG), weight1());
        return r;
    }

    private interface IntSink { void accept(int value); }

    private LinearLayout sliderRow(String title, int min, int max, int current, String unit, IntSink sink) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 11), UiKit.dp(this, 16), UiKit.dp(this, 9));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(title, 14f, UiKit.TEXT, TF_REG), weight1());
        TextView readout = text(current + unit, 12.5f, UiKit.TEXT_DIM, TF_MEDIUM);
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
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.HORIZONTAL);
        int pad = UiKit.dp(this, 3);
        t.setPadding(pad, pad, pad, pad);
        t.setBackground(UiKit.roundRect(UiKit.SURFACE_HIGH, UiKit.dpf(this, 11)));
        return t;
    }

    private TextView makeSegOption(String label, Runnable onClick) {
        TextView tv = text(label, 12.2f, UiKit.TEXT_DIM, TF_MEDIUM);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private void styleSeg(TextView tv, boolean active) {
        if (tv == null) return;
        tv.setBackground(active
                ? UiKit.roundRectStroke(UiKit.SEG_ACTIVE, UiKit.dpf(this, 8.5f), UiKit.dp(this, 0.8f), 0x20FFFFFF)
                : null);
        tv.setTextColor(active ? UiKit.TEXT : UiKit.TEXT_DIM);
    }

    private View leadingIcon(UiKit.Glyph g, int tint) {
        UiKit.GlyphView gv = new UiKit.GlyphView(this, g, tint, 18f, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(this, 24), UiKit.dp(this, 24));
        lp.rightMargin = UiKit.dp(this, 13);
        gv.setLayoutParams(lp);
        return gv;
    }

    private View chevron() {
        UiKit.GlyphView gv = new UiKit.GlyphView(this, UiKit.Glyph.CHEVRON_RIGHT, UiKit.TEXT_MUTED, 15f, false);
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
        d.setBackground(UiKit.roundRect(color, UiKit.dpf(this, 3)));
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
