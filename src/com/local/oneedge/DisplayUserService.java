package com.local.oneedge;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shizuku UserService (uid=2000) managing VirtualDisplays, rotation policy,
 * direct input injection, fullscreen handoff, and full task teardown on window close.
 */
public final class DisplayUserService extends Binder {
    // Omit VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT (128) to keep touch coordinates locked 1:1
    private static final int VD_FLAGS_FIXED =
            1 | 8 | 64 | 256 | 1024;
    private static final int VD_FLAGS_FALLBACK = VD_FLAGS_FIXED | 128;

    private static final Set<String> PROTECTED_PKGS = new HashSet<>(Arrays.asList(
            "android",
            "com.android.systemui",
            "com.android.phone",
            "com.miui.home",
            "com.local.oneedge",
            "moe.shizuku.privileged.api"
    ));

    private static final class Entry {
        final VirtualDisplay vd;
        final String pkg;
        Surface surface;
        ImageReader parkingReader;
        Surface parkingSurface;
        volatile int bufW;
        volatile int bufH;
        volatile int rotation;

        Entry(VirtualDisplay vd, String pkg, Surface surface, int w, int h) {
            this.vd = vd;
            this.pkg = pkg;
            this.surface = surface;
            this.bufW = w;
            this.bufH = h;
            this.rotation = Surface.ROTATION_0;
        }
    }

    private final SparseArray<Entry> displays = new SparseArray<>();
    private final ExecutorService ioExec = Executors.newSingleThreadExecutor();
    private HandlerThread parkThread;
    private Handler parkHandler;
    private Context shellCtx;
    private Object dmGlobal;
    private Method dmgCreate;
    private Object imGlobal;
    private Method imInject;
    private Method setDisplayIdMethod;
    private boolean initialized;
    private String initError;

    public DisplayUserService() {
        ensureInit();
    }

    public DisplayUserService(Context context) {
        this.shellCtx = context;
        ensureInit();
    }

    private synchronized void ensureInit() {
        if (initialized) return;
        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper();
            }
            if (shellCtx == null) {
                Class<?> atCls = Class.forName("android.app.ActivityThread");
                Object at = atCls.getDeclaredMethod("currentActivityThread").invoke(null);
                if (at == null) {
                    at = atCls.getDeclaredMethod("systemMain").invoke(null);
                }
                Context sysCtx = (Context) atCls.getDeclaredMethod("getSystemContext").invoke(at);
                try {
                    shellCtx = sysCtx.createPackageContext("com.android.shell", 0);
                } catch (Throwable ignored) {
                    shellCtx = sysCtx;
                }
            } else {
                try {
                    shellCtx = shellCtx.createPackageContext("com.android.shell", 0);
                } catch (Throwable ignored) {}
            }

