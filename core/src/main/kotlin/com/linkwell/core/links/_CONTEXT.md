# core/.../links
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Build and parse QR contents.
Connects to: [core note](../../../../../../../_CONTEXT.md), spec: [QR links](../../../../../../../../_context/qr-links.md).
Verified: 2026-12-25

## Files
### [QrLinks.kt](./QrLinks.kt)
- Does: `QrLink.Join` / `QrLink.Pair` / `QrLink.Computer` (terminal code of a computer, strict, see [terminal](../terminal/_CONTEXT.md)), `QrLink.join(...)`, `QrLink.pair(...)`, `QrLink.parse(text)` (also accepts hub web links).
- Used by: [AccountFlows](../account/AccountFlows.kt), app sign-in and chat list scanners.
