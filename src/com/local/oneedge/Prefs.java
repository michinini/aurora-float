package com.local.oneedge;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class Prefs {
    private static final String NAME = "oneedge_prefs";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_RIGHT_SIDE = "right_side";
    private static final String KEY_HANDLE_Y = "handle_y_ratio";
    private static final String KEY_HANDLE_H = "handle_height_dp";
    private static final String KEY_HANDLE_W = "handle_width_dp";
    private static final String KEY_HANDLE_ALPHA = "handle_alpha_pct";
    private static final String KEY_WIN_DPI = "win_dpi";
    private static final String KEY_LAST_W = "last_win_w";
    private static final String KEY_LAST_H = "last_win_h";
    private static final String KEY_FAVS = "favorites";
    private static final String KEY_FAVS_INIT = "favorites_initialized";
    private static final String KEY_GAMING = "gaming_active";
    private static final String KEY_HWC_SURFACE = "use_hwc_surfaceview";
    private static final String KEY_RENDER_SCALE = "render_scale_pct";
    private static final String KEY_TARGET_FPS = "target_fps";
    private static final String KEY_AUTO_FIT = "auto_fit_layout";

    private static final List<String> DEFAULT_CANDIDATES = Arrays.asList(
            "com.whatsapp",
            "com.discord",
            "org.thoughtcrime.securesms",
            "com.instagram.android",
            "com.zhiliaoapp.musically",
            "com.android.chrome",
            "app.morphe.android.youtube",
            "app.morphe.android.apps.youtube.music",
            "com.google.android.youtube",
            "com.termux",
            "com.agy",
            "ru.zdevs.zarchiver",
            "com.android.settings"
    );

    private final SharedPreferences sp;
    private final Context ctx;

    public Prefs(Context context) {
        this.ctx = context.getApplicationContext();
        this.sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public boolean isEnabled() { return sp.getBoolean(KEY_ENABLED, false); }
    public void setEnabled(boolean v) { sp.edit().putBoolean(KEY_ENABLED, v).apply(); }

    public boolean isRightSide() { return sp.getBoolean(KEY_RIGHT_SIDE, true); }
    public void setRightSide(boolean v) { sp.edit().putBoolean(KEY_RIGHT_SIDE, v).apply(); }

    public float getHandleYRatio() { return clamp(sp.getFloat(KEY_HANDLE_Y, 0.42f), 0.08f, 0.88f); }
    public void setHandleYRatio(float r) { sp.edit().putFloat(KEY_HANDLE_Y, clamp(r, 0.08f, 0.88f)).apply(); }

    public int getHandleHeightDp() { return sp.getInt(KEY_HANDLE_H, 76); }
    public void setHandleHeightDp(int v) { sp.edit().putInt(KEY_HANDLE_H, clamp(v, 44, 140)).apply(); }

    public int getHandleWidthDp() { return sp.getInt(KEY_HANDLE_W, 5); }
    public void setHandleWidthDp(int v) { sp.edit().putInt(KEY_HANDLE_W, clamp(v, 3, 9)).apply(); }

    public int getHandleAlphaPct() { return sp.getInt(KEY_HANDLE_ALPHA, 65); }
    public void setHandleAlphaPct(int v) { sp.edit().putInt(KEY_HANDLE_ALPHA, clamp(v, 18, 100)).apply(); }

    public int getWindowDpi() { return sp.getInt(KEY_WIN_DPI, 200); }
    public void setWindowDpi(int v) { sp.edit().putInt(KEY_WIN_DPI, clamp(v, 130, 320)).apply(); }

    public int getLastWinW() { return sp.getInt(KEY_LAST_W, 0); }
    public int getLastWinH() { return sp.getInt(KEY_LAST_H, 0); }
    public void setLastWinSize(int w, int h) {
        sp.edit().putInt(KEY_LAST_W, w).putInt(KEY_LAST_H, h).apply();
    }

    public boolean isGamingActive() { return sp.getBoolean(KEY_GAMING, false); }
    public void setGamingActive(boolean v) { sp.edit().putBoolean(KEY_GAMING, v).apply(); }

    /** true = SurfaceView (zero-copy HWC overlay, best FPS over games); false = TextureView (opaque when 100%). */
    public boolean useHwcSurfaceView() { return sp.getBoolean(KEY_HWC_SURFACE, true); }
    public void setUseHwcSurfaceView(boolean v) { sp.edit().putBoolean(KEY_HWC_SURFACE, v).apply(); }

    /** Internal VirtualDisplay resolution scale in percent (60, 75, or 100). */
    public int getRenderScalePct() { return sp.getInt(KEY_RENDER_SCALE, 75); }
    public void setRenderScalePct(int v) { sp.edit().putInt(KEY_RENDER_SCALE, clamp(v, 50, 100)).apply(); }

    /** Requested VirtualDisplay refresh rate cap: 0 = Auto, 30, or 60 Hz. */
    public int getTargetFps() { return sp.getInt(KEY_TARGET_FPS, 60); }
    public void setTargetFps(int v) { sp.edit().putInt(KEY_TARGET_FPS, clamp(v, 0, 120)).apply(); }

    /** Keeps a proportional phone-sized logical canvas (~390 dp short side) even in compact windows. */
    public boolean isAutoFit() { return sp.getBoolean(KEY_AUTO_FIT, true); }
    public void setAutoFit(boolean v) { sp.edit().putBoolean(KEY_AUTO_FIT, v).apply(); }

    public List<String> getFavorites() {
        if (!sp.getBoolean(KEY_FAVS_INIT, false)) {
            PackageManager pm = ctx.getPackageManager();
            List<String> init = new ArrayList<>();
            for (String pkg : DEFAULT_CANDIDATES) {
                if (pm.getLaunchIntentForPackage(pkg) != null) {
                    init.add(pkg);
                }
            }
            setFavorites(init);
            return init;
        }
        String raw = sp.getString(KEY_FAVS, "");
        List<String> list = new ArrayList<>();
        if (!raw.isEmpty()) {
            for (String part : raw.split(",")) {
                String t = part.trim();
                if (!t.isEmpty()) list.add(t);
            }
        }
        return list;
    }

    public Set<String> getFavoriteSet() {
        return new LinkedHashSet<>(getFavorites());
    }

    public void setFavorites(List<String> pkgs) {
        StringBuilder sb = new StringBuilder();
        Set<String> unique = new LinkedHashSet<>(pkgs);
        for (String p : unique) {
            if (p == null || p.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(p.trim());
        }
        sp.edit().putString(KEY_FAVS, sb.toString()).putBoolean(KEY_FAVS_INIT, true).apply();
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