            Class<?> dmGlobalCls = Class.forName("android.hardware.display.DisplayManagerGlobal");
            dmGlobal = dmGlobalCls.getMethod("getInstance").invoke(null);
            Method fallbackCreate = null;
            for (Method m : dmGlobalCls.getDeclaredMethods()) {
                if (m.getName().equals("createVirtualDisplay")) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length >= 3 && pts[2].getName().endsWith("VirtualDisplayConfig")) {
                        dmgCreate = m;
                        break;
                    }
                    if (fallbackCreate == null || pts.length > fallbackCreate.getParameterCount()) {
                        fallbackCreate = m;
                    }
                }
            }
            if (dmgCreate == null) dmgCreate = fallbackCreate;
            if (dmgCreate != null) dmgCreate.setAccessible(true);

            Class<?> imGlobalCls;
            try {
                imGlobalCls = Class.forName("android.hardware.input.InputManagerGlobal");
            } catch (ClassNotFoundException e) {
                imGlobalCls = Class.forName("android.hardware.input.InputManager");
            }
            imGlobal = imGlobalCls.getMethod("getInstance").invoke(null);
            imInject = imGlobalCls.getMethod("injectInputEvent", InputEvent.class, int.class);
            setDisplayIdMethod = InputEvent.class.getMethod("setDisplayId", int.class);
            initialized = (dmgCreate != null);
            initError = initialized ? null : "no_createVirtualDisplay";
        } catch (Throwable t) {
            initError = t.getClass().getSimpleName();
            t.printStackTrace();
        }
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
        if (code == AgentProtocol.TX_SHIZUKU_DESTROY) {
            destroyAll(true);
            if (reply != null) reply.writeNoException();
            new Thread(() -> {
                SystemClock.sleep(150);
                System.exit(0);
            }).start();
            return true;
        }
        try {
            switch (code) {
                case AgentProtocol.TX_PING:
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    ensureInit();
                    reply.writeNoException();
                    reply.writeString(initialized ? AgentProtocol.PONG : ("ERR:" + (initError != null ? initError : "init")));
                    return true;

                case AgentProtocol.TX_CREATE_DISPLAY: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    String pkg = data.readString();
                    int w = evenClamp(data.readInt(), 140, 2400);
                    int h = evenClamp(data.readInt(), 140, 2400);
                    int dpi = Math.max(96, Math.min(420, data.readInt()));
                    int refreshHz = Math.max(0, Math.min(120, data.readInt()));
                    Surface surface = data.readInt() != 0 ? Surface.CREATOR.createFromParcel(data) : null;
                    int id = createDisplay(pkg, w, h, dpi, refreshHz, surface);
                    reply.writeNoException();
                    reply.writeInt(id);
                    return true;
                }

                case AgentProtocol.TX_RESIZE_DISPLAY: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    int id = data.readInt();
                    int w = evenClamp(data.readInt(), 140, 2400);
                    int h = evenClamp(data.readInt(), 140, 2400);
                    int dpi = Math.max(96, Math.min(420, data.readInt()));
                    resizeDisplay(id, w, h, dpi);
                    return true;
                }

                case AgentProtocol.TX_SET_SURFACE: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    int id = data.readInt();
                    Surface surface = data.readInt() != 0 ? Surface.CREATOR.createFromParcel(data) : null;
                    setSurface(id, surface);
                    reply.writeNoException();
                    return true;
                }

                case AgentProtocol.TX_LAUNCH_APP: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    int id = data.readInt();
                    String pkg = data.readString();
                    String act = data.readString();
                    ioExec.execute(() -> launchApp(id, pkg, act));
                    return true;
                }

                case AgentProtocol.TX_INJECT_MOTION: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    int id = data.readInt();
                    MotionEvent ev = MotionEvent.CREATOR.createFromParcel(data);
                    try {
                        injectMotion(id, ev);
                    } finally {
                        ev.recycle();
                    }
                    return true;
                }

                case AgentProtocol.TX_INJECT_KEY: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    int id = data.readInt();
                    int keyCode = data.readInt();
                    ioExec.execute(() -> injectKey(id, keyCode));
                    return true;
                }

                case AgentProtocol.TX_MOVE_TO_MAIN: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    int id = data.readInt();
                    String pkg = data.readString();
                    String act = data.readString();
                    ioExec.execute(() -> moveToMain(id, pkg, act));
                    return true;
                }

                case AgentProtocol.TX_RELEASE_DISP: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    int id = data.readInt();
                    String pkg = data.readString();
                    boolean forceStop = data.readInt() != 0;
                    ioExec.execute(() -> releaseDisplay(id, pkg, forceStop));
                    return true;
                }

                case AgentProtocol.TX_DESTROY_ALL: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    boolean forceStop = data.readInt() != 0;
                    ioExec.execute(() -> destroyAll(forceStop));
                    return true;
                }

                case AgentProtocol.TX_HAS_LIVE_TASK: {
                    data.enforceInterface(AgentProtocol.DESCRIPTOR);
                    int id = data.readInt();
                    int state = queryLiveTaskState(id);
                    reply.writeNoException();
                    reply.writeInt(state);
                    return true;
                }
            }
            return super.onTransact(code, data, reply, flags);
        } catch (Throwable t) {
            if (reply != null && (flags & IBinder.FLAG_ONEWAY) == 0) {
                reply.writeException(new IllegalStateException(t.toString()));
            }
            return true;
        }
    }

    private int createDisplay(String pkg, int w, int h, int dpi, int refreshHz, Surface surface) {
        ensureInit();
        if (!initialized || dmgCreate == null) return -1;
        String label = "AuroraFloat_" + (pkg != null ? pkg : "win");
        try {
            Class<?> builderCls = Class.forName("android.hardware.display.VirtualDisplayConfig$Builder");
            Constructor<?> ctor = builderCls.getConstructor(String.class, int.class, int.class, int.class);
            VirtualDisplay vd = null;
            for (int fl : new int[]{VD_FLAGS_FIXED, VD_FLAGS_FALLBACK}) {
                try {
                    Object builder = ctor.newInstance(label, w, h, dpi);
                    builderCls.getMethod("setFlags", int.class).invoke(builder, fl);
                    if (refreshHz > 0) {
                        try {
                            builderCls.getMethod("setRequestedRefreshRate", float.class).invoke(builder, (float) refreshHz);
                        } catch (Throwable ignored) {}
                    }
                    if (surface != null) {
                        builderCls.getMethod("setSurface", Surface.class).invoke(builder, surface);
                    }
                    Object cfg = builderCls.getMethod("build").invoke(builder);
                    Object[] args = new Object[dmgCreate.getParameterCount()];
                    args[0] = shellCtx;
                    args[2] = cfg;
                    vd = (VirtualDisplay) dmgCreate.invoke(dmGlobal, args);
                    if (vd != null && vd.getDisplay() != null) break;
                } catch (Throwable ignored) {}
            }
            if (vd == null || vd.getDisplay() == null) {
                if (surface != null) surface.release();
                return -1;
            }
            int displayId = vd.getDisplay().getDisplayId();
            synchronized (displays) {
                displays.put(displayId, new Entry(vd, pkg != null ? pkg : "", surface, w, h));
            }
            configureDisplayPolicy(displayId);
            return displayId;
        } catch (Throwable t) {
            if (surface != null) surface.release();
            return -1;
        }
    }

    private void configureDisplayPolicy(int displayId) {
        boolean rotLocked = false;
        boolean ignoreOriSet = false;
        try {
            Object iwm = getSystemInterface("window", "android.view.IWindowManager$Stub");
            if (iwm != null) {
                // Keep soft keyboard full-width on the primary display
                try {
                    iwm.getClass().getMethod("setDisplayImePolicy", int.class, int.class).invoke(iwm, displayId, 1);
                } catch (Throwable ignored) {}
                // Prevent Android from pillarboxing portrait-locked apps (e.g. TikTok) in wide/square windows
                try {
                    iwm.getClass().getMethod("setIgnoreOrientationRequest", int.class, boolean.class)
                            .invoke(iwm, displayId, true);
                    ignoreOriSet = true;
                } catch (Throwable ignored) {}
                // Lock rotation at 0 so horizontal apps render upright with 1:1 input mapping
                try {
                    iwm.getClass().getMethod("setFixedToUserRotation", int.class, int.class).invoke(iwm, displayId, 2);
                    rotLocked = true;
                } catch (Throwable ignored) {}
                try {
                    iwm.getClass().getMethod("freezeDisplayRotation", int.class, int.class, String.class)
                            .invoke(iwm, displayId, Surface.ROTATION_0, "AuroraFloat");
                } catch (Throwable t3) {
                    try {
                        iwm.getClass().getMethod("freezeDisplayRotation", int.class, int.class)
                                .invoke(iwm, displayId, Surface.ROTATION_0);
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        final boolean needRot = !rotLocked;
        final boolean needOri = !ignoreOriSet;
        if (needRot || needOri) {
            ioExec.execute(() -> {
                if (needOri) {
                    execQuiet(new String[]{"/system/bin/wm", "set-ignore-orientation-request", "-d", String.valueOf(displayId), "true"});
                }
                if (needRot) {
                    execQuiet(new String[]{"/system/bin/wm", "fixed-to-user-rotation", "-d", String.valueOf(displayId), "enabled"});
                    execQuiet(new String[]{"/system/bin/wm", "user-rotation", "-d", String.valueOf(displayId), "lock", "0"});
                }
            });
        }
    }

    private void resizeDisplay(int displayId, int w, int h, int dpi) {
        Entry e;
        synchronized (displays) {
            e = displays.get(displayId);
        }
        if (e != null) {
            e.bufW = w;
            e.bufH = h;
            try { e.vd.resize(w, h, dpi); } catch (Throwable ignored) {}
        }
    }

    private synchronized Handler ensureParkingHandler() {
        if (parkHandler == null) {
            parkThread = new HandlerThread("aurora-park");
            parkThread.setDaemon(true);
            parkThread.start();
            parkHandler = new Handler(parkThread.getLooper());
        }
        return parkHandler;
    }

    private Surface getOrCreateParkingLocked(Entry e) {
        if (e.parkingSurface != null && e.parkingSurface.isValid()) {
            return e.parkingSurface;
        }
        releaseParkingLocked(e);
        try {
            ImageReader reader = ImageReader.newInstance(64, 64, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(r -> {
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                } catch (Throwable ignored) {
                } finally {
                    if (img != null) {
                        try { img.close(); } catch (Throwable ignored) {}
                    }
                }
            }, ensureParkingHandler());
            e.parkingReader = reader;
            e.parkingSurface = reader.getSurface();
            return e.parkingSurface;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void releaseParkingLocked(Entry e) {
        e.parkingSurface = null;
        if (e.parkingReader != null) {
            try { e.parkingReader.setOnImageAvailableListener(null, null); } catch (Throwable ignored) {}
            try { e.parkingReader.close(); } catch (Throwable ignored) {}
            e.parkingReader = null;
        }
    }

    private void setSurface(int displayId, Surface newSurface) {
        Entry e;
        synchronized (displays) {
            e = displays.get(displayId);
        }
        if (e == null) {
            if (newSurface != null) {
                try { newSurface.release(); } catch (Throwable ignored) {}
            }
            return;
        }
        synchronized (e) {
            Surface oldClient = e.surface;
            if (newSurface != null) {
                e.surface = newSurface;
                try { e.vd.setSurface(newSurface); } catch (Throwable ignored) {}
                if (oldClient != null && oldClient != newSurface) {
                    try { oldClient.release(); } catch (Throwable ignored) {}
                }
                releaseParkingLocked(e);
            } else {
                // Hold the VirtualDisplay in STATE_ON with a tiny draining surface during transient detaches
                // so active apps and video players do not stop or reload playback from the start.
                Surface park = getOrCreateParkingLocked(e);
                e.surface = null;
                try { e.vd.setSurface(park); } catch (Throwable ignored) {}
                if (oldClient != null) {
                    try { oldClient.release(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    private void launchApp(int displayId, String pkg, String act) {
        if (pkg == null || act == null) return;
        execQuiet(new String[] {
                "/system/bin/am", "start",
                "--user", "0",
                "--display", String.valueOf(displayId),
                "--windowingMode", "1",
                "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER",
                "-f", "0x10200000",
                "-n", pkg + "/" + act
        });
    }

    private void injectMotion(int displayId, MotionEvent ev) {
        if (!initialized || imInject == null || setDisplayIdMethod == null) return;
        MotionEvent toSend = ev;
        try {
            Entry e;
            synchronized (displays) {
                e = displays.get(displayId);
            }
            if (e != null) {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    e.rotation = e.vd.getDisplay().getRotation();
                }
                int rot = e.rotation;
                if (rot != Surface.ROTATION_0 && e.bufW > 0 && e.bufH > 0) {
                    toSend = rotateMotion(ev, rot, e.bufW, e.bufH);
                }
            }
            toSend.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            setDisplayIdMethod.invoke(toSend, displayId);
            imInject.invoke(imGlobal, toSend, 0);
        } catch (Throwable ignored) {
        } finally {
            if (toSend != ev) toSend.recycle();
        }
    }

    private void injectKey(int displayId, int keyCode) {
        if (!initialized || imInject == null || setDisplayIdMethod == null) return;
        try {
            long downTime = SystemClock.uptimeMillis();
            KeyEvent down = new KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keyCode, 0,
                    0, -1, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
            setDisplayIdMethod.invoke(down, displayId);
            imInject.invoke(imGlobal, down, 0);

            KeyEvent up = new KeyEvent(downTime, downTime + 25, KeyEvent.ACTION_UP, keyCode, 0,
                    0, -1, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
            setDisplayIdMethod.invoke(up, displayId);
            imInject.invoke(imGlobal, up, 0);
        } catch (Throwable ignored) {}
    }

    private void moveToMain(int displayId, String pkg, String act) {
        boolean moved = false;
        try {
            Object atm = getSystemInterface("activity_task", "android.app.IActivityTaskManager$Stub");
            if (atm != null) {
                List<?> infos = (List<?>) atm.getClass()
                        .getMethod("getAllRootTaskInfosOnDisplay", int.class)
                        .invoke(atm, displayId);
                if (infos != null && !infos.isEmpty()) {
                    int taskId = infos.get(0).getClass().getField("taskId").getInt(infos.get(0));
                    atm.getClass().getMethod("moveRootTaskToDisplay", int.class, int.class).invoke(atm, taskId, 0);
                    moved = true;
                }
            }
        } catch (Throwable ignored) {}

        releaseDisplay(displayId, pkg, false);

        if (!moved && pkg != null && act != null) {
            execQuiet(new String[] {
                    "/system/bin/am", "start",
                    "--user", "0",
                    "--display", "0",
                    "--windowingMode", "1",
                    "-f", "0x10200000",
                    "-n", pkg + "/" + act
            });
        }
    }

    private void releaseDisplay(int displayId, String hintPkg, boolean forceStop) {
        Entry e;
        synchronized (displays) {
            e = displays.get(displayId);
            displays.remove(displayId);
        }

        Set<String> pkgsToStop = new LinkedHashSet<>();
        if (forceStop) {
            if (hintPkg != null && !hintPkg.isEmpty()) pkgsToStop.add(hintPkg);
            if (e != null && e.pkg != null && !e.pkg.isEmpty()) pkgsToStop.add(e.pkg);
            removeTasksOnDisplay(displayId, pkgsToStop);
        }

        if (e != null) {
            synchronized (e) {
                try { e.vd.setSurface(null); } catch (Throwable ignored) {}
                try { e.vd.release(); } catch (Throwable ignored) {}
                if (e.surface != null) {
                    try { e.surface.release(); } catch (Throwable ignored) {}
                    e.surface = null;
                }
                releaseParkingLocked(e);
            }
        }

        if (forceStop) {
            for (String p : pkgsToStop) {
                if (!PROTECTED_PKGS.contains(p)) {
                    execQuiet(new String[]{"/system/bin/am", "force-stop", "--user", "0", p});
                }
            }
        }
    }

    /** Returns 1 if displayId holds at least one active task, 0 if empty, -1 on query error. */
    private int queryLiveTaskState(int displayId) {
        Entry e;
        synchronized (displays) {
            e = displays.get(displayId);
        }
        if (e == null) return 0;
        try {
            Object atm = getSystemInterface("activity_task", "android.app.IActivityTaskManager$Stub");
            if (atm == null) return -1;
            List<?> infos = (List<?>) atm.getClass()
                    .getMethod("getAllRootTaskInfosOnDisplay", int.class)
                    .invoke(atm, displayId);
            if (infos == null) return -1;
            for (Object info : infos) {
                try {
                    Field runF = info.getClass().getField("isRunning");
                    if (!runF.getBoolean(info)) continue;
                } catch (NoSuchFieldException ignored) {}
                try {
                    Field topF = info.getClass().getField("topActivity");
                    if (topF.get(info) != null) return 1;
                } catch (NoSuchFieldException ignored) {
                    return 1;
                }
            }
            return 0;
        } catch (Throwable t) {
            return -1;
        }
    }

    private void removeTasksOnDisplay(int displayId, Set<String> collectedPkgs) {
        try {
            Object atm = getSystemInterface("activity_task", "android.app.IActivityTaskManager$Stub");
            if (atm == null) return;
            List<?> infos = (List<?>) atm.getClass()
                    .getMethod("getAllRootTaskInfosOnDisplay", int.class)
                    .invoke(atm, displayId);
            if (infos == null) return;
            Method removeTask = atm.getClass().getMethod("removeTask", int.class);
            for (Object info : infos) {
                try {
                    Field topActF = info.getClass().getField("topActivity");
                    ComponentName cn = (ComponentName) topActF.get(info);
                    if (cn != null && cn.getPackageName() != null) {
                        collectedPkgs.add(cn.getPackageName());
                    }
                } catch (Throwable ignored) {}
                try {
                    int taskId = info.getClass().getField("taskId").getInt(info);
                    removeTask.invoke(atm, taskId);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private void destroyAll(boolean forceStop) {
        int[] ids;
        String[] pkgs;
        synchronized (displays) {
            int n = displays.size();
            ids = new int[n];
            pkgs = new String[n];
            for (int i = 0; i < n; i++) {
                ids[i] = displays.keyAt(i);
                pkgs[i] = displays.valueAt(i).pkg;
            }
        }
        for (int i = 0; i < ids.length; i++) {
            releaseDisplay(ids[i], pkgs[i], forceStop);
        }
    }

    private static Object getSystemInterface(String service, String stubClassName) throws Exception {
        Class<?> smCls = Class.forName("android.os.ServiceManager");
        IBinder b = (IBinder) smCls.getMethod("getService", String.class).invoke(null, service);
        if (b == null) return null;
        Class<?> stubCls = Class.forName(stubClassName);
        return stubCls.getMethod("asInterface", IBinder.class).invoke(null, b);
    }

    private static MotionEvent rotateMotion(MotionEvent src, int rot, int bw, int bh) {
        int count = src.getPointerCount();
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            coords[i] = new MotionEvent.PointerCoords();
            src.getPointerProperties(i, props[i]);
            src.getPointerCoords(i, coords[i]);
            float x = coords[i].x;
            float y = coords[i].y;
            if (rot == Surface.ROTATION_90) {
                coords[i].x = y;
                coords[i].y = bw - x;
            } else if (rot == Surface.ROTATION_180) {
                coords[i].x = bw - x;
                coords[i].y = bh - y;
            } else if (rot == Surface.ROTATION_270) {
                coords[i].x = bh - y;
                coords[i].y = x;
            }
        }
        return MotionEvent.obtain(
                src.getDownTime(), src.getEventTime(), src.getAction(),
                count, props, coords, src.getMetaState(), src.getButtonState(),
                1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    private static void execQuiet(String[] cmd) {
        try {
            Process p = Runtime.getRuntime().exec(cmd);
            p.waitFor();
        } catch (Throwable ignored) {}
    }

    private static int evenClamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v)) & ~1;
    }

    /**
     * Direct app_process entrypoint used as an automatic fallback when
     * Shizuku.bindUserService fails (e.g. Shizuku 13.5 on Android 16 BP2A).
     * Usage: DisplayUserService <bridgeAuthority> <token> [userId]
     */
    public static void main(String[] args) {
        if (args == null || args.length < 2) {
            System.err.println("ERR:bad_args");
            System.exit(2);
            return;
        }
        String authority = args[0];
        String token = args[1];
        int userId = 0;
        if (args.length >= 3) {
            try { userId = Integer.parseInt(args[2]); } catch (Throwable ignored) {}
        }
        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper();
            }
            DisplayUserService svc = new DisplayUserService();
            IBinder hostBinder = attachToHost(authority, token, userId, svc);
            if (hostBinder == null) {
                System.err.println("ERR:bridge_rejected");
                System.exit(3);
                return;
            }
            try {
                hostBinder.linkToDeath(() -> {
                    try { svc.destroyAll(true); } catch (Throwable ignored) {}
                    SystemClock.sleep(150);
                    System.exit(0);
                }, 0);
            } catch (Throwable dead) {
                try { svc.destroyAll(true); } catch (Throwable ignored) {}
                System.exit(0);
                return;
            }
            Looper.loop();
        } catch (Throwable t) {
            Throwable root = t.getCause() != null ? t.getCause() : t;
            String msg = root.getMessage();
            System.err.println("ERR:" + root.getClass().getSimpleName()
                    + (msg != null && !msg.isEmpty() ? (":" + msg) : ""));
            t.printStackTrace(System.err);
            System.exit(4);
        }
    }

    private static IBinder attachToHost(String authority, String token, int userId, IBinder serviceBinder) throws Exception {
        Class<?> amCls = Class.forName("android.app.ActivityManager");
        Object iam = amCls.getMethod("getService").invoke(null);
        if (iam == null) throw new IllegalStateException("no_iam");
        IBinder callerToken = new Binder();
        Object holder = iam.getClass()
                .getMethod("getContentProviderExternal", String.class, int.class, IBinder.class, String.class)
                .invoke(iam, authority, userId, callerToken, "aurora_bridge");
        if (holder == null) throw new IllegalStateException("no_provider_holder");
        try {
            Object icp = holder.getClass().getField("provider").get(holder);
            if (icp == null) throw new IllegalStateException("null_provider");
            Bundle extras = new Bundle();
            extras.putBinder("binder", serviceBinder);
            Bundle reply = invokeProviderCall(icp, authority, "attach", token, extras);
            return reply != null ? reply.getBinder("host") : null;
        } finally {
            try {
                iam.getClass()
                        .getMethod("removeContentProviderExternalAsUser", String.class, IBinder.class, int.class)
                        .invoke(iam, authority, callerToken, userId);
            } catch (Throwable ignored) {
                try {
                    iam.getClass()
                            .getMethod("removeContentProviderExternal", String.class, IBinder.class)
                            .invoke(iam, authority, callerToken);
                } catch (Throwable ignored2) {}
            }
        }
    }

    private static Bundle invokeProviderCall(Object icp, String authority, String method, String arg, Bundle extras) throws Exception {
        int myUid = android.os.Process.myUid();
        String pkg = (myUid == 2000) ? "com.android.shell" : null;
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Object attr = buildAttributionSource(myUid, pkg);
                Method m = icp.getClass().getMethod("call",
                        Class.forName("android.content.AttributionSource"),
                        String.class, String.class, String.class, Bundle.class);
                return (Bundle) m.invoke(icp, attr, authority, method, arg, extras);
            } catch (NoSuchMethodException ignored) {}
        }
        try {
            Method m = icp.getClass().getMethod("call",
                    String.class, String.class, String.class, String.class, String.class, Bundle.class);
            return (Bundle) m.invoke(icp, pkg != null ? pkg : "android", null, authority, method, arg, extras);
        } catch (NoSuchMethodException ignored) {}
        Method m = icp.getClass().getMethod("call",
                String.class, String.class, String.class, String.class, Bundle.class);
        return (Bundle) m.invoke(icp, pkg != null ? pkg : "android", authority, method, arg, extras);
    }

    private static Object buildAttributionSource(int uid, String pkg) {
        android.content.AttributionSource.Builder b = new android.content.AttributionSource.Builder(uid);
        if (pkg != null) b.setPackageName(pkg);
        return b.build();
    }
}
