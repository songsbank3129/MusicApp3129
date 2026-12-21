# Muzi

Open demo/index.html in Chrome or Edge for the offline music player. The two original instrumental clips and local file playback work without an account. No live Drive deployment is included.

## Free shared player
Use one script from apps-script as Code.gs. Keep your Apps Script editor private. Set FOLDER_ID and a randomly generated INVITE_KEY (48 lowercase hex characters) in Script Properties. Keep the Drive folder restricted. Only share audio you may distribute. Invite holders can copy songs and forward the URL. Direct audio files up to 16 MiB load into memory. Apps Script quotas apply.

- DriveApp.gs uses the script owner's Google permissions.
- OAuth.gs uses your own Web OAuth client. Enable Google Drive API, add the owner as a test user if testing, and set OWNER_EMAIL, CLIENT_ID and CLIENT_SECRET in Script Properties. Run showRedirect_ and register its exact logged address in the web client's Authorized redirect URIs. Run connectOwner_ and open the logged link privately. Review the Drive-wide read permission. Testing refresh tokens may expire after seven days.

Deploy as Web app, execute as Me. Choose Anyone with Google account to require Google login. Run myInvite_ after deployment to obtain the complete player URL. Check playback in a separate browser profile before sharing. Never publish logs, tokens or properties.

Muzi-Setup.html is an alternative local setup helper for the DriveApp version. Enter the folder ID and generate a key locally. Deploy the generated code, then paste the /exec URL into the same page to build the invite.

## Other versions
- Muzi is a personal Google sign-in web player.
- MuziAndroid contains the native Android app and build instructions. From that folder create assets/ and run python synth.py with numpy and ffmpeg before building. The native client expects a REST service, not an Apps Script URL.
- MuziLive contains the optional Cloud Run backend and Windows player in server/static/index.html. Cloud Run can incur charges. Set folder in setup.sh before deploying. This public REST option has no invite gate.
