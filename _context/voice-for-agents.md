# Voice mode: what the computer's agent has to do
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Instructions for the program or agent on the other side of the chat (the owner's Windows PC). Give it this file. Nothing changes in how you connect, encrypt or send; there are two optional fields. How the app works: [voice mode](./voice-mode.md). How to wait for messages without polling: [connection for agents](./connection-for-agents.md). Live calls: [calls for agents](./calls-for-agents.md).
Verified: 2026-12-30 (against the app's code; not tried with the real agent)

## 1. Know that the person spoke
Inside the decrypted envelope a spoken message carries `"via":"voice"`. A typed one has no `via`.
```json
{"lw":1,"k":"msg","b":"check the deploy status","from":"neel","via":"voice"}
```
- The text comes from speech recognition: expect wrong names, missing punctuation, words that only sound right. If the meaning is unclear, ask one short question.
- It may be English, Hindi or Gujarati, also mixed with English words. Answer, and write `say`, in the same language; Hindi in Devanagari, Gujarati in Gujarati script, or it is read with an English voice (needs the app version with these languages).
- The person is looking away from the screen or has their hands full. Answer quickly.

## 2. Say what should be read aloud
Add `"say"` to your answer. `b` stays the full text for the chat.
```json
{"lw":1,"k":"msg","b":"Deploy #214 finished in 3m 12s\n- 412 tests passed\n- 2 slow","from":"GUDM PC","say":"The deploy is finished and all tests passed. Two were slow."}
```
- A card (`k:"card"`) takes it inside `d`: `"d":{"id":"m1","rev":2,"text":"...","say":"..."}`.
- One or two short sentences, the result first, at most about 300 characters (cut at 1000).
- Plain spoken words. No markdown, code, paths, links, ids or emoji. Write numbers the way they are said: "about three minutes".
- End with a question only when you need an answer.
- Without `say` the app reads the first sentences of `b` (up to about 320 characters) with the markdown removed.

## 3. Long work
- Answer within a few seconds, also when the work takes longer: `say`: "On it. This takes about two minutes."
- Then send one more message when it is done. Every message is read aloud, so do not send progress as messages.
- Progress belongs in a card that you update (same `id`, higher `rev`). An updated card is read again only when its `say` is a different text. Leave `say` out, or unchanged, while only the percentage changes.

## 4. Risky actions
Never do something that cannot be undone because of a spoken sentence, not even after a spoken "yes": words can be misheard. Send a card with a `style:"danger"` button. The person taps it in the chat and unlocks the phone.

## 5. Check
Send yourself `{"via":"voice"}` style messages for: a quick question, a task of two minutes, a question that needs asking back, and a risky request. Compare `b` and `say`.
