#!/usr/bin/env python3
"""A scriptable second chat participant for testing the app, speaking the LinkWell protocol.

Acts as a hub user with its own device. State (device token, chat keys) is kept in
.local/peer-<username>.json (git-ignored). Spec: _context/message-protocol.md.

  tools/peer.py --user bob_test join '<linkwell://join?... QR text>'
  tools/peer.py --user bob_test send <chatId> "hello" [--reply <hubMessageId>]
  tools/peer.py --user bob_test edit|delete <chatId> <hubMessageId> [text]
  tools/peer.py --user bob_test react <chatId> <hubMessageId> "👍"
  tools/peer.py --user bob_test sendfile <chatId> <path> <mime> ["caption"]   # encrypted file via the relay
  tools/peer.py --user bob_test getfiles <chatId> <outDir>                    # download, verify, decrypt, ack
  tools/peer.py --user bob_test avatar <image.png|jpg|webp>        # set this peer's profile photo
  tools/peer.py --user bob_test rename <chatId> "New group name"   # protocol `name` op
  tools/peer.py --user bob_test read <chatId>          # prints decoded messages, marks read
  tools/peer.py --user bob_test chats
  tools/peer.py --user alice_test create direct|"Group name"   # new encrypted chat; prints its join QR text

Password: --password, or TEST_PASSWORD from .local/test-accounts.env. Server: --server or HUB_URL there.
"""
import argparse, base64, hashlib, json, os, sys, urllib.parse
import urllib.request, http.cookiejar
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LOCAL = os.path.join(ROOT, ".local")


SCOPES = ["device:read", "device:write", "channel:read", "channel:publish"]


def env_file():
    vals = {}
    p = os.path.join(LOCAL, "test-accounts.env")
    if os.path.exists(p):
        for line in open(p):
            if "=" in line and not line.startswith("#"):
                k, v = line.strip().split("=", 1)
                vals[k] = v
    return vals


def b64u(b): return base64.urlsafe_b64encode(b).decode().rstrip("=")
def unb64u(s): return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))
def key_id(key): return hashlib.sha256(key).hexdigest()[:8]


def encrypt(key, text):
    iv = os.urandom(12)
    return b64u(iv + AESGCM(key).encrypt(iv, text.encode(), None))


def decrypt(key, out):
    raw = unb64u(out)
    return AESGCM(key).decrypt(raw[:12], raw[12:], None).decode()


