#!/usr/bin/env python3
"""A tiny stand-in for a laptop script, to test the app's device-control UI (not the owner's real script).

Speaks device control protocol v1 (_context/device-control-protocol.md) over an encrypted json channel:
hello+caps, reply, menu, confirm (cmdHash, ttl, single use), form, job cards with progress, long output.

  tools/control_peer.py --server http://127.0.0.1:3000 --code ABCD-EFGH --key <base64url key> --phone <phone device id>

Values come from the app's "My computer or script" setup screen. Nothing is written to disk except
.local/control-peer.json (git-ignored: device token). Stop with Ctrl-C / kill.
"""
import argparse, base64, hashlib, json, os, subprocess, sys, threading, time, urllib.request, uuid
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
b64 = lambda b: base64.urlsafe_b64encode(b).rstrip(b"=").decode()
unb64 = lambda s: base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))

CAPS = [
    {"name": "ping", "label": "Ping", "args": [], "danger": False, "heavy": False, "needsAuth": False, "group": "System"},
    {"name": "status", "label": "Status", "args": [], "danger": False, "heavy": False, "needsAuth": False, "group": "System"},
    {"name": "echo", "label": "Echo", "args": [{"name": "text", "type": "text", "required": True, "label": "Text"}],
     "danger": False, "heavy": False, "needsAuth": False, "group": "Demo"},
    {"name": "big", "label": "Long output", "args": [], "danger": False, "heavy": False, "needsAuth": False, "group": "Demo"},
    {"name": "job", "label": "Run a job", "args": [], "danger": False, "heavy": True, "needsAuth": False, "group": "Demo"},
    {"name": "wipe", "label": "Wipe temp (dangerous)", "args": [], "danger": True, "heavy": False, "needsAuth": True, "group": "Demo"},
    {"name": "sh", "label": "Run shell command", "args": [{"name": "cmd", "type": "text", "required": True, "label": "Command"}],
     "danger": False, "heavy": True, "needsAuth": True, "group": "Run"},
]
MENU = [{"label": "Status", "cmd": "status"}, {"label": "Ping", "cmd": "ping"}, {"label": "Job", "cmd": "job"}, {"label": "Long output", "cmd": "big"}]


