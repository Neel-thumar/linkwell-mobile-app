LinkWell 1.0.0 (Android 8.0+)

LinkWell-1.0.0.apk
  The app to install. Talks to https://communication-hub.onrender.com (HTTPS only).
  Signed with the LinkWell release key; every future update must use the same key
  (kept in the project's git-ignored .local/ folder: back it up).

LinkWell-1.0.0-dev-localhub.apk
  Developer build ("LinkWell Dev") for testing against a hub on the laptop
  (http://127.0.0.1:3000 via `adb reverse tcp:3000 tcp:3000`). Installs next to the real app.

Install: copy the APK to the phone and open it (allow "install unknown apps" for your file manager),
or: adb install LinkWell-1.0.0.apk
