# core/.../protocol
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: The LinkWell envelope and how it becomes a hub payload.
Connects to: [core note](../../../../../../../_CONTEXT.md), spec: [message protocol](../../../../../../../../_context/message-protocol.md).
Verified: 2026-12-19

## Files
### [Envelope.kt](./Envelope.kt)
- Does: protocol v1 message (`lw`, `k`, `b`, `from`, `ref`, `e`, fallback `text`). Kinds: msg, edit, del, react, name (group rename).
- Careful: short JSON names are the wire format; never rename. New fields must be optional.
### [PayloadCodec.kt](./PayloadCodec.kt)
- Careful: `decode` takes a `KeyRing` (the `kid` in the message picks the key); the `Enc1Key?` overload wraps one key. Encoding always uses the newest key.
- Does: `encode` for json/chat channels with or without enc1; `decode` returns `Decoded` (Lw, Plain, Locked, TooNew, Other).
- Used by: [MessageApplier](../chat/MessageApplier.kt), [ChatEngine](../chat/ChatEngine.kt).
- Careful: encrypted json payload must be exactly `{enc,kid,ct}` (hub validates), so no fallback text there.
