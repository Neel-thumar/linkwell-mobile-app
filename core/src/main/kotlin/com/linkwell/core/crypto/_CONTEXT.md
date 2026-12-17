# core/.../crypto
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: The hub's enc1 end-to-end encryption.
Connects to: [core note](../../../../../../../_CONTEXT.md), [protocol](../protocol/_CONTEXT.md).
Verified: 2026-12-17

## Files
### [Enc1.kt](./Enc1.kt)
- Does: `Enc1Key` with `generate`, `parse` (base64url, 32 bytes), `keyId` (first 8 hex of SHA-256), `encrypt`/`decrypt` (AES-256-GCM, 12-byte IV, no AAD, base64url(iv+ct+tag)).
- Careful: must stay byte-compatible with the hub's web chat; the test vector (bytes 00..1f, keyId 630dcd29) is in CodecTest.
