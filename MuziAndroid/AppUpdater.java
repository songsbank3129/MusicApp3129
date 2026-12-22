package com.songsbank.muzi;

import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONObject;

final class AppUpdater {
    static final int INSTALL_PERMISSION = 42;
    private final Main activity;
    private Job active;
    private ReleaseInfo waiting, offer;
    private AlertDialog dialog;
    private boolean checked;
    private String notice;

    AppUpdater(Main activity) { this(activity, true); }

    // Studio already has its own on-launch check and live notification channel.
    AppUpdater(Main activity, boolean checkOnLaunch) {
        this.activity = activity;
        checked = !checkOnLaunch;
    }

    void onPause() {
        if (active != null) active.setVisible(false);
    }

    void onResume() {
        if (active != null) active.setVisible(true);
        if (notice != null) {
            toast(notice);
            notice = null;
        }
        if (offer != null) {
            ReleaseInfo release = offer;
            offer = null;
            showOffer(release);
        } else if (!checked) {
            checked = true;
            check(false);
        }
    }

    void destroy() {
        if (active != null) active.cancel();
        active = null;
        dismiss();
    }

    private void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private void toast(String message) {
        if (activity.resumed) Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        else notice = message;
    }

    void check(boolean manual) {
        if (active != null) {
            if (manual) {
                active.manual = true;
                toast("Checking for updates…");
            }
            return;
        }
        Job job = new Job();
        job.manual = manual;
        active = job;
        if (manual) toast("Checking for updates…");
        new Thread(() -> {
            try {
                PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
                long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
                ReleaseInfo found = ReleaseInfo.newer(job.latest(), info.packageName, info.versionName, code);
                activity.runOnUiThread(() -> {
                    if (active != job) return;
                    active = null;
                    if (found == null) {
                        if (job.manual) toast("Muzi is up to date.");
                    } else if (activity.resumed) showOffer(found);
                    else offer = found;
                });
            } catch (Exception unavailable) {
                activity.runOnUiThread(() -> {
                    if (active != job) return;
                    active = null;
                    if (job.manual) toast("Could not check for updates. Try again later.");
                });
            } finally {
                job.disconnect();
            }
        }, "Muzi-release-check").start();
    }

    private void showOffer(ReleaseInfo release) {
        dismiss();
        dialog = new AlertDialog.Builder(activity)
                .setTitle("Muzi " + release.tag + " is available")
                .setMessage("Download " + android.text.format.Formatter.formatFileSize(activity, release.size)
                        + " and confirm the update in Android?")
                .setNegativeButton("Later", null)
                .setPositiveButton("Update", (d, w) -> requestInstall(release)).show();
    }

