# app/.../ui/terminal
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: a real terminal of the user's own computer, several shells as tabs.
Connects to: [ui](../_CONTEXT.md), [terminal topic](../../../../../../../../../_context/terminal.md), core package `com.linkwell.core.terminal`, [data](../../data/_CONTEXT.md)
Verified: 2026-12-25

## Files
### [ComputersScreen.kt](./ComputersScreen.kt)
- Does: list of computers, install command, scan, "Connect to ...?" plus phone lock, remove (switches the computer's device off at the hub).
- Needs: `container.pendingComputer` (set by [CodeScanner](../qr/CodeScanner.kt), opened by Navigation), `AccountFlows.connectComputer`. Shown only with the hub feature `terminal`.
### [TerminalScreen.kt](./TerminalScreen.kt)
- Does: `TerminalScreen` asks for the phone's lock (again after 5 minutes away) and blocks screenshots; `Terminals` draws tabs, screen and key row. Tapping the front tab opens rename/end.
- Careful: use the bundled mono font. OPPO's own "monospace" is proportional and tears the letters apart.
### [ZoomedScreen.kt](./ZoomedScreen.kt)
- Does: shows a terminal at the computer's size: all of it at first, two fingers zoom, one finger moves. Without a size it just fills the space.
- Careful: gestures are claimed in the Initial pass so the terminal drops its own. The terminal's `forcedSize` fits fonts ignoring Android's font setting, hence the `maxFontSize` cap. Its own pinch springs back.
### [TerminalModel.kt](./TerminalModel.kt)
- Does: one line to the computer while visible, one shell in front; reconnects by itself (1 to 15 s). `following`: the shell keeps the computer's size (default for one started there); while true, `onResize` is not sent back. `Way` says how to connect, so the debug proof uses the same screen without a hub.
- Careful: a new emulator and a new key channel per shell, so state and typed keys never reach another terminal. Key numbers are libvterm's.
- Used by: [TerminalProofActivity](../../../../../../../debug/kotlin/com/linkwell/app/terminalproof/TerminalProofActivity.kt) (debug only, adb only).
