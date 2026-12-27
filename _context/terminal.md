# Computer terminal on the phone (plan)
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: A real terminal of the user's own computer inside the app: real shell, colours, vim, htop, Ctrl+C, tabs. A small program on the computer runs the shell, the hub only passes encrypted bytes, the phone draws the screen. Step 0 (proof) in progress since 2026-12-25, approved by the owner; see Status. Linux only for now (owner, 2026-12-25); Windows and macOS later.
Verified: 2026-12-25 (outside facts read at their source unless marked; nothing prototyped)

## How it will work
1. Computer: program `linkwell` (Go, one file, no admin rights) starts the user's normal shell in a real pseudo-terminal (PTY; ConPTY on Windows 10 1809+). It runs an SSH server INSIDE itself. It opens no port: it only dials out to the hub.
2. Hub: a new WebSocket relay pairs one phone socket with one computer socket and copies binary frames. No database per frame, nothing stored, cannot read anything.
3. Phone: SSH client over that relay, output into a terminal emulator, keys back. The SSH layer runs from phone to computer, so the hub sees ciphertext only.
4. Leaving the app closes the socket; the shell keeps running on the computer. Coming back reattaches and replays the last output. So no foreground service, and the rule "fetch only while open" holds.

## Pieces
| Piece | Choice | Why | Instead of |
|---|---|---|---|
| Phone screen | `org.connectbot:termlib` 0.4.0 (Apache-2.0, Compose, libvterm, minSdk 24, AAR 4.6 MB for 4 ABIs) | Native Compose, bytes in and bytes out, maintained, used by ConnectBot | Termux `terminal-view` (Apache-2.0, but `TerminalSession` is final and tied to a local process: needs a fork; the fallback). Termux app code is GPLv3: never copy it. xterm.js in a WebView: weaker keyboard and selection |
| Protocol and encryption | SSH: `org.connectbot.sshlib:sshlib` 0.6.16 (Kotlin, custom transport, hardware signer hook) and Go `golang.org/x/crypto/ssh` | PTY, resize, exit code, tabs, flow control, SFTP and forward secrecy already specified and tested | Own protocol over `enc1`: no forward secrecy, everything to invent. Noise: only the crypto part |
| Path | Both: WebRTC data channel (app has WebRTC, computer: `pion/webrtc`) whenever it connects, hub relay otherwise. Relay is built first (step 1), direct path in step 2 | Relay always works. No TURN, so P2P alone fails on some networks | Sending it as chat messages: 1000 kept, database writes, 10 frames/s |
| PTY | `creack/pty` on Linux and macOS (it has no Windows support), `aymanbagabas/go-pty` on Windows | | Python/Node: needs a runtime on the computer |

`hubd` (cards and buttons, [protocol](./device-control-protocol.md)) stays as it is; this is a separate feature.

## Waking the computer (so the hub may sleep)
Idea to prove in step 0; it replaces a computer that waits on the hub all day.
1. The computer holds one light connection to a small message service (`ntfy.sh`, free without an account, open source, can be self-hosted), not to the hub.
2. Opening a terminal: the phone sends "wake" there and connects to the hub at the same time. The computer then connects to the hub, and leaves it again after 10 quiet minutes.
3. The topic name is long and random, given at pairing. The message holds only a time and a signature; the computer ignores old or unsigned ones. The service learns that something was woken and both IP addresses, never content; a wake alone opens nothing (phone key still needed).
- Cost: the first open after a quiet time still waits for the hub to start (up to a minute). The service is a third party without a promise to us: keep it behind one interface, with "stay connected to the hub" as the other setting.
- Sleep: by itself after 10 quiet minutes without an open terminal, or at once with "Disconnect" in the app. Shells and running commands go on. `linkwell pause` (computer) also drops the wake connection: nothing can reach it until `linkwell resume`.
- On the direct path both sides close their hub sockets once it is stable, so the hub can sleep during a long session; if it drops, both go back to the hub (computer woken again if needed).
- This wakes `linkwell`, not a suspended or switched-off computer. Wake-on-LAN needs another device in the same network: not planned. Setting "keep awake while plugged in" (off by default).
- No online dot while the computer waits this way: show "last used", and find out on open.

