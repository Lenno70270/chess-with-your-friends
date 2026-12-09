"""Chess with Your Friends - relay.

Two players with the mod are usually on a server that knows nothing about it (Paper, a friend's
server, LAN). So the mods talk through this small relay: each client logs in with its Minecraft
account (proved the same way a server checks a joining player: the client tells Mojang's session
server it joins a "server" whose id comes from our nonce, we ask Mojang whether it did), says
which players it can see, and sends game messages to a player's UUID. The relay only forwards
them; it keeps no games and stores nothing.

Run:  python relay.py [--port 8099] [--host 127.0.0.1] [--no-auth]
--no-auth trusts the name/UUID the client sends (local tests with offline accounts only).
"""

import argparse
import asyncio
import hashlib
import json
import logging
import re
import secrets
import time
import uuid as uuidlib

from aiohttp import ClientSession, ClientTimeout, WSMsgType, web

log = logging.getLogger("chess-relay")

PROTOCOL = 1
MAX_MESSAGE = 16 * 1024
MAX_WATCH = 500
RATE = 20.0  # messages per second, sustained
BURST = 60.0
NAME_RE = re.compile(r"^[A-Za-z0-9_]{1,16}$")


class Conn:
    def __init__(self, ws, uid, name):
        self.ws = ws
        self.uid = uid
        self.name = name
        self.watching = set()
        self.tokens = BURST
        self.last = time.monotonic()

    def allow(self):
        now = time.monotonic()
        self.tokens = min(BURST, self.tokens + (now - self.last) * RATE)
        self.last = now
        if self.tokens < 1:
            return False
        self.tokens -= 1
        return True

    async def send(self, obj):
        try:
            await self.ws.send_str(json.dumps(obj, separators=(",", ":")))
        except Exception:  # closed meanwhile
            pass


class Relay:
    def __init__(self, no_auth):
        self.no_auth = no_auth
        self.clients = {}  # uuid -> Conn
        self.watchers = {}  # uuid -> set of uuids watching it
        self.http = None

    async def verify(self, name, server_id):
        """Ask Mojang whether `name` joined `server_id`; returns (uuid, name) or None."""
        url = "https://sessionserver.mojang.com/session/minecraft/hasJoined"
        try:
            async with self.http.get(url, params={"username": name, "serverId": server_id}) as r:
                if r.status != 200:
                    return None
                data = await r.json(content_type=None)
                return str(uuidlib.UUID(data["id"])), data["name"]
        except Exception as e:
            log.warning("session server check failed: %s", e)
            return None

    def watch(self, conn, uids):
        for u in conn.watching:
            s = self.watchers.get(u)
            if s:
                s.discard(conn.uid)
                if not s:
                    del self.watchers[u]
        conn.watching = set(uids)
        for u in conn.watching:
            self.watchers.setdefault(u, set()).add(conn.uid)

    async def announce(self, uid, online):
        for w in list(self.watchers.get(uid, ())):
            c = self.clients.get(w)
            if c:
                await c.send({"t": "on" if online else "off", "u": uid})

    async def handle(self, request):
        ws = web.WebSocketResponse(heartbeat=25, max_msg_size=MAX_MESSAGE)
        await ws.prepare(request)
        nonce = secrets.token_hex(16)
        await ws.send_str(json.dumps({"t": "nonce", "n": nonce, "v": PROTOCOL}))
        try:
            msg = await asyncio.wait_for(ws.receive(), 20)
            if msg.type != WSMsgType.TEXT:
                return ws
            hello = json.loads(msg.data)
            name = str(hello.get("name", ""))
            if hello.get("t") != "auth" or not NAME_RE.match(name):
                await ws.close(code=4000, message=b"bad hello")
                return ws
            if self.no_auth:
                uid, name = str(uuidlib.UUID(str(hello.get("uuid")))), name
            else:
                server_id = hashlib.sha1(("chesswyf" + nonce).encode()).hexdigest()
                found = await self.verify(name, server_id)
                if not found:
                    await ws.send_str(json.dumps({"t": "denied"}))
                    await ws.close(code=4001, message=b"not verified")
                    return ws
                uid, name = found
        except (asyncio.TimeoutError, ValueError, KeyError, TypeError):
            await ws.close(code=4000, message=b"bad hello")
            return ws

        old = self.clients.get(uid)
        if old:
            await old.ws.close(code=4002, message=b"logged in elsewhere")
        conn = Conn(ws, uid, name)
        self.clients[uid] = conn
        log.info("+ %s (%s), %d online", name, uid, len(self.clients))
        await conn.send({"t": "ok", "u": uid, "name": name})
        await self.announce(uid, True)
        try:
            async for msg in ws:
                if msg.type != WSMsgType.TEXT:
                    continue
                if not conn.allow():
                    await ws.close(code=4003, message=b"too fast")
                    break
                try:
                    data = json.loads(msg.data)
                except ValueError:
                    continue
                t = data.get("t")
                if t == "watch":
                    uids = []
                    for u in list(data.get("u", []))[:MAX_WATCH]:
                        try:
                            uids.append(str(uuidlib.UUID(str(u))))
                        except ValueError:
                            pass
                    self.watch(conn, uids)
                    await conn.send({"t": "presence", "online": [u for u in conn.watching if u in self.clients]})
                elif t == "send":
                    try:
                        to = str(uuidlib.UUID(str(data.get("to"))))
                    except ValueError:
                        continue
                    target = self.clients.get(to)
                    if target is None:
                        await conn.send({"t": "offline", "u": to})
                    else:
                        await target.send({"t": "msg", "from": uid, "name": name, "d": data.get("d")})
                elif t == "ping":
                    await conn.send({"t": "pong"})
        finally:
            if self.clients.get(uid) is conn:
                del self.clients[uid]
                await self.announce(uid, False)
            self.watch(conn, [])
            log.info("- %s, %d online", name, len(self.clients))
        return ws

    async def index(self, request):
        return web.Response(text="Chess with Your Friends relay, %d players online\n" % len(self.clients))


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8099)
    ap.add_argument("--no-auth", action="store_true")
    args = ap.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s")
    relay = Relay(args.no_auth)
    relay.http = ClientSession(timeout=ClientTimeout(total=10))
    app = web.Application()
    app.router.add_get("/", relay.index)
    app.router.add_get("/ws", relay.handle)
    runner = web.AppRunner(app)
    await runner.setup()
    await web.TCPSite(runner, args.host, args.port).start()
    log.info("relay on %s:%d%s", args.host, args.port, " (NO AUTH)" if args.no_auth else "")
    await asyncio.Event().wait()


if __name__ == "__main__":
    asyncio.run(main())
