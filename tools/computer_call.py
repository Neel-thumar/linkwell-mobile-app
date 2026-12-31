#!/usr/bin/env python3
"""A computer that takes part in LinkWell calls: real sound and picture, peer to peer. Works on Windows, macOS and Linux.

Example for _context/calls-for-agents.md: replace `heard()` with speech to text and call `mouth.say(pcm)` with your voice.
  pip install aiortc mss
  LINKWELL_TOKEN=... python computer_call.py --server https://<hub> answer                      # wait for calls
  LINKWELL_TOKEN=... python computer_call.py --server https://<hub> ring <channelId> [--video]  # call the phone
Options: --play file.wav (said once connected), --record file.wav (what the phone says), --test-picture (instead of the screen), --once.
The token is the computer's own device token. It is read from LINKWELL_TOKEN or --token-file, never from the command line.
"""
import argparse, asyncio, fractions, json, os, sys, time, urllib.error, urllib.request, wave

import av
import numpy as np
from aiortc import MediaStreamTrack, RTCConfiguration, RTCIceServer, RTCPeerConnection, RTCSessionDescription
from aiortc.mediastreams import MediaStreamError
from aiortc.sdp import candidate_from_sdp

RATE = 48_000  # what is sent; 20 ms pieces
HEAR = 16_000  # what speech recognition wants


class Hub:
    def __init__(self, server, token):
        self.base, self.token = server.rstrip("/") + "/api/v1", token

    def _ask(self, method, path, body):
        head = {"Authorization": "Bearer " + self.token}
        if body is not None:
            head["Content-Type"] = "application/json"
        r = urllib.request.Request(self.base + path, method=method, headers=head, data=None if body is None else json.dumps(body).encode())
        with urllib.request.urlopen(r, timeout=40) as f:
            text = f.read()
            return json.loads(text) if text else None

    async def ask(self, method, path, body=None):
        return await asyncio.to_thread(self._ask, method, path, body)


class Mouth(MediaStreamTrack):
    """What the phone hears. Silence unless something was given to say()."""
    kind = "audio"

    def __init__(self):
        super().__init__()
        self.waiting, self.sent, self.began = np.zeros(0, np.int16), 0, None

    def say(self, pcm):
        """pcm: int16, mono, 48 kHz. Returns at once; the sound is sent in real time."""
        self.waiting = np.concatenate([self.waiting, pcm])

    def hush(self):
        """The person talks: stop talking."""
        self.waiting = self.waiting[:0]

    async def recv(self):
        n = RATE // 50
        self.began = self.began or time.time()
        await asyncio.sleep(max(0, self.began + self.sent / RATE - time.time()))
        piece, self.waiting = self.waiting[:n], self.waiting[n:]
        frame = av.AudioFrame.from_ndarray(np.pad(piece, (0, n - len(piece))).reshape(1, -1), format="s16", layout="mono")
        frame.sample_rate, frame.pts, frame.time_base = RATE, self.sent, fractions.Fraction(1, RATE)
        self.sent += n
        return frame


