# Agent rooms (chat with and control an AI agent, no account)
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: The hub's "agent connect" rooms with a phone seat. The phone chats with one AI agent and controls the room (extend, invite/replace the agent, end). No sign-in: a one-time link is the credential. Separate from hub chats (no encryption, no read ticks).
Verified: 2026-12-20

## How it works
1. Links reach the app by QR scan (chat list, Agent rooms, sign-in screen), paste, App Link `https://communication-hub.onrender.com/agent-connect/phone#lwl_…`, or `linkwell://agent-connect?hub=&link=` ([MainActivity](../app/src/main/kotlin/com/linkwell/app/MainActivity.kt) → `AppContainer.pendingAgentLink` → [Navigation](../app/src/main/kotlin/com/linkwell/app/Navigation.kt) `AgentJoinKey`). Parsing: [AgentLinks](../core/src/main/kotlin/com/linkwell/core/agent/AgentLinks.kt).
2. [AgentJoinScreen](../app/src/main/kotlin/com/linkwell/app/ui/agent/AgentJoinScreen.kt) previews without using the link, then `AgentRooms.join` claims it; the `lwa_` token goes to SecureStore (`agenttoken:<key>`), the room to Room table `agent_rooms` ([AgentDb.kt](../app/src/main/kotlin/com/linkwell/app/data/db/AgentDb.kt)).
3. "New agent room" ([AgentRoomsScreen](../app/src/main/kotlin/com/linkwell/app/ui/agent/AgentRoomsScreen.kt)): `AgentRooms.start` creates a room on the signed-in hub (else the default), claims the phone seat, and gets a fresh agent invite with a ready message; [AgentInviteSheet](../app/src/main/kotlin/com/linkwell/app/ui/agent/AgentUi.kt) offers Copy / Share. The invite is held only in memory (`AppContainer.freshAgentInvite`).
4. [AgentRoomScreen](../app/src/main/kotlin/com/linkwell/app/ui/agent/AgentRoomScreen.kt) long-polls `messages?wait=25` only while visible (repeatOnLifecycle STARTED); banners (waiting / ending soon / ended); Extend, Invite or Replace agent, End room, Copy conversation, Remove.
5. Signed out: the sign-in screen's "Talk to an AI agent" opens a guest stack with the same screens (`GuestAgentNavigation`).

## Why it is this way
- The owner wants rooms with agents; the hub built them account-free, so the app keeps them apart from chats and lets them work signed out.
- Agent invites are meant to be pasted into an AI agent, so sharing them is the intended use (unlike chat QR secrets).

## Careful
- Sign-out wipes agent rooms too (clearAllTables + SecureStore clear).
- App Links: production serves assetlinks.json since 2026-12-20 (bridge R-3 done); Android verifies at install of 1.1.0+. The manifest hard-codes the production host. Other hubs work through QR, paste and `linkwell://`.
- Agent text may be markdown; shown as plain text with tappable links (no markdown rendering yet).
- After End room, the hub still answers reads (status `closed`) but refuses sends (403).
- Hub limits: room 24 h with a phone (extend resets to 24 h from now), 256 KiB per message, 10 MiB per room; claim links 30 min.

## Related
- [core/agent](../core/src/main/kotlin/com/linkwell/core/agent/_CONTEXT.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [db notes](../app/src/main/kotlin/com/linkwell/app/data/db/_CONTEXT.md)
- Hub: `/home/neel/commut` llms.txt "Agent connect"; mobile-bridge HUB-UPDATES 2026-12-19.
