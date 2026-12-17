# LinkWell (Android)

Chat app for the [Linkwell hub](https://github.com/Neel-thumar/communication-hub). Client only: the hub relays messages, the phone keeps the history.

- Sign in with a hub account, or add a phone by scanning a QR from your other phone.
- Start a chat or group, show its QR; others scan it to join.
- App-to-app chats are end-to-end encrypted (keys travel only inside QR codes) and support replies, edit, delete for everyone, reactions and read ticks.
- Messages are fetched while the app is open (the hosted hub has no push yet).

## Build

Requires JDK 17+ and the Android SDK (API 37).

```
./gradlew :core:test          # protocol, crypto and sync tests (JVM, no device)
./gradlew :app:assembleDebug  # app/build/outputs/apk/debug/app-debug.apk
```

The debug build talks to a local hub at `http://127.0.0.1:3000` (use `adb reverse tcp:3000 tcp:3000`); release builds default to the hosted hub and allow HTTPS only.

## Layout

- `core/`: pure Kotlin: hub API client, message protocol, enc1 encryption, QR links, sync engine.
- `app/`: Android: Compose UI, Room database, Keystore-encrypted secrets.
- `_CONTEXT.md`, `_context/`: design notes, written for the AI agents that build this app (see `AGENTS.md`).
