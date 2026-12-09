<p align="center">
  <img src="docs/icon.png" width="96" alt="Chess with Your Friends">
</p>

<h1 align="center">Chess with Your Friends</h1>

<p align="center">
  Look at a friend, press <b>B</b>, play chess.<br>
  Pause together, go loot a village, come back and keep playing.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Minecraft-26.3-3C8527?style=flat-square" alt="Minecraft 26.3">
  <img src="https://img.shields.io/badge/Loader-Fabric-DBD0B4?style=flat-square" alt="Fabric">
  <img src="https://img.shields.io/badge/Side-Client-6A9FD4?style=flat-square" alt="Client only">
  <img src="https://img.shields.io/badge/License-MIT-white?style=flat-square" alt="MIT">
</p>

![The board](docs/board.png)

## Features

- **Look + B**: challenge any player who has the mod
- **Clean board**: move hints, drag or click, move list, clocks, captured pieces
- **Pixel pieces** that fit right into Minecraft
- **Pause vote**: the game only pauses when *both* players agree
- **Friends**: add them once, then play from anywhere (other dimension, even another server)
- **Draw, resign, abort, rematch**, saved games, English and German

<table>
  <tr>
    <td><img src="docs/look-at-friend.png" alt="Look at a friend and press B"></td>
    <td><img src="docs/challenge.png" alt="Pick a time control"></td>
  </tr>
  <tr>
    <td><img src="docs/paused.png" alt="Paused by both players"></td>
    <td><img src="docs/keep-playing.png" alt="Close the board and keep playing Minecraft"></td>
  </tr>
  <tr>
    <td><img src="docs/friends.png" alt="Friends tab"></td>
    <td><img src="docs/chat.png" alt="Challenge in chat"></td>
  </tr>
</table>

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) and [Fabric API](https://modrinth.com/mod/fabric-api) for Minecraft 26.3
2. Put the jar from [Releases](../../releases) into your `mods` folder
3. Your friend does the same. The server needs nothing.

## How it works

Both mods talk through a tiny relay (`relay/relay.py`), so it works on any server, even vanilla or Paper.
You log in to it the same way you join a server (Mojang session check). It only passes moves along and stores nothing.

Own relay: run `relay.py` and set `relayUrl` in `config/chesswyf.json`.

## Build

```
./gradlew build
```

Needs Java 25. The jar lands in `build/libs/`.

## License

MIT. Font: Poppins (SIL OFL 1.1).
