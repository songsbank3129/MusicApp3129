# Muzi Cloud
Use the root Render Blueprint on the free tier only. Keep billing disabled and stop if payment is required. Free services can sleep, throttle or be suspended. Audio consumes bandwidth. No uptime guarantee.

Only the owner configures the server. Use a dedicated Google account with Viewer access to one restricted music folder, since the read-only token covers the entire Google Drive account. Use rclone config create with the drive backend and drive.readonly scope. Put the token JSON from the private rclone config in DRIVE_TOKEN on Render. Set FOLDER_ID to the Drive folder ID and MUZI_KEY to the 48-character lowercase hex app key. Never commit those values. A shared app key is recoverable by anyone receiving the APK. Only distribute authorized tracks. Revoke access through Google Account connections and suspend the service to stop sharing.

After deployment save just the HTTPS onrender.com origin in muzi-host.txt on main without a trailing slash. Keep control of that origin. Set offline before deleting it. APK holders trust this repository to select the server. For Android builds put the matching app key in android/assets/access.txt without spaces. Follow the Android build instructions in MuziAndroid. Test locally with `go test host.go host_test.go detection_test.go` with rclone and FFmpeg installed.

## Drive audio detection

Put music under the configured folder, for example `Muzi/Devotional/Song name`. The server scans subfolders every two minutes. Drive shortcuts and Google Docs are skipped. It lists nonempty files that Drive identifies as audio, with or without a filename extension. Existing paths keep their track IDs. Only include material intended for listeners in this folder.

For files with missing or generic binary types, the server checks up to 4 KiB via the read-only local reader for MP3, FLAC, M4A, WAV or Ogg audio signatures. It reuses results for unchanged files. New unknown files that exceed the scan time budget are retried on later scans. A filename alone cannot make a document playable. Only the existing cover.jpg image is used for album artwork.
