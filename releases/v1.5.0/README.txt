LinkWell 1.5.0 (Android 8.0+)

LinkWell-1.5.0.apk
  The app to install. Talks to https://communication-hub.onrender.com (HTTPS only).
  Signed with the LinkWell release key (same as 1.0.0), so it installs over 1.0.0 and keeps
  chats, keys and settings. Every future update must use the same key (.local/: back it up).

LinkWell-1.5.0-dev-localhub.apk
  Developer build ("LinkWell Dev") for testing against a hub on the laptop
  (http://127.0.0.1:3000 via `adb reverse tcp:3000 tcp:3000`; files also need tcp:9000).
  Installs next to the real app.

What's new: NOTES.md (also the release notes shown inside the app's update screen).

Updating: from 1.1.0 or newer use Settings › App version › Check for updates (or the quiet note on the chat list).
From 1.0.0 install this APK by hand over the old app (1.0.0 has no update check).
