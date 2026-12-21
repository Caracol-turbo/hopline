# Hopline roadmap

## 1.1.0 (in development)

### Full voice chat support: Simple Voice Chat and Plasmo Voice, on every channel

Goal: both voice mods work for guests on every transport Hopline offers: LAN, Tailscale, UPnP,
direct P2P, relay, and Steam once that transport exists.

Known gaps today:
- Only Simple Voice Chat is detected (`VoiceChat.kt`). Plasmo Voice uses its own UDP port and
  config, so today it would only work on LAN and UPnP.
- Simple Voice Chat over direct P2P and relay has never been verified in game.

Work items:
- [x] Detect Plasmo Voice (server side: its UDP port from its config) next to SVC.
- [x] Carry the Plasmo Voice UDP traffic over the P2P/relay tunnel, as for SVC (`HostOffer.voice`).
- [x] Show the voice state for both mods in the status screen.
- [x] Steam transport: API ready (`HoplineVoice`); wiring in Hopline Steam.

In-game tests (one per voice mod and channel; two players talking both ways):

| Channel     | Simple Voice Chat | Plasmo Voice |
|-------------|-------------------|--------------|
| LAN         | [ ]               | [ ]          |
| Tailscale   | [ ]               | [ ]          |
| UPnP        | [ ]               | [ ]          |
| Direct P2P  | [ ]               | [ ]          |
| Relay       | [ ]               | [ ]          |
| Steam       | [ ] (when it exists) | [ ] (when it exists) |
