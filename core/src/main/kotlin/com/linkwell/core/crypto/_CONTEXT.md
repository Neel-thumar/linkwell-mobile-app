# core/.../crypto
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: The hub's enc1 end-to-end encryption, and per-file encryption for shared files.
Connects to: [core note](../../../../../../../_CONTEXT.md), [protocol](../protocol/_CONTEXT.md).
Verified: 2026-12-23

## Files
### [KeyRing.kt](./KeyRing.kt)
- Does: all keys of one chat, newest first. `current` encrypts; `forId(kid)` picks the decrypt key. Keys are only ever added.
- Used by: [PayloadCodec](../protocol/PayloadCodec.kt), [MessageApplier](../chat/MessageApplier.kt), [ChatEngine](../chat/ChatEngine.kt) (`changeKey`).
### [Enc1.kt](./Enc1.kt)
- Does: `Enc1Key` with `generate`, `parse` (base64url, 32 bytes), `keyId` (first 8 hex of SHA-256), `encrypt`/`decrypt` (AES-256-GCM, 12-byte IV, no AAD, base64url(iv+ct+tag)).
- Careful: must stay byte-compatible with the hub's web chat; the test vector (bytes 00..1f, keyId 630dcd29) is in CodecTest.
### [FileCrypto.kt](./FileCrypto.kt)
- Does: per-file AES-256-GCM over bytes (fresh key, iv(12)+ct+tag, `OVERHEAD` 28), `sha256Hex`. See [files](../../../../../../../../_context/files.md). Tested in FilesTest; tools/peer.py does the same in Python.
- `FileCrypto.encrypt` writes into one buffer (half the memory); the format is unchanged.
