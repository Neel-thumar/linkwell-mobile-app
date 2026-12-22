#!/usr/bin/env python3
"""Stand-in for the other phone in a voice call, signalling only (no audio, no WebRTC).

Uses the device of a tools/peer.py user (.local/peer-<user>.json) against the local hub.
  tools/call_peer.py --user bob_test ring <chatId> [--video]   # call the phone (video: hub feature `video-calls`); sends a fake offer
  tools/call_peer.py --user bob_test answer [seconds]  # be call-ready, wait for the phone to call, accept, print its offer/ICE, send a fake answer
The phone should then show the ring / "Calling…" screens, and fail the connection (the SDP is fake).
Real audio needs two real devices.
"""
import argparse, json, os, sys, time, urllib.request, urllib.error

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE = "http://127.0.0.1:3000/api/v1"


def req(token, method, path, body=None, timeout=40):
    r = urllib.request.Request(BASE + path, method=method, data=json.dumps(body).encode() if body is not None else None,
                               headers={"Authorization": "Bearer " + token, **({"Content-Type": "application/json"} if body is not None else {})})
    try:
        with urllib.request.urlopen(r, timeout=timeout) as f:
            t = f.read().decode()
            return json.loads(t) if t else None
    except urllib.error.HTTPError as e:
        print("HTTP", e.code, e.read().decode()[:200]); raise SystemExit(1)


def watch(token, call_id, seconds):
    after, end = 0, time.time() + seconds
    while time.time() < end:
        r = req(token, "GET", f"/calls/{call_id}/signals?after={after}&wait=10")
        after = r["cursor"]
        for s in r["signals"]:
            print("signal", s["type"], s["data"][:70].replace("\n", " | "))
        print("status", r["call"]["status"], r["call"].get("reason"))
        if r["call"]["status"] == "ended":
            return r["call"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--user", required=True)
    ap.add_argument("mode", choices=["ring", "answer"])
    ap.add_argument("arg", nargs="?")
    ap.add_argument("--video", action="store_true")
    a = ap.parse_args()
    token = json.load(open(os.path.join(ROOT, ".local", f"peer-{a.user}.json")))["token"]
    if a.mode == "ring":
        c = req(token, "POST", f"/channels/{a.arg}/calls", {"media": "video"} if a.video else None)
        print("started", c["id"], c["status"], c.get("media"))
        req(token, "POST", f"/calls/{c['id']}/signals", {"type": "offer", "data": "v=0 fake offer"})
        watch(token, c["id"], 60)
    else:
        end = time.time() + int(a.arg or 120)
        print("waiting for a call (call-ready)…")
        while time.time() < end:
            r = req(token, "GET", "/devices/me/changes?wait=10&calls=1")
            inc = r.get("incomingCall")
            if inc:
                print("incoming", inc)
                req(token, "POST", f"/calls/{inc['id']}/accept")
                after = 0
                for _ in range(6):
                    s = req(token, "GET", f"/calls/{inc['id']}/signals?after={after}&wait=5")
                    after = s["cursor"]
                    for x in s["signals"]:
                        print("signal", x["type"], len(x["data"]), "bytes", "| m=video" if "m=video" in x["data"] else "", x["data"][:60].replace("\n", " | "))
                        if x["type"] == "offer":
                            req(token, "POST", f"/calls/{inc['id']}/signals", {"type": "answer", "data": "v=0 fake answer"})
                    if s["call"]["status"] == "ended":
                        break
                print("final", watch(token, inc["id"], 20))
                return
        print("no call")


main()
