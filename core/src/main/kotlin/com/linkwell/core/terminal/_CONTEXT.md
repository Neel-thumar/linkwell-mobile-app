# core/.../terminal
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: The phone's side of a terminal on the user's own computer: pairing, waking, SSH.
Connects to: [core note](../../../../../../../_CONTEXT.md), topic [terminal](../../../../../../../../_context/terminal.md). Wire format: `/home/neel/linkwell-terminal/PROTOCOL.md`.
Verified: 2026-12-25

## Files
### [TerminalLine.kt](./TerminalLine.kt)
- Does: one SSH connection: `connect` (host key pinned, phone key only), `open` a shell or return to it (`follow`: keep the computer's size; `sizes` come on stderr), `list`/`kill`/`rename`. `TerminalProblem` says why it failed; `OtherComputer` must never get a "go on" button.
- Careful: `sessionWindowSize` 256 KB bounds what still comes after Ctrl+C.
### [RelayTransport.kt](./RelayTransport.kt)
- Does: the byte stream through the hub (WebSocket, binary frames). Everything in it is SSH.
### [PhoneKey.kt](./PhoneKey.kt)
- Does: the key a computer knows this phone by (P-256, the app keeps it in the Keystore), in SSH's forms.
### [Pairing.kt](./Pairing.kt)
- Does: `PairedComputer` (what the phone keeps; secrets), the sealed payload, the wake line made from the code's secret, `wake()`.
- Used by: [AccountFlows.connectComputer](../account/AccountFlows.kt). The code itself: `QrLink.Computer` in [QrLinks](../links/QrLinks.kt).
### [Wake.kt](./Wake.kt)
- Does: the signed wake text.

Tests: [PairingTest](../../../../../../test/kotlin/com/linkwell/core/terminal/PairingTest.kt); [TerminalLineTest](../../../../../../test/kotlin/com/linkwell/core/terminal/TerminalLineTest.kt) needs `LINKWELL_TERMINAL_BIN` (the built Go programs), else it is skipped.
