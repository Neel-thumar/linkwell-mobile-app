# core tests
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: JVM tests for core. Run `./gradlew :core:test`.
Connects to: [core note](../../../../../../_CONTEXT.md).
Verified: 2026-12-17

## Files
### [CodecTest.kt](./CodecTest.kt)
- Does: enc1 test vector and round trips, payload encode/decode for all channel kinds, QR link round trips.
### [ChatEngineTest.kt](./ChatEngineTest.kt)
- Does: two simulated phones on a fake hub: delivery, dedupe, edit/delete same-device rule, reactions, pending ops, paging, unlock, direct titles, gone chats.
### [OkHttpHubTest.kt](./OkHttpHubTest.kt)
- Does: MockWebServer checks for cookie + CSRF, body-less PUT, bearer + peek, error mapping.
### [Fakes.kt](./Fakes.kt)
- Does: `FakeStore`, `FakeKeys`, `FakeHub` (cursor rules like the real hub).
