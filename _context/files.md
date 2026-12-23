# Files: photos, voice messages, documents
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Files travel end-to-end encrypted through the hub's temporary relay (feature `blobs`): the phone encrypts each file with its own key, uploads it straight to object storage by a signed link, and the chat message carries where it is and the key. The hub deletes the file once every recipient device has fetched it (or after `blobTtlDays`, 14). The phone keeps the decrypted copy.
Verified: 2026-12-23

## How it works
1. Send ([ChatEngine.sendFile](../core/src/main/kotlin/com/linkwell/core/chat/ChatEngine.kt)): save the original via [MediaStore](../core/src/main/kotlin/com/linkwell/core/chat/Attachment.kt) → message SENDING + attachment UPLOADING → [FileCrypto.encrypt](../core/src/main/kotlin/com/linkwell/core/crypto/FileCrypto.kt) (AES-256-GCM, fresh key, iv+ct+tag) → `POST /channels/{id}/blobs {size}` → PUT bytes to `upload.url` with exactly `upload.headers` ([FileTransfer](../core/src/main/kotlin/com/linkwell/core/hub/HubApi.kt), no auth) → `POST /blobs/{id}/complete` → publish a `file` envelope (`f` = blobId, key, sha (of the ENCRYPTED bytes), mime, size, name, w, h, dur, thumb; `b` = caption). The upload happens outside the chat lock; only the publish holds it.
   - `ChatEngine.uploads` tells how far it is; `cancelUpload` stops it before the message is announced and removes message and file. The hub sweeps an unfinished upload by itself; one that was finished but never announced goes at its expiry.
2. Receive ([MessageApplier](../core/src/main/kotlin/com/linkwell/core/chat/MessageApplier.kt)): a `file` envelope becomes a MEDIA message + an Attachment in state REMOTE (thumb shown at once).
3. Download (`downloadAttachment`): `GET /blobs/{id}` → GET the signed url → check sha256 → decrypt → save → READY (file key dropped) → `POST /blobs/{id}/ack`. 410/404 → EXPIRED ("ask them to resend"), 409 → still REMOTE, other errors → FAILED (tap retries).
4. Auto-download: after a sync brings messages, `fetchPending` downloads photos and voice up to 16 MB when Settings "Download photos and voice automatically" is on ([AppContainer.autoFetch](../app/src/main/kotlin/com/linkwell/app/AppContainer.kt)); other files wait for a tap. On every start ForegroundSync runs `ChatEngine.recover` (DOWNLOADING→REMOTE, UPLOADING→queued again when it was never announced, else FAILED) and fetches pending files.
5. Storage: Room table `attachments` (db v4), decrypted files in `files/media/<chatId>/<localId>` ([AppMediaStore](../app/src/main/kotlin/com/linkwell/app/data/AppMediaStore.kt)); opened/shared/saved through the FileProvider `${applicationId}.files` ([FileActions](../app/src/main/kotlin/com/linkwell/app/ui/chat/FileActions.kt)).
6. UI: + sheet (Photos, File), camera and mic in the composer; photos and files are sent only from [SendPreviewScreen](../app/src/main/kotlin/com/linkwell/app/ui/chat/SendPreviewScreen.kt), photo/voice/file bubbles ([MediaContent](../app/src/main/kotlin/com/linkwell/app/ui/chat/MediaContent.kt)), full-screen photo viewer, Media and files screen per chat. Photos are re-encoded (longest side 1600 px, JPEG 82, metadata dropped) with a ≤12 KB preview in the message. Voice: AAC 24 kHz mono 32 kbps ([MediaPlayback](../app/src/main/kotlin/com/linkwell/app/ui/chat/MediaPlayback.kt)).

## Why it is this way
- Owner's choice (2026-12-19): no permanent server storage; the hub keeps files only until everyone has them.
- Files only in encrypted chats: otherwise the file key would travel readable.
- sha256 of the encrypted bytes, so a damaged download is caught before decrypting.

## Careful
- Production storage is Backblaze B2 free tier: 2,500 downloads/day in total; past that, signed GETs fail until the next day (shows as FAILED, retry later).
- Recipients are fixed when the file is announced: every active device in the chat except the sender (including my other devices). A device that never opens the app holds the file until expiry.
- Delete for everyone / delete for me / clear chat also delete the local file. Sign-out deletes `files/media`.
- Local testing: the hub needs object storage (`pnpm files:up` in commut, then start the API with the OBJECT_STORE_* values from `.env.example`), and the phone needs `adb reverse tcp:9000 tcp:9000` for the signed links.

## Related
- [redesign core API](./redesign-core-api.md), [message protocol](./message-protocol.md), [sync](./sync.md), [core/chat](../core/src/main/kotlin/com/linkwell/core/chat/_CONTEXT.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [db notes](../app/src/main/kotlin/com/linkwell/app/data/db/_CONTEXT.md)
- Hub: mobile-bridge HUB-UPDATES 2026-12-19 "Read events, online status, profile photos, file relay".
