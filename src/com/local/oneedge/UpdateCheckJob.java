package com.local.oneedge;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Periodic background JobService that checks GitHub Releases every ~3 hours with network access
 * and posts a single status-bar notification per new release even when the app is closed.
 */
public final class UpdateCheckJob extends JobService {
    public static final String EXTRA_OPEN_UPDATE = "com.local.oneedge.extra.OPEN_UPDATE";

    private static final int JOB_ID = 3190;
    private static final int NOTIF_ID = 3191;
    private static final String CHANNEL_ID = "aurora_float_updates";
    private static final String PREFS_FILE = "aurora_float_update_prefs";
    private static final String KEY_LAST_TAG = "last_notified_tag";
    private static final String KEY_ASKED_NOTIF = "asked_notif_perm";
    private static final long INTERVAL_MS = 3L * 60L * 60L * 1000L;
    private static final long FLEX_MS = 30L * 60L * 1000L;

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public static void schedule(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        try {
            JobScheduler js = (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            JobInfo existing = js.getPendingJob(JOB_ID);
            if (existing != null && existing.isPeriodic() && existing.getIntervalMillis() == INTERVAL_MS) {
                return;
            }
            ComponentName cn = new ComponentName(app, UpdateCheckJob.class);
            JobInfo.Builder b = new JobInfo.Builder(JOB_ID, cn)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(INTERVAL_MS, FLEX_MS)
                    .setBackoffCriteria(15L * 60L * 1000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL);
            try {
                b.setPersisted(true);
                js.schedule(b.build());
            } catch (Throwable ignored) {
                b.setPersisted(false);
                js.schedule(b.build());
            }
        } catch (Throwable ignored) {}
    }

    public static void requestNotificationOnce(Activity activity, int requestCode) {
        if (activity == null || Build.VERSION.SDK_INT < 33) return;
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        SharedPreferences sp = activity.getSharedPreferences(PREFS_FILE, MODE_PRIVATE);
        if (sp.getBoolean(KEY_ASKED_NOTIF, false)) return;
        sp.edit().putBoolean(KEY_ASKED_NOTIF, true).apply();
        try {
            activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, requestCode);
        } catch (Throwable ignored) {}
    }

    public static void markNotified(Context ctx, String tag) {
        if (ctx == null || tag == null || tag.isEmpty()) return;
        ctx.getApplicationContext()
                .getSharedPreferences(PREFS_FILE, MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_TAG, tag)
                .apply();
    }

    public static void cancelNotification(Context ctx) {
        if (ctx == null) return;
        try {
            NotificationManager nm = (NotificationManager) ctx.getApplicationContext().getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {}
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        cancelled.set(false);
        final Context app = getApplicationContext();
        if (!canPostNotifications(app)) {
            return false;
        }
        AppUpdater.checkLatest(app, false, new AppUpdater.CheckCallback() {
            @Override
            public void onUpdateAvailable(AppUpdater.ReleaseInfo info) {
                if (!cancelled.get() && info != null && info.tag != null && !info.tag.isEmpty()) {
                    String last = app.getSharedPreferences(PREFS_FILE, MODE_PRIVATE).getString(KEY_LAST_TAG, "");
                    if (!info.tag.equals(last)) {
                        markNotified(app, info.tag);
                        postNotification(app, info);
                    }
                }
                jobFinished(params, false);
            }

            @Override
            public void onUpToDate(String currentVersion) {
                cancelNotification(app);
                jobFinished(params, false);
            }

            @Override
            public void onError(String reason) {
                jobFinished(params, !cancelled.get());
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        cancelled.set(true);
        return true;
    }

    private static boolean canPostNotifications(Context ctx) {
        if (Build.VERSION.SDK_INT >= 33) {
            return ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private static void postNotification(Context ctx, AppUpdater.ReleaseInfo info) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Alerts when a newer Aurora Float release is published.");
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(ctx, MainActivity.class)
                    .putExtra(EXTRA_OPEN_UPDATE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(
                    ctx, NOTIF_ID, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            String summary = firstLineSummary(info.notes);
            String body = cleanPlainNotes(info.notes);
            Notification.Builder nb = new Notification.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_aurora)
                    .setContentTitle("Aurora Float v" + info.version + " available")
                    .setContentText(summary)
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            if (!body.isEmpty() && body.length() > summary.length()) {
                nb.setStyle(new Notification.BigTextStyle().bigText(body));
            }
            nm.notify(NOTIF_ID, nb.build());
        } catch (Throwable ignored) {}
    }

    private static String firstLineSummary(String notes) {
        String plain = cleanPlainNotes(notes);
        if (plain.isEmpty()) return "Tap to download and install the update.";
        int nl = plain.indexOf('\n');
        String first = nl >= 0 ? plain.substring(0, nl).trim() : plain;
        return first.isEmpty() ? "Tap to download and install the update." : first;
    }

    private static String cleanPlainNotes(String notes) {
        if (notes == null) return "";
        String[] lines = notes.replace("\r\n", "\n").split("\n");
        StringBuilder out = new StringBuilder();
        for (String raw : lines) {
            String s = raw.trim();
            while (s.startsWith("-") || s.startsWith("*") || s.startsWith("#")) {
                s = s.substring(1).trim();
            }
            s = s.replace("**", "").replace("`", "");
            if (s.isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(s);
            if (out.length() >= 320) break;
        }
        return out.toString();
    }
}