class Peer:
    def __init__(self, a):
        self.server = a.server.rstrip("/") + "/api/v1"
        self.key = unb64(a.key)
        self.kid = hashlib.sha256(self.key).hexdigest()[:8]
        self.phone = a.phone
        self.name = a.name
        r = self.call("POST", "/pair", {"code": a.code}, auth=False)
        self.token = r["token"]
        os.makedirs(os.path.join(ROOT, ".local"), exist_ok=True)
        json.dump({"deviceName": r["deviceName"], "token": self.token}, open(os.path.join(ROOT, ".local", "control-peer.json"), "w"))
        ch = self.call("GET", "/devices/me/channels")["channels"]
        self.chan = ch[0]["id"]
        self.pending = {}   # confirm id -> (cmd, args, hash, expires)
        self.seen = {}      # cmd id -> reply envelope, for dedupe
        print("paired; channel", self.chan, "key id", self.kid, flush=True)

    def call(self, method, path, body=None, auth=True):
        req = urllib.request.Request(self.server + path, method=method, data=None if body is None else json.dumps(body).encode(),
                                     headers={"Content-Type": "application/json", **({"Authorization": "Bearer " + self.token} if auth else {})})
        with urllib.request.urlopen(req, timeout=40) as r:
            return json.loads(r.read() or b"null")

    def send(self, kind, d):
        env = {"lw": 1, "k": kind, "from": self.name, "d": d}
        iv = os.urandom(12)
        ct = b64(iv + AESGCM(self.key).encrypt(iv, json.dumps(env).encode(), None))
        self.call("POST", f"/channels/{self.chan}/messages", {"payload": {"enc": "1", "kid": self.kid, "ct": ct}})
        print("->", kind, json.dumps(d)[:100], flush=True)

    def decode(self, payload):
        if payload.get("enc") != "1":
            return None
        raw = unb64(payload["ct"])
        return json.loads(AESGCM(self.key).decrypt(raw[:12], raw[12:], None))

    def hello(self):
        self.send("hello", {"v": 1, "name": self.name, "caps_rev": "t1", "caps": CAPS, "menu": MENU})

    def reply(self, re, text, status="ok", **kw):
        self.send("reply", {"re": re, "status": status, "text": text, **kw})

    def run(self):
        self.hello()
        cur = self.call("GET", f"/channels/{self.chan}/messages?limit=1&peek=true")
        after = (cur["messages"][0]["cursor"] if cur["messages"] else "0")
        while True:
            try:
                m = self.call("GET", f"/channels/{self.chan}/messages?after={after}&peek=true")
            except OSError as e:  # the hub hiccuped or restarts: keep trying
                print("poll failed", e, flush=True); time.sleep(3); continue
            for msg in sorted(m["messages"], key=lambda x: int(x["cursor"])):  # the list's own order is not to be trusted
                if int(msg["cursor"]) <= int(after):
                    continue
                after = msg["cursor"]
                if msg["senderDeviceId"] != self.phone:
                    continue
                try:
                    env = self.decode(msg["payload"])
                except Exception as e:
                    print("cannot read", e, flush=True); continue
                if env and env.get("k") in ("cmd", "tap", "form"):
                    try:
                        self.handle(env["k"], env.get("d") or {})
                    except Exception as e:
                        print("error", e, flush=True)
            time.sleep(1)

    def handle(self, kind, d):
        print("<-", kind, json.dumps(d)[:120], flush=True)
        i = d.get("id", "")
        if kind == "cmd":
            if abs(time.time() * 1000 - d.get("ts", 0)) > 300000:
                return self.reply(i, "stale", "denied")
            if i in self.seen:
                return self.reply(i, self.seen[i], "ok")
            self.command(i, d.get("cmd"), d.get("args") or {})
        elif kind == "tap":
            p = self.pending.pop(d.get("ref"), None)
            if not p or time.time() > p[3] or d.get("cmdHash") not in (None, p[2]):
                return self.reply(i, "no pending confirmation for that id (expired, used, or not yours)", "denied")
            if d.get("value") != "yes":
                return self.reply(i, "Cancelled", "ok")
            self.execute(i, p[0], p[1])
        elif kind == "form":
            self.command(i, "echo", d.get("values") or {})

    def command(self, i, cmd, args):
        caps = {c["name"]: c for c in CAPS}
        if cmd == "hello": return self.hello()
        if cmd == "stop": self.stopped = True; return self.reply(i, "Stopping job 1")
        if cmd == "log": return self.log(i, int(args.get("offset") or 0))
        if cmd == "menu": return self.send("menu", {"id": "u" + uuid.uuid4().hex[:6], "title": self.name, "buttons": MENU})
        if cmd not in caps: return self.reply(i, f'Unknown command "{cmd}".', "unknown")
        for a in caps[cmd]["args"]:
            if a["required"] and a["name"] not in args:
                return self.send("form", {"id": "f" + uuid.uuid4().hex[:6], "re": i, "title": caps[cmd]["label"], "cmd": cmd, "fields": caps[cmd]["args"]})
        if cmd == "wipe":
            h = hashlib.sha256(json.dumps([cmd, args], sort_keys=True).encode()).hexdigest()[:16]
            q = "q" + uuid.uuid4().hex[:6]
            self.pending[q] = (cmd, args, h, time.time() + 60)
            return self.send("confirm", {"id": q, "re": i, "cmdHash": h, "text": "Wipe temp files? (pretend)", "yes": "Run", "no": "Cancel", "ttl": 60})
        self.execute(i, cmd, args)

    def execute(self, i, cmd, args):
        if cmd == "ping": text = "pong"
        elif cmd == "status": text = f"{self.name} up · load {os.getloadavg()[0]:.2f}\nencryption on · key {self.kid}"
        elif cmd == "echo": text = str(args.get("text", ""))
        elif cmd == "big": text = "\n".join(f"line {n:03d} " + "x" * 30 for n in range(1, 61))
        elif cmd == "wipe": text = "(pretend) temp wiped"
        elif cmd == "sh":
            r = subprocess.run(["bash", "-c", str(args["cmd"])], capture_output=True, text=True, timeout=10)
            text = (r.stdout + r.stderr) or "(no output)"
        elif cmd == "job":
            threading.Thread(target=self.job, daemon=True).start()
            return self.reply(i, "Job 1 running: demo", "running", job=1)
        else: text = "ok"
        self.seen[i] = text
        self.reply(i, text)

    def log(self, i, offset):
        """The log in parts of 20 lines, [next]: where the following part starts."""
        end = offset + 20
        part = "\n".join(f"{n:02d} log line of the demo job" for n in range(offset, min(end, 50)))
        self.reply(i, part, job=1, **({"more": True, "next": end} if end < 50 else {}))

    def job(self):
        self.stopped = False
        for n in range(0, 6):
            if self.stopped:
                return self.send("job", {"job": 1, "state": "stopped", "progress": n / 5, "label": "demo job", "tail": f"stopped at step {n}"})
            self.send("job", {"job": 1, "state": "running", "progress": n / 5, "label": "demo job", "tail": f"step {n} of 5"})
            time.sleep(2.5)
        self.send("job", {"job": 1, "state": "done", "progress": 1.0, "label": "demo job", "tail": "all done", "exit": 0})


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--server", default="http://127.0.0.1:3000")
    p.add_argument("--code", required=True)
    p.add_argument("--key", required=True)
    p.add_argument("--phone", required=True, help="the phone's device id (shown on the setup screen)")
    p.add_argument("--name", default="test-laptop")
    try:
        Peer(p.parse_args()).run()
    except KeyboardInterrupt:
        pass
