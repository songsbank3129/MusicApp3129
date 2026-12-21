package com.songsbank.muzi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

// Explicit, non-exported target so the result survives Activity recreation.
public final class InstallReceiver extends BroadcastReceiver {
    static final String ACTION = "com.songsbank.muzi.INSTALL_RESULT";

    @Override public void onReceive(Context context, Intent result) {
        if (!ACTION.equals(result.getAction())) return;
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33
                    ? result.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                try {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                } catch (RuntimeException unavailable) {
                    // Abandon if the system has no confirmation activity.
                }
            }
            int id = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
            if (id >= 0) {
                try { context.getPackageManager().getPackageInstaller().abandonSession(id); }
                catch (RuntimeException alreadyClosed) { /* Android already finalized it. */ }
            }
            notifyUser(context, "Could not open Android’s install prompt. Try Update again.");
            return;
        }
        String detail = result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        String text;
        switch (status) {
            case PackageInstaller.STATUS_SUCCESS:
                text = "Muzi updated.";
                break;
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                text = "Update cancelled.";
                break;
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                text = "Update conflict. A signature mismatch may mean the APK used a different signing key.";
                break;
            case PackageInstaller.STATUS_FAILURE_BLOCKED:
                text = "Android blocked the update. Check install permissions.";
                break;
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                text = "Not enough storage. Free some space and retry.";
                break;
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                text = "This update is incompatible with the device.";
                break;
            case PackageInstaller.STATUS_FAILURE_INVALID:
                text = "Android rejected this APK. Download the update again.";
                break;
            default:
                text = "Installation failed.";
        }
        if (status > 0 && status != PackageInstaller.STATUS_FAILURE_ABORTED && detail != null
                && !detail.isEmpty()) text += " " + detail;
        notifyUser(context, text);
    }

    private void notifyUser(Context context, String text) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show();
    }
}
