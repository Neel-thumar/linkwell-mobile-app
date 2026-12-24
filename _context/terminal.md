# Computer terminal on the phone (plan)
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: A real terminal of the user's own computer inside the app: real shell, colours, vim, htop, Ctrl+C, tabs. A small program on the computer runs the shell, the hub only passes encrypted bytes, the phone draws the screen. PLAN ONLY, nothing is built; the owner has not approved it yet.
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
| Path | Hub relay first; WebRTC data channel (app has WebRTC, computer: `pion/webrtc`) later as a faster path | Relay always works. No TURN, so P2P alone fails on some networks | Sending it as chat messages: 1000 kept, database writes, 10 frames/s |
| PTY | `creack/pty` on Linux and macOS (it has no Windows support), `aymanbagabas/go-pty` on Windows | | Python/Node: needs a runtime on the computer |

`hubd` (cards and buttons, [protocol](./device-control-protocol.md)) stays as it is; this is a separate feature.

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
- It opens a NEW shell. It cannot take over a terminal window that is already open on the computer. For that later: `linkwell attach`, or tmux.

## Costs and limits found
- Render Free sleeps after 15 min without inbound traffic; a WebSocket message counts as traffic. A waiting computer therefore keeps it awake: about 744 of the 750 free hours in a 31-day month. A second free service in the same workspace would push it over, and then ALL free services stop until next month.
- Render Hobby includes 5 GB outbound per month for everything; more is $0.15/GB, or without a card everything stops until next month. Relayed output counts once. Hence compression, limits and later the direct path.
- An idle relay socket must cause no Neon queries (same rule as `/live`).
- Speed: a warm request laptop to hub took 77 to 89 ms on 2026-12-25. Typing crosses the hub both ways, so expect roughly 150 ms per key on good networks (estimate).
- Windows: an unsigned download gets a strong SmartScreen warning. Azure signing is for organisations in USA, Canada, EU, UK and individuals in USA and Canada; an ordinary certificate costs $150 to 300 a year and still needs time. Virus scanners may distrust a new remote-shell program (unverified).
- macOS: files fetched with curl are usually not quarantined, ad-hoc signing should do (forum sources; needs a Mac to verify).

## Order of work
Each step ends with something that can be tried.
0. **Proof** (throwaway): `linkwell` on this Debian laptop, minimal relay on the local hub, bare termlib screen on the phone. Must pass: vim, htop, a coloured `ls`, Ctrl+C on `yes`, rotate, 10 MB of output without freezing, Gboard input. Measure delay and bytes per minute. If termlib fails: fork Termux `terminal-view`.
1. **Linux, for the owner**: pairing by QR, pinned keys, phone lock, reattach, tabs, service, tests in `core` and Go.
2. **Good to use**: key row, Line mode, saved commands, themes, all error texts, large font, TalkBack.
3. **Website and release**: page, scene, install script, docs, `llms.txt`, app release. A security review first.
4. **Windows**, then **macOS**, each tried on a real machine before its button goes live.
5. **Later**: direct path (WebRTC), "command finished" push, files by SFTP, `linkwell attach`, any SSH server.

App code: `core/terminal/` (transport, session, pairing; JVM tests against a real Go server), `app/.../ui/terminal/` (screens), QR kind in [QrLinks.kt](../core/src/main/kotlin/com/linkwell/core/links/QrLinks.kt).

## Open questions for the owner
- Hub awake all the time because of a waiting computer: fine on Render Free, or only while "Remote access" is switched on?
- For everyone who has an account, or first only for the owner's account?
- Is there a Windows PC and a Mac to test on?

## Related
- [live and push](./live-and-push.md), [calls](./calls.md), [QR links](./qr-links.md), [accounts and devices](./accounts-and-devices.md), [device control protocol](./device-control-protocol.md), [release](./release.md)
- Sources: [termlib](https://github.com/connectbot/termlib), [sshlib](https://github.com/connectbot/cbssh), [Termux licence](https://github.com/termux/termux-app/blob/master/LICENSE.md), [Render Free](https://render.com/docs/free), [Render bandwidth](https://render.com/docs/outbound-bandwidth), [ConPTY](https://learn.microsoft.com/en-us/windows/console/createpseudoconsole), [Windows signing](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options)
