package com.local.oneedge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Receives PackageInstaller session callbacks and hands user-confirmation prompts to the UI. */
public final class UpdateInstallReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !AppUpdater.ACTION_INSTALL_RESULT.equals(intent.getAction())) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                if (!AppUpdater.dispatchConfirmIntent(confirm)) {
                    try {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(confirm);
                    } catch (Throwable t) {
                        AppUpdater.notifyInstallFinished(context, false, "Could not open the Android installer.");
                    }
                }
            }
            return;
        }
        AppUpdater.clearCache(context);
        if (status == PackageInstaller.STATUS_SUCCESS) {
            AppUpdater.notifyInstallFinished(context, true, null);
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            AppUpdater.notifyInstallFinished(context, false, "cancelled");
        } else if (status == PackageInstaller.STATUS_FAILURE_CONFLICT) {
            AppUpdater.notifyInstallFinished(context, false, "Different signing key. Uninstall the old build first.");
        } else {
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            AppUpdater.notifyInstallFinished(context, false,
                    (msg != null && !msg.isEmpty()) ? msg : "Install failed (code " + status + ").");
        }
    }
}
