package com.local.oneedge;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;

/**
 * Local IPC rendezvous for the direct Shizuku app_process fallback when
 * Shizuku's UserService starter fails (e.g. Shizuku 13.5 on Android 16 BP2A).
 * Strictly restricts callers to uid 2000 (shell) or 0 (root) holding a
 * single-use 128-bit random token issued by EdgeOverlayService.
 */
public final class AgentBridgeProvider extends ContentProvider {
    public interface Listener {
        void onAgentAttached(String token, IBinder agentBinder);
    }

    private static final Object LOCK = new Object();
    private static String expectedToken;
    private static IBinder hostLifeToken;
    private static Listener listener;

    public static void expect(String token, IBinder hostToken, Listener cb) {
        synchronized (LOCK) {
            expectedToken = token;
            hostLifeToken = hostToken;
            listener = cb;
        }
    }

    public static void clear(String token) {
        synchronized (LOCK) {
            if (token == null || token.equals(expectedToken)) {
                expectedToken = null;
                hostLifeToken = null;
                listener = null;
            }
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!"attach".equals(method) || arg == null || extras == null) {
            return null;
        }
        int uid = Binder.getCallingUid();
        if (uid != 2000 && uid != 0) {
            throw new SecurityException("Unauthorized caller uid=" + uid);
        }
        IBinder agentBinder = extras.getBinder("binder");
        if (agentBinder == null) {
            return null;
        }
        IBinder hostReply;
        Listener cb;
        synchronized (LOCK) {
            if (expectedToken == null || !expectedToken.equals(arg) || hostLifeToken == null) {
                return null;
            }
            hostReply = hostLifeToken;
            cb = listener;
            expectedToken = null;
            listener = null;
        }
        if (cb != null) {
            cb.onAgentAttached(arg, agentBinder);
        }
        Bundle out = new Bundle();
        out.putBinder("host", hostReply);
        return out;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] sa, String so) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] sa) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] sa) { return 0; }
}