## Connecting a computer (one scan)
1. The website shows the install command for the visitor's system. It installs `linkwell` and starts it.
2. `linkwell` makes its host key, asks the hub for a short-lived meeting point (in memory, 10 min, one use) and prints a QR in the terminal: meeting id, host key fingerprint, one-time secret. The secret sits in the URL fragment and never reaches the hub.
3. The app scans it, shows the computer's name and asks to confirm. It creates the hub device and pairing code with the existing API and sends them with its own public key, authenticated with the one-time secret.
4. The computer checks that and trusts exactly this phone key. The app pins the host key. The terminal opens.
- The QR must come from the computer, not the website: that is what keeps the hub and a stolen account out of the shell. The website's QR only gets the phone app.
- No camera: a typed code. Another phone: `linkwell add-phone`, scan again.
- A phone paired by QR has no account session (`canManage` false): it goes through the account gate first.

## Safety rules (this is full control of a computer)
- Phone key: P-256 in the Android Keystore, not exportable. Opening a terminal asks for fingerprint or PIN every time it was away for 5 minutes.
- Same account on both sides (hub check) AND a paired key (computer check). Either alone opens nothing.
- Runs as the user, never as root/Administrator. `sudo` asks for its password as usual.
- The computer shows it: a desktop notification at connect; `linkwell status`, `phones`, `remove-phone`, `pause`, `uninstall`; a log of connects (never of typed text).
- A changed host key blocks with a clear page, no "continue anyway" button.
- Never log keys, output or typed text, in any of the three parts. No terminal content in notifications.
- Hub: feature off switch, per-account limits, disabling the device cuts its sockets.

## Phone UI
- Home: a computer is a row with a terminal icon and online dot. Entry: New › Connect something else › Computer. Two kinds there: "Terminal" and today's "Buttons from my script".
- Screen: full-size terminal, tabs on top, key row above the keyboard: Esc, Tab, Ctrl, Alt, arrows, `/ - | ~`, more by swipe. Ctrl and Alt: tap = next key, double tap = stays on.
- Several terminals per computer (owner, 2026-12-25), up to 8, like Windows Terminal: tabs on top, swipe or tap to switch, + opens one, a list shows each with its name, running program and folder, with Rename and Kill. Closing the page only leaves; Kill asks first when a program is running. Laptop side: SSH exec words `terminals`, `kill <id>`, `rename <id> <name>` (no other program can be run that way).
- Two ways to type, one switch: **Keys** (each key goes straight to the shell, needed for vim, htop, passwords) and **Line** (a normal text box: edit, voice, history, saved commands, Send). Line switches to Keys by itself when a full-screen program starts.
- Pinch = text size, long press = select and copy, paste of several lines asks first, links open on tap, a volume-key option for Ctrl.
- Saved commands ("Snippets"): name plus text, run or only insert.
- Font: a mono font with box-drawing and powerline signs (OFL), check Atkinson Mono first. Dark theme from our colours plus some known ones.
- Text for: computer offline or asleep, hub waking up (up to a minute), session ended with its exit code, reconnecting (keep the last screen, greyed).

## Hub (request goes in the bridge as the next free R-number, after approval)
- `GET /api/v1/terminal/host` (WS): the computer waits here. `GET /terminal/connect/:deviceId` (WS, phone): the hub tells the computer, which opens `/terminal/stream/:id`; the two are joined.
- Binary frames, pass on slowness (pause one side when the other is full), 64 KiB frames, idle limit, max 4 streams per account, a daily byte limit per account.
- Today's `/live` closes on binary, allows 30 frames then 10/s, and its upgrade listener answers 404 to every other path (`apps/api/src/websocket.ts`): the relay needs its own endpoint and routing there.
- `POST /terminal/links` and `/terminal/links/:id`: the meeting point, anonymous, rate limited like `POST /pair`.
- Scopes `terminal:host`, `terminal:connect`; feature `terminal` and its limits in `/capabilities`; setting `terminal.enabled`.
- Website: page `/terminal` and a home scene after the phone app: Linux, macOS, Windows, chosen by the visitor's system, copy button, version, size, SHA-256, "what it can do" and how to remove it. Release data in one file like `mobileApp.ts`; `install.sh` and `install.ps1` (check the SHA-256). New paths go in the allowlist of `http/console.ts`.

