[Español](README.es.md)

<p align="center"><img src="docs/banner@2x.png" width="720" alt="Hopline"></p>

# Hopline

> Play your singleplayer world with friends in one click. No accounts, no port forwarding, no cloud.

[Discord](https://discord.gg/bYCJXYBxtj) · [Ko-fi](https://ko-fi.com/lxgnzlz05) · [Report a bug](https://github.com/Gnevoo/hopline/issues)

## How it works (players)

1. The host opens their singleplayer world and presses **Esc → "Invite friends"** (or types `/hopline invite`). The mod copies an invite code that starts with `hop1:`.
2. The friend opens **Multiplayer → Direct Connection** (or **Add Server**), pastes the code and joins.
3. The world is only reachable while the host is playing.

The invite code is masked (shown as stars) in text boxes.

## Connection methods

Hopline tries these automatically, fastest first:

| # | Method | How it connects |
|---|---|---|
| 1 | **Same network (LAN)** | Direct connection when host and friend are on the same local network. |
| 2 | **Router port mapping (UPnP)** | Opens a port on the host's router; also opens the voice chat UDP ports (Simple Voice Chat, Plasmo Voice). |
| 3 | **Direct peer-to-peer** | UDP hole punching (STUN) with KCP reliable transport and an end-to-end encrypted SecureChannel. |
| 4 | **Encrypted relay fallback** | Relays compatible with iroh, used when no direct path opens. |

Join requests travel through the relay and ntfy.sh; no account and no server of ours is needed.

## Relays

Built in are n0's four public relays (Europe, US East, US West, Asia-Pacific) and PermaLAN's own relays on Heroku in Europe and the US (always on); the fastest one answering is used. The Heroku relays need an access token that is built into Hopline; anyone can read it in the source (it only stops casual abuse). `hopline.relays` and `hopline.relay.token` still let you use your own relay; your token is sent only to the relays you list.

The Europe relay is donated by [Jesús Rodríguez (@Jelosus2)](https://github.com/Jelosus2). Thank you!

## Features

- **Voice chat**: Simple Voice Chat and Plasmo Voice work on every route (LAN, Tailscale, UPnP, direct P2P, relay; Steam with the Hopline Steam add-on). In-game verification on every route is in progress during the 1.1.0 dev builds.
- **Add-on routes**: other mods can add ways to connect (Transport API); first one: Hopline Steam.
- **Server list status**: saved invites show whether the host is online, with the real ping.
- **Live `/ping`**: the `/ping`, `/ping <player>` and `/ping all` commands measure real round-trip time.
- **Mod conflict warnings**: warns about mods that conflict with LAN hosting (for example, other LAN or tunnel mods).
- **Non-premium friends can join**: each player name keeps its own identity (and inventory), even when the world switches between online and offline mode.
- **Skins**: `/skin <name>`, `/skin url <https link> [slim|classic]` and `/skin reset`; premium skins load automatically.
- **Optional passwords**: off in Hopline alone; hosts enable player passwords from PermaLAN's world settings screen.
- **Fabric and NeoForge**.

## Supported versions

| Minecraft | Fabric | NeoForge |
|---|---|---|
| 1.20.1 | Yes | — |
| 1.21.1 | Yes | Yes |
| 1.21.11 | Yes | Yes |
| 26.1.2 | Yes | Yes |
| 26.2 | Yes | Yes |
| 26.3 | Yes | Yes |
| 26.4.1 | Yes | — |

- **Requirements**: Fabric API and Fabric Language Kotlin on Fabric; Kotlin for Forge on NeoForge.
- **Client-side only**: only the players need the mod; it works with the vanilla integrated server.

## Privacy & security

- **An invite code lets anyone who has it try to join** while you host: share it only with friends.
- **Traffic is encrypted end to end.**
- **Public relays and ntfy only see encrypted data.**
- **No telemetry.**

Hopline checks once a day whether a newer version exists: it asks GitHub Releases for the latest release of the Hopline repository (and of mods built on Hopline, such as PermaLAN) and sends nothing but that request, with a `Hopline/<version>` User-Agent. The answer is cached for 24 hours in `<gameDir>/hopline/update-check.json`. You can turn the check off with the `-Dhopline.updateCheck=false` system property or the "Check for updates" setting.

## Hopline and PermaLAN

[PermaLAN](https://github.com/Gnevoo/permalan) builds on Hopline to make worlds permanent: the world is stored in the players' own cloud and hosted by whoever is playing. PermaLAN requires Hopline as a separate mod (like the Kotlin language mod), so PermaLAN players install both. Use Hopline alone when you only want to play together while the host is online.

## For developers

Build with **JDK 25**: `./gradlew build` (all versions) or `./gradlew :1.21.1-fabric:build` (one version). Multi-version support comes from Stonecutter (see [DECISIONS.md](DECISIONS.md)).

Maven artifacts: `./gradlew publishToMavenLocal` publishes `dev.hopline:hopline-<loader>-<mc>:<version>` (for example `dev.hopline:hopline-fabric-1.21.1:1.0.0`). Mods can depend on it at compile time and declare it as a required dependency.

Public API: mods built on Hopline compile against the list in [PUBLIC_API.md](PUBLIC_API.md); those names follow semantic versioning and everything else in Hopline's jars is internal.

Developer system properties:

| Property (example) | Effect |
|---|---|
| `-Dhopline.transports=upnp,p2p` | A joining guest only tries these transport types. |
| `-Dhopline.host.transports=p2p` | A host only publishes these transport types. |
| `-Dhopline.ntfy.base=<url>` | Use your own ntfy server for P2P signaling. |
| `-Dhopline.relays=<url,url\|off>` | Use your own iroh relays (comma-separated); `off` turns the relay off. |
| `-Dhopline.relay.token=<token>` | Access token for the relays given in `hopline.relays` (sent only to them). |
| `-Dhopline.p2p.relayOnly=true` | A joining player skips every direct path and plays through the relay (for testing). |

The old PermaLAN 1.2.x names (`-Dpermalan.transports`, `-Dpermalan.host.transports`, `-Dpermalan.ntfy.base`) still work when the matching `hopline.*` property is unset, with a deprecation warning.

Live relay tests run with the environment variable `HOPLINE_LIVE_RELAY=1` (optional `HOPLINE_LIVE_RELAY_URL`).

## Credits

- **iroh relay protocol** — n0, inc. (MIT/Apache-2.0)
- **BLAKE3 reference** (CC0/Apache-2.0)
- **P2PClient ideas** — Tyuanfang

See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for the full licenses.

## Support

Hopline is free and open source. If it saves you a server bill, you can support it on [Ko-fi](https://ko-fi.com/lxgnzlz05). Help, news and beta builds on [Discord](https://discord.gg/bYCJXYBxtj).

## License

MIT © Gnevoo (see [LICENSE](LICENSE)).