    private void requestInstall(ReleaseInfo release) {
        if (activity.getPackageManager().canRequestPackageInstalls()) {
            download(release);
            return;
        }
        dialog = new AlertDialog.Builder(activity)
                .setTitle("Allow updates from Muzi")
                .setMessage("Enable “Allow from this source”, then return to Muzi to download the update.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open settings", (d, w) -> {
                    waiting = release;
                    try {
                        activity.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + activity.getPackageName())), INSTALL_PERMISSION);
                    } catch (RuntimeException unavailable) {
                        waiting = null;
                        toast("Install settings are unavailable on this device.");
                    }
                }).show();
    }

    void permissionReturned() {
        ReleaseInfo release = waiting;
        waiting = null;
        if (release == null) return;
        if (activity.getPackageManager().canRequestPackageInstalls()) download(release);
        else toast("Update cancelled. Muzi has no permission to install apps.");
    }

    private void download(ReleaseInfo release) {
        if (active != null) return;
        Job job = new Job();
        active = job;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = activity.dp(24);
        box.setPadding(pad, pad, pad, 0);
        TextView percent = new TextView(activity);
        percent.setText("Connecting…");
        ProgressBar progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        box.addView(percent);
        box.addView(progress);
        dialog = new AlertDialog.Builder(activity).setTitle("Downloading Muzi " + release.tag)
                .setView(box).setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> job.cancel()).show();
        new Thread(() -> {
            String message = null;
            try {
                job.install(release, value -> activity.runOnUiThread(() -> {
                    if (active == job && !job.cancelled) {
                        progress.setProgress(value);
                        percent.setText(value == 100 ? "100% · Verifying…" : value + "%");
                    }
                }));
            } catch (SecurityException denied) {
                message = "Android blocked the update. Check install permissions.";
            } catch (Exception failed) {
                message = "Download or verification failed. Check your connection and storage, then retry.";
            } finally {
                job.disconnect();
            }
            String result = message;
            activity.runOnUiThread(() -> {
                if (active != job) return;
                active = null;
                dismiss();
                if (job.cancelled) toast("Update cancelled.");
                else if (result != null) toast(result);
            });
        }, "Muzi-APK-download").start();
    }

    interface Progress { void show(int percent); }

    private final class Job {
        boolean manual;
        volatile boolean cancelled;
        volatile HttpURLConnection connection;
        private boolean committing;
        private boolean visible = activity.resumed;

        synchronized void setVisible(boolean value) {
            visible = value;
            notifyAll();
        }

        // Background activity launches are restricted. Keep the staged session
        // until Muzi can show Android's confirmation, or abandon on destruction.
        synchronized void beforeCommit() throws InterruptedException, InterruptedIOException {
            while (!visible && !cancelled) wait();
            checkCancelled();
            committing = true;
        }

        synchronized void cancel() {
            if (committing || cancelled) return;
            cancelled = true;
            notifyAll();
            // Disconnecting a TLS socket can block. The worker owns session cleanup.
            new Thread(this::disconnect, "Muzi-cancel").start();
        }

        void disconnect() {
            HttpURLConnection c = connection;
            if (c != null) c.disconnect();
        }

        void checkCancelled() throws InterruptedIOException {
            if (cancelled) throw new InterruptedIOException();
        }

        HttpURLConnection open(URL url, boolean metadata) throws IOException {
            for (int redirects = 0; redirects <= 5; redirects++) {
                checkCancelled();
                if (!ReleaseInfo.safeUrl(url)) throw new IOException("Untrusted HTTPS endpoint");
                HttpURLConnection c = (HttpURLConnection)url.openConnection();
                connection = c;
                c.setRequestProperty("User-Agent", "Muzi-Android");
                c.setRequestProperty("Accept", metadata ? "application/vnd.github+json" : "application/octet-stream");
                c.setRequestProperty("Accept-Encoding", "identity");
                c.setUseCaches(false);
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(12000);
                c.setReadTimeout(25000);
                checkCancelled();
                int status = c.getResponseCode();
                if (status == 200) return c;
                String location = c.getHeaderField("Location");
                c.disconnect();
                if (location == null || !(status == 301 || status == 302 || status == 303
                        || status == 307 || status == 308)) throw new IOException("HTTP " + status);
                url = new URL(url, location);
            }
            throw new IOException("Too many redirects");
        }

        JSONObject latest() throws Exception {
            HttpURLConnection c = open(new URL(ReleaseInfo.LATEST), true);
            StringBuilder body = new StringBuilder();
            try (Reader stream = new InputStreamReader(c.getInputStream(), "UTF-8")) {
                char[] buf = new char[4096];
                int n;
                while ((n = stream.read(buf)) != -1) {
                    checkCancelled();
                    if (body.length() + n > 2 * 1024 * 1024) throw new IOException("Release metadata too large");
                    body.append(buf, 0, n);
                }
            }
            return new JSONObject(body.toString());
        }

        void install(ReleaseInfo release, Progress progress) throws Exception {
            HttpURLConnection c = open(release.url, false);
            long length = c.getContentLengthLong();
            if (length >= 0 && length != release.size) throw new IOException("Unexpected file size");
            PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(activity.getPackageName());
            params.setSize(release.size);
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
            }
            checkCancelled();
            int id = installer.createSession(params);
            PackageInstaller.Session session = null;
            boolean committed = false;
            try {
                session = installer.openSession(id);
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                try (InputStream input = c.getInputStream();
                     OutputStream output = session.openWrite("base.apk", 0, release.size)) {
                    byte[] buffer = new byte[65536];
                    long received = 0;
                    int n, last = -1;
                    while ((n = input.read(buffer)) != -1) {
                        checkCancelled();
                        received += n;
                        if (received > release.size) throw new IOException("Oversized APK");
                        output.write(buffer, 0, n);
                        hash.update(buffer, 0, n);
                        int pct = (int)(received * 100 / release.size);
                        if (pct != last) {
                            last = pct;
                            progress.show(pct);
                        }
                    }
                    if (received != release.size) throw new IOException("Incomplete APK");
                    if (!release.digest.isEmpty()) {
                        StringBuilder hex = new StringBuilder("sha256:");
                        for (byte b : hash.digest()) hex.append(String.format("%02x", b & 255));
                        if (!release.digest.equalsIgnoreCase(hex.toString())) throw new IOException("Checksum mismatch");
                    }
                    session.fsync(output);
                }
                Intent result = new Intent(activity, InstallReceiver.class).setAction(InstallReceiver.ACTION);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent callback = PendingIntent.getBroadcast(activity, id, result, flags);
                disconnect();
                beforeCommit();
                session.commit(callback.getIntentSender());
                committed = true;
            } finally {
                try {
                    if (!committed) {
                        if (session != null) session.abandon();
                        else installer.abandonSession(id);
                    }
                } finally {
                    if (session != null) session.close();
                }
            }
        }
    }
}
