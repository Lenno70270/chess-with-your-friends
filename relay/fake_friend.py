"""A scripted friend for the game test: logs in to a --no-auth relay as "Kumpel" and plays along.

Game 1 (the tester challenges, plays white): accepts, answers e5, Nc6, Nf6 (and gets mated),
agrees to every pause/resume vote and accepts draw offers only if told to.
Game 2 (Kumpel challenges, plays white): f3, g4 and walks into mate.

Run: python fake_friend.py [ws://127.0.0.1:18099/ws]
"""

import asyncio
import json
import sys

import aiohttp

URL = sys.argv[1] if len(sys.argv) > 1 else "ws://127.0.0.1:18099/ws"
ME = "6b756d70-656c-4000-8000-000000000001"
NAME = "Kumpel"

GAME1_REPLIES = ["e7e5", "b8c6", "g8f6"]
GAME2_MOVES = ["f2f3", "g2g4"]


async def main():
    async with aiohttp.ClientSession() as http:
        async with http.ws_connect(URL) as ws:
            await ws.receive()  # nonce
            await ws.send_json({"t": "auth", "name": NAME, "uuid": ME})
            print("friend: connected", flush=True)
            state = {"game": None, "ply": 0, "replies": [], "color": None, "tester": None, "games": 0,
                     "want": False}

            async def send(to, d):
                await ws.send_json({"t": "send", "to": to, "d": d})

            async def my_move(to, gid):
                if not state["replies"]:
                    return
                u = state["replies"].pop(0)
                await asyncio.sleep(0.6)
                await send(to, {"k": "move", "id": gid, "n": state["ply"], "u": u, "c": 590000})
                state["ply"] += 1
                print("friend: played", u, flush=True)

            async for msg in ws:
                if msg.type != aiohttp.WSMsgType.TEXT:
                    continue
                o = json.loads(msg.data)
                if o.get("t") != "msg":
                    continue
                frm, d = o["from"], o["d"]
                k = d.get("k")
                print("friend: got", k, d.get("u", ""), flush=True)
                if k == "friend":
                    if d.get("a") == "req":
                        await asyncio.sleep(1.0)
                        await send(frm, {"k": "friend", "a": "ok"})
                    continue
                if k == "challenge":
                    await asyncio.sleep(1.0)
                    await send(frm, {"k": "accept", "id": d["id"]})
                    state.update(game=d["id"], ply=0, replies=list(GAME1_REPLIES), color=-d["color"], tester=frm)
                    if state["color"] == 1:
                        await my_move(frm, d["id"])
                elif k == "accept" and state["game"] == d["id"]:
                    # Our challenge (game 2) was accepted: we are white and move first.
                    await my_move(frm, d["id"])
                elif k == "move" and d["id"] == state["game"]:
                    state["ply"] = d["n"] + 1
                    await my_move(frm, d["id"])
                    if not state["replies"] and state["games"] == 0 and state["ply"] >= 7:
                        # Mated in game 1: challenge back after a moment, as white.
                        state["games"] = 1
                        await asyncio.sleep(4.0)
                        gid = "game-two-0001"
                        state.update(game=gid, ply=0, replies=list(GAME2_MOVES), color=1)
                        await send(frm, {"k": "challenge", "id": gid, "base": 300000, "inc": 3000, "color": 1})
                elif k == "pause" and d["id"] == state["game"]:
                    if d.get("v"):
                        await asyncio.sleep(1.5)
                        await send(frm, {"k": "pause", "id": d["id"], "want": d["want"], "v": True})
                elif k == "draw" and d.get("a") == "offer":
                    await asyncio.sleep(1.0)
                    await send(frm, {"k": "draw", "id": d["id"], "a": "decline"})


asyncio.run(main())
