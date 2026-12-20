# Muzi
Run from this directory with `python3 -m http.server 8123 --bind 127.0.0.1` and open http://localhost:8123 in Chrome. Local files stay in the tab. Use HTTPS for phone hosting. Opening index.html directly cannot stream Drive audio.

## Connect a personal Google Drive
1. In https://console.cloud.google.com/ select or create a project and enable Google Drive API.
2. In Google Auth Platform configure Branding and Audience. For personal Gmail use External, Testing and add your Gmail as a test user. Under Data Access add https://www.googleapis.com/auth/drive.readonly. This restricted scope grants read access across Drive, including non-audio files. Public distribution may require Google verification.
3. Under Clients create a Web application. Set Authorized JavaScript origins to http://localhost:8123 or your exact HTTPS origin without a trailing slash.
4. Paste only the public client ID in Google Drive setup and save. Never paste a secret. Connect Drive and choose your account. The login hint does not restrict which account can sign in.
5. Select a song. A service worker forwards range requests to Google with a temporary access token kept in memory. Reconnect when it expires or after reload. Sign out clears the app session. To revoke consent use Google Account connections.

Playback depends on browser codec support and Drive download permissions. No offline library or background playback guarantee.
