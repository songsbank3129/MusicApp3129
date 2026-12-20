# Muzi Drive folder player
Use a Google account with Viewer access to the chosen folder. Keep Drive sharing Restricted. Each listener signs in independently. The player runs locally and never needs a public server. Google grants rclone read access across the account. A dedicated listener account limits exposure. Never share your rclone configuration. Disconnect via Google Account third-party connections. Closing the terminal stops the local server.

Put the folder ID (between /folders/ and the question mark in the Google Drive URL) in folder.txt on one line. Skip this if it already contains your ID. Use a real folder, not a shortcut.

Windows 10/11: Extract all files. Open Start.cmd. If prompted, install rclone with Windows Package Manager and reopen Start.cmd. Complete Google sign-in in your browser. If needed open http://127.0.0.1:18647 after the server starts. Tokens stay under %LOCALAPPDATA%\MuziFolder. Run only on a trusted device since other local programs can reach this address.

Android: This experimental option requires Termux from F-Droid and Chrome. Extract the folder into Download/MuziFolder. In Termux run termux-setup-storage, grant storage permission and run bash ~/storage/downloads/MuziFolder/android.sh. Complete browser authorization. If a localhost login URL is printed open it on the same device. Keep Termux running and open http://127.0.0.1:18647. Android may stop background processes. This is separate from the older APK.

The player scans nested folders every two minutes while visible. Listings may be cached for 30 seconds. Files are filtered by audio.txt extensions. Browser codec support varies. Google API limits apply. Shortcuts are skipped. No Apps Script or individual track URLs required.