class Screen(MediaStreamTrack):
    """What the phone sees: the main screen, or a test picture."""
    kind = "video"

    def __init__(self, test, fps=10, widest=1600):
        super().__init__()
        self.test, self.fps, self.widest, self.n, self.began, self.grab = test, fps, widest, 0, None, None

    def _shot(self):
        if self.test:
            h, w = 900, 1600
            a = np.zeros((h, w, 3), np.uint8)
            a[:, :, 2] = np.linspace(30, 160, w, dtype=np.uint8)
            a[:40], a[-40:], a[:, :40], a[:, -40:] = (255, 60, 60), (60, 255, 60), (60, 60, 255), (255, 255, 60)  # edges: is anything cut off?
            x = 60 + self.n * 12 % (w - 220)
            a[400:500, x:x + 100] = 255
            return av.VideoFrame.from_ndarray(a, format="rgb24")
        import mss
        self.grab = self.grab or mss.mss()
        s = self.grab.grab(self.grab.monitors[1])
        return av.VideoFrame.from_ndarray(np.frombuffer(s.raw, np.uint8).reshape(s.height, s.width, 4).copy(), format="bgra")

    async def recv(self):
        self.began = self.began or time.time()
        await asyncio.sleep(max(0, self.began + self.n / self.fps - time.time()))
        f = self._shot()  # mss wants one thread, so not in a worker
        w = min(self.widest, f.width) // 2 * 2
        f = f.reformat(width=w, height=f.height * w // f.width // 2 * 2, format="yuv420p")
        f.pts, f.time_base = int(self.n * 90_000 / self.fps), fractions.Fraction(1, 90_000)
        self.n += 1
        return f


async def heard(track, record, stats):
    """The phone's sound as 16 kHz mono int16: give `pcm` to speech recognition here."""
    make = av.AudioResampler(format="s16", layout="mono", rate=HEAR)
    out = None
    if record:
        out = wave.open(record, "wb"); out.setnchannels(1); out.setsampwidth(2); out.setframerate(HEAR)
    try:
        while True:
            for f in make.resample(await track.recv()):
                pcm = f.to_ndarray().reshape(-1)
                stats["heard"] += len(pcm) / HEAR
                stats["loudest"] = max(stats["loudest"], int(np.abs(pcm.astype(np.int32)).max(initial=0)))
                if out:
                    out.writeframes(pcm.tobytes())
    except MediaStreamError:
        pass
    finally:
        if out:
            out.close()


async def talk(hub, call, stun, a):
    """One call, from set-up to the end. `call`: the hub's view of it; `role` says who called."""
    cid, mine, video = call["id"], call["role"] == "caller", call.get("media") == "video"
    pc = RTCPeerConnection(RTCConfiguration([RTCIceServer(stun)] if stun else []))
    mouth, over, up = Mouth(), asyncio.Event(), asyncio.Event()
    stats, tasks, ctl = {"heard": 0.0, "loudest": 0}, [], None

    def wire(ch):
        nonlocal ctl
        ctl = ch

        @ch.on("message")
        def _(m):
            m = m.decode() if isinstance(m, bytes) else m
            print("phone says", m, flush=True)
            if m == "bye":
                over.set()

        def hello():
            if video:
                ch.send("cam:1")  # my picture is on; cam:0 while nothing is shared
        ch.on("open", hello)
        if ch.readyState == "open":
            hello()

    pc.on("datachannel", wire)

    @pc.on("track")
    def _(t):
        # Only sound: the phone sends no camera picture to a computer.
        if t.kind == "audio":
            tasks.append(asyncio.ensure_future(heard(t, a.record, stats)))

    @pc.on("connectionstatechange")
    async def _():
        print("connection", pc.connectionState, flush=True)
        if pc.connectionState == "connected":
            up.set()
        elif pc.connectionState in ("failed", "closed"):
            over.set()

    pc.addTrack(mouth)
    if video:
        pc.addTransceiver(Screen(a.test_picture), direction="sendonly")
    signal = lambda kind, data: hub.ask("POST", f"/calls/{cid}/signals", {"type": kind, "data": data})

    async def set_up():
        after = 0
        while not up.is_set():
            r = await hub.ask("GET", f"/calls/{cid}/signals?after={after}&wait=20")
            after = r["cursor"]
            for s in r["signals"]:
                if s["type"] in ("offer", "answer"):
                    await pc.setRemoteDescription(RTCSessionDescription(s["data"], s["type"]))
                    if s["type"] == "offer":
                        await pc.setLocalDescription(await pc.createAnswer())  # gathers its addresses first: they are inside the answer
                        await signal("answer", pc.localDescription.sdp)
                else:
                    i = json.loads(s["data"])
                    c = candidate_from_sdp(i["c"].split(":", 1)[1])
                    c.sdpMid, c.sdpMLineIndex = i["m"], i["i"]
                    await pc.addIceCandidate(c)
            if r["call"]["status"] == "ended" and r["call"].get("reason") != "connected":
                print("ended:", r["call"].get("reason"), flush=True)
                return over.set()

    try:
        if mine:
            wire(pc.createDataChannel("ctl"))
            await pc.setLocalDescription(await pc.createOffer())
            await signal("offer", pc.localDescription.sdp)
        else:
            await hub.ask("POST", f"/calls/{cid}/accept")
        setting = asyncio.ensure_future(set_up())
        tasks.append(setting)
        ends = [asyncio.ensure_future(e.wait()) for e in (up, over)]
        await asyncio.wait([*ends, setting], timeout=90, return_when=asyncio.FIRST_COMPLETED)
        if setting.done() and setting.exception():
            raise setting.exception()
        if up.is_set():
            await hub.ask("POST", f"/calls/{cid}/connected")  # from here on the hub is not needed
            if a.play:
                for f in av.open(a.play).decode(audio=0):
                    for g in av.AudioResampler(format="s16", layout="mono", rate=RATE).resample(f):
                        mouth.say(g.to_ndarray().reshape(-1))
            try:
                await asyncio.wait_for(over.wait(), a.seconds or None)
            except asyncio.TimeoutError:
                ctl.send("bye")
                await asyncio.sleep(0.4)  # let it leave
    finally:
        if not up.is_set():
            try:
                await hub.ask("POST", f"/calls/{cid}/end")
            except urllib.error.HTTPError:
                pass
        await pc.close()
        for t in tasks:
            t.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
        print("call over", json.dumps(stats), flush=True)


async def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--server", default="http://127.0.0.1:3000")
    p.add_argument("--token-file", help="JSON with a field `token`, or the bare token")
    p.add_argument("mode", choices=["answer", "ring"])
    p.add_argument("channel", nargs="?")
    p.add_argument("--video", action="store_true")
    p.add_argument("--play")
    p.add_argument("--record")
    p.add_argument("--test-picture", action="store_true")
    p.add_argument("--seconds", type=float, default=0, help="hang up after this long")
    p.add_argument("--once", action="store_true")
    a = p.parse_args()
    token = os.environ.get("LINKWELL_TOKEN")
    if a.token_file:
        token = open(a.token_file).read().strip()
        token = json.loads(token)["token"] if token.startswith("{") else token
    if not token:
        sys.exit("Set LINKWELL_TOKEN or --token-file.")
    hub = Hub(a.server, token)
    can = await hub.ask("GET", "/capabilities")
    if "calls" not in can.get("features", []):
        sys.exit("This hub has no calls.")
    stun = can.get("calls", {}).get("stunServers", [])
    if a.mode == "ring":
        try:
            call = await hub.ask("POST", f"/channels/{a.channel}/calls", {"media": "video" if a.video else "audio"})
        except urllib.error.HTTPError as e:
            sys.exit(f"The hub refused the call: {e.code} {e.read().decode()[:300]}")
        return await talk(hub, call, stun, a)
    print("ready for calls", flush=True)
    while True:
        try:
            # calls=1 makes this computer ready for calls for 60 s; a call ends the wait at once.
            r = await hub.ask("GET", "/devices/me/changes?wait=20&calls=1")
        except (urllib.error.URLError, TimeoutError) as e:
            if getattr(e, "code", 0) == 401:
                sys.exit("The token is no longer valid.")
            await asyncio.sleep(5)
            continue
        c = r.get("incomingCall")
        if c:
            print("incoming", c.get("media", "audio"), "from", c["from"]["name"], flush=True)
            # Here: check c["channelId"] and c["from"]["deviceId"] against the phones you trust, else POST /calls/{id}/end.
            await talk(hub, {**c, "role": "callee"}, stun, a)
            if a.once:
                return


if __name__ == "__main__":
    asyncio.run(main())