class Peer:
    def __init__(self, server, user, password):
        self.server, self.user, self.password = server.rstrip("/"), user, password
        self.path = os.path.join(LOCAL, f"peer-{user}.json")
        self.state = json.load(open(self.path)) if os.path.exists(self.path) else {"keys": {}}
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))
        self.csrf = None

    def save(self):
        os.makedirs(LOCAL, exist_ok=True)
        with open(self.path, "w") as f:
            json.dump(self.state, f, indent=1)
        os.chmod(self.path, 0o600)

    def call(self, method, path, body=None, bearer=False, query=None):
        url = f"{self.server}/api/v1/{path}" + ("?" + urllib.parse.urlencode(query) if query else "")
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(url, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        if bearer:
            req.add_header("Authorization", "Bearer " + self.state["token"])
        elif self.csrf and method != "GET":
            req.add_header("X-CSRF-Token", self.csrf)
        try:
            with self.opener.open(req, timeout=90) as r:
                text = r.read().decode()
                return json.loads(text) if text else None
        except urllib.error.HTTPError as e:
            sys.exit(f"{method} {path} -> {e.code} {e.read().decode()}")

    def login(self):
        if not self.csrf:
            self.csrf = self.call("POST", "auth/login", {"username": self.user, "password": self.password})["csrfToken"]

    def ensure_device(self):
        if "token" in self.state:
            return
        self.login()
        dev = self.call("POST", "devices", {"name": f"peer.py ({self.user})"})
        tok = self.call("POST", "credentials", {"deviceId": dev["id"], "ttlDays": 30, "label": "peer.py",
                                                "scopes": SCOPES})
        self.state.update(deviceId=dev["id"], token=tok["token"], scopes=SCOPES)
        self.save()

    def ensure_scopes(self):
        """Peers made before avatars existed lack device:write: issue a new token for the same device."""
        self.ensure_device()
        if "device:write" in self.state.get("scopes", []):
            return
        self.login()
        tok = self.call("POST", "credentials", {"deviceId": self.state["deviceId"], "ttlDays": 30, "label": "peer.py", "scopes": SCOPES})
        self.state.update(token=tok["token"], scopes=SCOPES)
        self.save()

    def put_bytes(self, path, data, content_type):
        req = urllib.request.Request(f"{self.server}/api/v1/{path}", data=data, method="PUT")
        req.add_header("Content-Type", content_type)
        req.add_header("Authorization", "Bearer " + self.state["token"])
        try:
            with urllib.request.urlopen(req, timeout=90) as r:
                return json.loads(r.read().decode())
        except urllib.error.HTTPError as e:
            sys.exit(f"PUT {path} -> {e.code} {e.read().decode()}")

    def channel(self, chat_id):
        chans = self.call("GET", "devices/me/channels", bearer=True)["channels"]
        return next(c for c in chans if c["id"] == chat_id)

    def join(self, qr):
        u = urllib.parse.urlparse(qr)
        q = dict(urllib.parse.parse_qsl(u.query))
        self.ensure_device()
        self.login()
        r = self.call("POST", "invites/accept", {"token": q["t"]})
        cid = r["channelId"]
        self.call("PUT", f"devices/{self.state['deviceId']}/channels/{cid}")
        if q.get("k"):
            self.state["keys"][cid] = q["k"]
            self.save()
        print(json.dumps({"joined": cid, "status": r["status"]}))

    def create(self, name):
        """Same steps as AccountFlows.createChat + inviteQr in the app."""
        self.ensure_device()
        self.login()
        direct = name == "direct"
        ch = self.call("POST", "channels", {"type": "json", "name": f"Direct · {self.user} #{os.urandom(2).hex()}" if direct else name,
                                             "retentionCount": 1000, "maxPayloadBytes": 65536})
        key = os.urandom(32)
        self.state["keys"][ch["id"]] = b64u(key)
        self.save()
        self.call("PATCH", f"channels/{ch['id']}", {"encrypted": True})
        self.call("PUT", f"devices/{self.state['deviceId']}/channels/{ch['id']}")
        inv = self.call("POST", f"channels/{ch['id']}/invites", {"audience": "account", "role": "member", "ttlDays": 7,
                                                                "history": "all", "maxUses": 1 if direct else None})
        q = {"v": "1", "s": self.server, "t": inv["token"], "k": b64u(key)}
        if direct:
            q["d"] = "1"
        print(json.dumps({"chatId": ch["id"], "qr": "linkwell://join?" + urllib.parse.urlencode(q)}))

    def payload(self, chat_id, env):
        ch = self.channel(chat_id)
        env = {"lw": 1, "from": self.user, **env}
        if ch["type"] == "chat":
            text = env.get("b", "")
            if ch["encrypted"]:
                key = unb64u(self.state["keys"][chat_id])
                text = f"enc1.{key_id(key)}.{encrypt(key, text)}"
            return {"text": text}
        if ch["encrypted"]:
            key = unb64u(self.state["keys"][chat_id])
            return {"enc": "1", "kid": key_id(key), "ct": encrypt(key, json.dumps(env, ensure_ascii=False))}
        return {**env, "text": env.get("b") or f"({env['k']})"}

    def publish(self, chat_id, env, reply=None):
        body = {"payload": self.payload(chat_id, env)}
        # As the app does: only real messages ask for a notification, and only on hubs that know the field.
        if env["k"] in ("msg", "file") and "push-notify" in self.call("GET", "capabilities")["features"]:
            body["notify"] = True
        if reply:
            body["replyTo"] = reply
        m = self.call("POST", f"channels/{chat_id}/messages", body, bearer=True)
        print(json.dumps({"id": m["id"], "cursor": m["cursor"]}))

    def send_file(self, chat_id, path, mime, caption=None):
        """Protocol `file` kind: encrypt with a fresh key, upload by signed link, publish {f:{...}} (see _context/files.md)."""
        data = open(path, "rb").read()
        fkey = os.urandom(32)
        iv = os.urandom(12)
        enc = iv + AESGCM(fkey).encrypt(iv, data, None)
        made = self.call("POST", f"channels/{chat_id}/blobs", {"size": len(enc)}, bearer=True)
        up = made["upload"]
        req = urllib.request.Request(up["url"], data=enc, method="PUT")
        for k, v in up["headers"].items():
            if k.lower() not in ("content-length", "host"):
                req.add_header(k, v)
        urllib.request.urlopen(req, timeout=120).read()
        self.call("POST", f"blobs/{made['blobId']}/complete", None, bearer=True)
        f = {"id": made["blobId"], "key": b64u(fkey), "sha": hashlib.sha256(enc).hexdigest(), "mime": mime,
             "size": len(data), "name": os.path.basename(path)}
        env = {"k": "file", "f": f}
        if caption:
            env["b"] = caption
        self.publish(chat_id, env)

    def get_files(self, chat_id, out_dir):
        """Downloads every `file` message still on the hub, checks and decrypts it, acks it."""
        r = self.call("GET", f"channels/{chat_id}/messages", bearer=True, query={"limit": 50})
        key = unb64u(self.state["keys"][chat_id])
        for m in r["messages"]:
            p = m["payload"]
            if not (isinstance(p, dict) and p.get("enc") == "1"):
                continue
            env = json.loads(decrypt(key, p["ct"]))
            f = env.get("f")
            if env.get("k") != "file" or not f:
                continue
            try:
                link = self.call_soft("GET", f"blobs/{f['id']}")
            except RuntimeError as e:
                print(json.dumps({"id": f["id"], "error": str(e)})); continue
            enc = urllib.request.urlopen(link["url"], timeout=120).read()
            ok = hashlib.sha256(enc).hexdigest() == f["sha"]
            data = AESGCM(unb64u(f["key"])).decrypt(enc[:12], enc[12:], None)
            out = os.path.join(out_dir, f["name"] or f["id"])
            open(out, "wb").write(data)
            ack = self.call("POST", f"blobs/{f['id']}/ack", None, bearer=True)
            print(json.dumps({"id": f["id"], "name": f["name"], "mime": f["mime"], "size": len(data), "sha_ok": ok,
                              "saved": out, "deleted": ack.get("deleted"), "caption": env.get("b")}))

    def call_soft(self, method, path):
        req = urllib.request.Request(f"{self.server}/api/v1/{path}", method=method)
        req.add_header("Authorization", "Bearer " + self.state["token"])
        try:
            with urllib.request.urlopen(req, timeout=90) as r:
                return json.loads(r.read().decode())
        except urllib.error.HTTPError as e:
            raise RuntimeError(f"{e.code}")

    def read(self, chat_id):
        r = self.call("GET", f"channels/{chat_id}/messages", bearer=True, query={"limit": 50})
        key = self.state["keys"].get(chat_id)
        names = {d["id"]: d["name"] for d in r.get("devices", [])}
        for m in reversed(r["messages"]):
            p = m["payload"]
            if isinstance(p, dict) and p.get("enc") == "1" and key:
                try:
                    p = json.loads(decrypt(unb64u(key), p["ct"]))
                except Exception:
                    p = {"locked": True}
            print(json.dumps({"id": m["id"], "cursor": m["cursor"], "from": names.get(m["senderDeviceId"]),
                              "replyTo": m["replyTo"], "payload": p}, ensure_ascii=False))
        print(json.dumps({"readers": r.get("readers", [])}))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    e = env_file()
    ap.add_argument("--server", default=e.get("HUB_URL", "http://127.0.0.1:3000"))
    ap.add_argument("--user", required=True)
    ap.add_argument("--password", default=e.get("TEST_PASSWORD"))
    ap.add_argument("cmd", choices=["join", "create", "send", "edit", "delete", "react", "rename", "read", "chats", "avatar", "sendfile", "getfiles"])
    ap.add_argument("args", nargs="*")
    ap.add_argument("--reply")
    a = ap.parse_args()
    p = Peer(a.server, a.user, a.password)
    if a.cmd == "join":
        return p.join(a.args[0])
    if a.cmd == "create":
        return p.create(a.args[0])
    p.ensure_device()
    if a.cmd == "chats":
        for c in p.call("GET", "devices/me/channels", bearer=True)["channels"]:
            print(json.dumps({k: c[k] for k in ("id", "name", "type", "encrypted")}))
    elif a.cmd == "send":
        p.publish(a.args[0], {"k": "msg", "b": a.args[1]}, a.reply)
    elif a.cmd == "edit":
        p.publish(a.args[0], {"k": "edit", "ref": a.args[1], "b": a.args[2]})
    elif a.cmd == "delete":
        p.publish(a.args[0], {"k": "del", "ref": a.args[1]})
    elif a.cmd == "sendfile":
        p.ensure_device()
        p.send_file(a.args[0], a.args[1], a.args[2], a.args[3] if len(a.args) > 3 else None)
    elif a.cmd == "getfiles":
        p.ensure_device()
        p.get_files(a.args[0], a.args[1])
    elif a.cmd == "avatar":
        p.ensure_scopes()
        ct = {"png": "image/png", "jpg": "image/jpeg", "jpeg": "image/jpeg", "webp": "image/webp"}[a.args[0].rsplit(".", 1)[-1].lower()]
        print(json.dumps(p.put_bytes("devices/me/avatar", open(a.args[0], "rb").read(), ct)))
    elif a.cmd == "rename":
        p.publish(a.args[0], {"k": "name", "b": a.args[1]})
    elif a.cmd == "react":
        p.publish(a.args[0], {"k": "react", "ref": a.args[1], "e": a.args[2]})
    elif a.cmd == "read":
        p.read(a.args[0])


if __name__ == "__main__":
    main()