## Computer program
- Own public repo (`linkwell-terminal`), so people can read what they install. GitHub Actions builds Linux, macOS, Windows, each amd64 and arm64.
- Start by itself: `systemd --user` on Linux (`enable-linger` only if it must run before login), LaunchAgent on macOS, start at logon on Windows. No admin rights.
- Sessions: up to 8, last 1 MB of output each, kept until the shell exits. A session ends when `linkwell` or the computer restarts.
- Keeps the computer awake while a terminal is open. A computer that sleeps or is off cannot be reached: say so, do not promise more.
- Sessions are kept by `linkwell` itself. tmux only as an option later: it survives restarts of `linkwell` and can be opened on the computer too, but it takes over scrolling and must be installed.
- It opens a NEW shell. It cannot take over a terminal window that is already open on the computer. For that later: `linkwell attach`, or tmux.

## Costs and limits found
- Render Free sleeps after 15 min without inbound traffic; a WebSocket message counts as traffic. A computer waiting on the hub therefore keeps it awake (avoided by [waking](#waking-the-computer-so-the-hub-may-sleep)): about 744 of the 750 free hours in a 31-day month. A second free service in the same workspace would push it over, and then ALL free services stop until next month.
- Render Hobby includes 5 GB outbound per month for everything; more is $0.15/GB, or without a card everything stops until next month. Relayed output counts once. Hence compression, limits and the direct path.
- An idle relay socket must cause no Neon queries (same rule as `/live`).
- Speed: a warm request laptop to hub took 77 to 89 ms on 2026-12-25. Typing crosses the hub both ways, so expect roughly 150 ms per key on good networks (estimate).
- Windows: an unsigned download gets a strong SmartScreen warning. Azure signing is for organisations in USA, Canada, EU, UK and individuals in USA and Canada; an ordinary certificate costs $150 to 300 a year and still needs time. Virus scanners may distrust a new remote-shell program (unverified).
- macOS: files fetched with curl are usually not quarantined, ad-hoc signing should do (forum sources; needs a Mac to verify).

## Order of work
Each step ends with something that can be tried.
0. **Proof** (throwaway): `linkwell` on this Debian laptop, minimal relay on the local hub, bare termlib screen on the phone. Must pass: vim, htop, a coloured `ls`, Ctrl+C on `yes`, rotate, 10 MB of output without freezing, Gboard input. Measure delay and bytes per minute. If termlib fails: fork Termux `terminal-view`.
1. **Linux, for the owner**: pairing by QR, pinned keys, phone lock, reattach, tabs, service, tests in `core` and Go.
2. **Direct path** (owner expects peer to peer, 2026-12-25): start on the relay at once, try WebRTC beside it, move over when it connects, fall back when it drops; the SSH session must survive the move. Show "Direct" or "Through the hub". Test: same Wi-Fi, mobile data, a network change.
3. **Good to use**: key row, Line mode, saved commands, themes, all error texts, large font, TalkBack.
4. **Website and release**: page, scene, install script, docs, `llms.txt`, app release. A security review first.
5. **Later**: Windows and macOS (each tried on a real machine first), "command finished" push, files by SFTP, `linkwell attach`, any SSH server.

App code: `core/terminal/` (transport, session, pairing; JVM tests against a real Go server), `app/.../ui/terminal/` (screens), QR kind in [QrLinks.kt](../core/src/main/kotlin/com/linkwell/core/links/QrLinks.kt).

## Looked at: Tailscale plus OpenSSH (2026-12-25)
Works today without any code of ours, and the hub is not involved. Not the product, because every user would need a Tailscale account and app on both sides and root on the computer, and Android runs only one VPN at a time. Kept from it: the wake message, tmux as an option, and "any SSH server" (step 5): the phone side is a normal SSH client, so it could also open a computer reached over Tailscale.

## Shared with the computer's windows (built 2026-12-27, not released)
The owner asked for one terminal on phone and computer. Branch `merged` in linkwell-terminal (not pushed; the Windows port by the owner's Windows agent merged with the Linux window commands; `linkwell new/attach/list`, many screens per shell, sizes: its PROTOCOL.md) and `shared-terminal` here ("Computer size" / "Phone size" key, zoom and pan).
- A window opened the normal way cannot be joined: it must start with `linkwell new` or be a phone's terminal (`linkwell attach`).
- A `new` shell ends with its window unless a phone shows it (`--keep`). Restarting linkwell ends all shells, the computer's windows included.
- Every new window through linkwell by itself: left out until this has proved stable.
- Windows sharing builds and vets but has never run. Full-screen remote desktop was discussed: not planned, RustDesk does it (owner asked 2026-12-27).
- Tried: Go tests with real shells and windows, the core test against the real program, the debug APK builds. NOT tried: the screen on any device (zoom, pan, size key), a real desktop terminal.
- Old app with new computer: no size choice, typing gives the terminal the phone's size. New app with old computer: as before.

## Status
- 2026-12-25 Tried on the owner's OPPO over USB with `tools/terminal_proof.sh` (no hub): connecting 3.0 s first, 1.4 s when coming back to the same shell; colours, Ctrl+C during a flood, `top`, `nano`. Its "monospace" is proportional, so the app uses the bundled mono font.
- Built: app side on branch `terminal` ([screens](../app/src/main/kotlin/com/linkwell/app/ui/terminal/_CONTEXT.md), [core](../core/src/main/kotlin/com/linkwell/core/terminal/_CONTEXT.md)), hidden until the hub offers `terminal`. Computer side: https://github.com/Neel-thumar/linkwell-terminal, 0.1.0 public; its PROTOCOL.md is the contract.
- Hub: R-15 is live on production (2026-12-25); limits and close codes in HUB-UPDATES.
- Second round on the phone passed: two tabs, switching, `top` in one while typing in the other, coming back, rename, end, the on-screen Ctrl. Rotation showed no room for the terminal beside the keyboard: title and tabs now hide there (NOT tried on the phone yet). 10 MB of output: seen flowing, the end was not checked.
- Builds and tests run on GitHub (`.github/workflows/build.yml`, branch `terminal`): the laptop has too little memory next to other work. An APK from there has another debug signature: sign it again with this laptop's debug key before installing over LinkWell Dev.
- 2026-12-25 The owner paired their phone by QR with 1.6.0 on production and says it works. 1.6.0 is public and https://communication-hub.onrender.com/terminal is live. A new linkwell version: send version, size and both SHA-256 through the bridge, the page shows them.
- Next: direct path (step 2). Not reported on yet: landscape after the fix, mobile network, long absence and wake after sleep, delay through Render.
- sshlib stays at 0.6.12: from 0.6.16 it needs a newer Kotlin than 2.3.

## Open questions for the owner
- Is a third-party wake service (ntfy.sh) fine?
- For everyone who has an account, or first only for the owner's account?

## Related
- [live and push](./live-and-push.md), [calls](./calls.md), [QR links](./qr-links.md), [accounts and devices](./accounts-and-devices.md), [device control protocol](./device-control-protocol.md), [release](./release.md)
- Sources: [termlib](https://github.com/connectbot/termlib), [sshlib](https://github.com/connectbot/cbssh), [Termux licence](https://github.com/termux/termux-app/blob/master/LICENSE.md), [Render Free](https://render.com/docs/free), [Render bandwidth](https://render.com/docs/outbound-bandwidth), [ConPTY](https://learn.microsoft.com/en-us/windows/console/createpseudoconsole), [Windows signing](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options)
