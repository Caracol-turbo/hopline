# Hopline public API

Mods built on Hopline (for example PermaLAN) may compile against and call everything listed
below. Everything else in Hopline's jars is internal: it may change or disappear in any release
without notice, even where it is still public in bytecode because Hopline's own Java mixins and
loader entrypoints need it.

Versioning follows semantic versioning for this list: breaking changes to a listed name happen
only in a major release (2.0), while additions and compatible changes may arrive in minor or patch
releases. The wire formats and the frozen identifiers in `dev.hopline.compat.WireCompat` never
change within the 1.x line.

## dev.hopline

- `dev.hopline.DevFlags` — system property names and parsing for transport restrictions (`hopline.transports`, `hopline.host.transports`).
- `dev.hopline.HookRegistration` — handle returned by a hook registration; `close()` removes the listener (closing twice is harmless).
- `dev.hopline.HoplineHooks` — registry for worlds another mod shares its own way (`registerInviteHandledElsewhere`, `inviteHandledElsewhere`) and `openingLanForInvite`.

## dev.hopline.api.transport (transport API, version 1)

Stable API for add-on routes (another way to reach a host, e.g. an add-on mod). No Minecraft classes; texts are translation keys. Additive only within `HoplineTransports.API_VERSION` 1.

- `dev.hopline.api.transport.HoplineTransports` — registry of add-on routes (`API_VERSION`, `BUILT_IN_TYPES`, `register`, `all`, `forType`); `register` returns a `HookRegistration` and rejects malformed, built-in or duplicate types.
- `dev.hopline.api.transport.HoplineTransport` — an add-on route (`type`, `displayName`, `joinBudgetMs`, `status`, `startHosting`, `connect`, `slowRelayAdvice`); its join attempt runs alongside Hopline's P2P attempt.
- `dev.hopline.api.transport.HostedRoute` — the host side of a route for one shared world (`addresses`, `close`).
- `dev.hopline.api.transport.RouteTunnel` — a guest's open path to the host (`localPort`, `summary`, `close`).
- `dev.hopline.api.transport.TransportStatus` — what a route can do right now (`state`: `READY`, `STARTING`, `UNAVAILABLE`; `detail`).
- `dev.hopline.api.transport.Text` — a translation key with plain-text arguments (`key`, `args`).
- `dev.hopline.api.transport.SlowRelayContext` — passed to `slowRelayAdvice` when a session runs over a slow relay (`side`: `HOST`, `GUEST`; `peerOffered`; `slowPlayers`).
- `dev.hopline.api.transport.RouteAdvice` — what Hopline shows for a slow relay (`title`, `body`, `logOnly`); once per session, with "Don't show again" per route type (`/hopline hint off <type>`).
- `dev.hopline.api.transport.HoplineVoice` — voice chat integration for add-on routes (`hostEndpoints(gamePort): List<VoiceEndpoint>` and `reportHostBridge(mod, routeType, active)` on the host, `installedLocally(mod)` and `reportGuestBridge(mod, port, active)` on the guest). Additive to API v1.
- `dev.hopline.api.transport.VoiceEndpoint` — a voice mod endpoint on the host (`mod`: `"svc"` or `"plasmo"`, `port`). Additive to API v1.

## dev.hopline.client

- `dev.hopline.client.HoplineClient.lastDisconnectReasonKey` — translation key of the reason of the last disconnect screen (for example `multiplayer.disconnect.server_shutdown`), or null.
- `dev.hopline.client.HoplineClient.openNextTick(Runnable)` — runs the action on the client thread on a later tick, once no chat screen is open; commands typed in chat must open screens through it.
- `dev.hopline.client.InviteFields` — invite codes in vanilla's server screens for every registered `InviteScheme`: masking, paste clean-up, entry naming, adding to the server list, and routing joins and pings (`revealInvites`, `maskedInvite`, `addToList`, ...).

## dev.hopline.client.settings

- `dev.hopline.client.settings.SettingsPage` — a page another mod adds to Hopline's settings screen (`id`, `order`, `title`, `description`, `open`); shown as a button that opens the screen `open` returns, sorted by `order` then `id`.
- `dev.hopline.client.settings.SettingsPages` — registry of settings pages (`register`, `sorted`); registering the same `id` replaces the old page and closing the returned `HookRegistration` removes it.
- `dev.hopline.client.settings.HoplineSettings` — opens Hopline's settings screen (`open(parent)`). Client thread.

## dev.hopline.client.status

- `dev.hopline.client.status.StatusPlayer` — one player row of the status screen (`name`, `route`, `rttMs`, null when latency is unknown).
- `dev.hopline.client.status.HostStatusSource` — what the mod hosting the current world exposes to the status screen (`isActive`, `routes`, `players`, `inviteCode`, `onInviteShared`).
- `dev.hopline.client.status.StatusButton` — a button a section adds to the status screen's bottom row (`label`, `active`, `onPress`); `label` and `active` may be functions re-read every tick and after a press.
- `dev.hopline.client.status.HoplineStatus` — opens Hopline's world status screen, the same one "Invite friends" opens (`open(parent)`).
- `dev.hopline.client.status.StatusColumn` — which column a section prefers when the screen is wide enough for two (`LEFT`, `RIGHT`).
- `dev.hopline.client.status.StatusSectionProvider` — a section of the status screen (`id`, `order`, `column`, `visible`, `title`, `draw`, `buttons`).
- `dev.hopline.client.status.HostStatusSources` — registry of host status sources (`register`, `active`).
- `dev.hopline.client.status.StatusSections` — registry of status screen sections (`register`, `visibleSorted`); providers registered with `StatusSections` appear in Hopline's status screen.
- `dev.hopline.client.status.StatusPlayers` — builds the player rows of the status screen from a running integrated server (`collect`).

## dev.hopline.client.ui

- `dev.hopline.client.ui.HoplineScreen` — public base screen that darkens whatever is behind so text stays readable, with the shared text colours (`BACKGROUND_DIM_COLOR`, `TEXT`, `MUTED`, `GOOD`, `AMBER`, `ERROR`).
- `dev.hopline.client.ui.HoplineUi` — colours and layout sizes for screens built on `HoplineScreen` (`GRAY`, `CAPTION`, `WARN`, `SUCCESS`, `ORANGE`, `BLOCK`, `PANEL_BORDER`, `BUTTON_HEIGHT`).
- `dev.hopline.client.ui.HoplineConfirmScreen` — vanilla yes/no `ConfirmScreen` with the same darkened background as `HoplineScreen`.
- `dev.hopline.client.ui.RowList` — centered selection list whose scrollbar sits 6 px right of the row column (`getRowWidth`, `replaceEntries`).
- `dev.hopline.client.ui.InfoColumns` — draws a column of section headers, "label: value" items and plain lines with ellipsis clipping and hover reporting to `onClippedHover`, and word-wrapped lines without clipping; a null graphics only measures (`sectionHeader`, `item`, `plainLine`, `wrappedLine`).
- `dev.hopline.client.ui.ellipsize` — `Font.ellipsize(text, maxWidth)`: text as is when it fits, otherwise cut to fit with a trailing "…".
- `dev.hopline.client.ui.wrapLines` — `Font.wrapLines(text, maxWidth)`: word-wraps a `Component` to `maxWidth` pixels, one entry per line; empty text has no lines.
- `dev.hopline.client.ui.CachedLabel` — wrapped label that only rebuilds (wraps) when its text, colour or width changes (`get`).

## dev.hopline.compat

- `dev.hopline.compat.WireCompat` — frozen protocol identifiers (handshake salt, ntfy/auth/skin prefixes, payload ids, relay placeholder); never rename or reformat.
- `dev.hopline.compat.mcVersionName` — the running Minecraft version name.
- `dev.hopline.compat.mcProtocolVersion` — the running Minecraft protocol version.
- `dev.hopline.compat.pushPose` — `GuiGraphics.pushPose()` across versions.
- `dev.hopline.compat.popPose` — `GuiGraphics.popPose()` across versions.
- `dev.hopline.compat.translate` — `GuiGraphics.translate(x, y)` across versions.
- `dev.hopline.compat.blitTexture` — `GuiGraphics.blitTexture(...)` across versions.
- `dev.hopline.compat.tooltip` — `GuiGraphics.tooltip(font, text, x, y)` across versions.
- `dev.hopline.compat.drawCentered` — `MultiLineLabel.drawCentered(g, x, y, lineHeight)` across versions.
- `dev.hopline.compat.drawLeft` — `MultiLineLabel.drawLeft(g, x, y, lineHeight)` across versions.
- `dev.hopline.compat.colored` — copies a `Component` with an RGB color.
- `dev.hopline.compat.cycleBuilder` — `CycleButton.Builder` for cycling through values.
- `dev.hopline.compat.textFormatter` — `EditBox.textFormatter` across versions.
- `dev.hopline.compat.toastSink` — `Minecraft.toastSink`: the client's system toast manager.
- `dev.hopline.compat.longToast` — shows a system toast with a long display time.
- `dev.hopline.compat.show` — `Minecraft.show(screen)`: opens a screen.
- `dev.hopline.compat.currentScreen` — `Minecraft.currentScreen`: the open screen, or null.
- `dev.hopline.compat.chatMessage` — `Minecraft.chatMessage(text)`: adds a chat line for the player.
- `dev.hopline.compat.overlayMessage` — `Minecraft.overlayMessage(text, animate)`: the action-bar message.
- `dev.hopline.compat.hudHidden` — `Minecraft.hudHidden`: true while the HUD is hidden.
- `dev.hopline.compat.buildTabBar` — builds the tab bar widget of a settings screen.
- `dev.hopline.compat.publishLan` — opens an integrated server to LAN on a port.
- `dev.hopline.compat.setCommandsForEveryone` — allows or forbids cheat commands for all players.
- `dev.hopline.compat.openLink` — opens a URL in the system browser.
- `dev.hopline.compat.openFolder` — opens a directory in the system file manager.
- `dev.hopline.compat.leaveWorld` — leaves the current world and shows a screen.
- `dev.hopline.compat.openUrlClick` — a `ClickEvent` that opens a URL.
- `dev.hopline.compat.copyClick` — a `ClickEvent` that copies text to the clipboard.
- `dev.hopline.compat.openFileClick` — a `ClickEvent` that opens a local file.
- `dev.hopline.compat.showTextHover` — a `HoverEvent` that shows text.
- `dev.hopline.compat.copiedText` — the text a `ClickEvent` copies, or null.
- `dev.hopline.compat.compoundOrEmpty` — `CompoundTag.compoundOrEmpty(key)`: child compound tag or an empty one.
- `dev.hopline.compat.stringOr` — `CompoundTag.stringOr(key, default)`: string value or the default.
- `dev.hopline.compat.pixelAbgr` — `NativeImage.pixelAbgr(x, y)`: pixel as an ABGR int.
- `dev.hopline.compat.setPixelAbgr` — `NativeImage.setPixelAbgr(x, y, abgr)`: sets a pixel from an ABGR int.
- `dev.hopline.compat.PlayerKey` — type alias for `GameProfile`, the player key used in server lists and the whitelist.
- `dev.hopline.compat.playerKey` — `ServerPlayer.playerKey()`: the player's profile key.
- `dev.hopline.compat.keyOf` — profile key of a `GameProfile`.
- `dev.hopline.compat.offlineKey` — offline-mode profile key for a player name.
- `dev.hopline.compat.lookupKey` — profile key of a named player in a server's player list, or null.
- `dev.hopline.compat.whitelistEntry` — whitelist entry for a profile key.
- `dev.hopline.compat.isOwner` — true when the player owns the singleplayer world.
- `dev.hopline.compat.setPvp` — enables or disables PvP on an integrated server.
- `dev.hopline.compat.setWhitelistEnabled` — enables or disables the whitelist.
- `dev.hopline.compat.hostServer` — `ServerPlayer.hostServer`: the server that hosts the player.
- `dev.hopline.compat.playerListOrNull` — `MinecraftServer.playerListOrNull`: the player list when it exists.
- `dev.hopline.compat.nameOrNull` — `GameProfile.nameOrNull`: the profile name where mappings expose it as nullable.
- `dev.hopline.compat.isGameMaster` — true when a command source has game-master (cheat) permissions.
- `dev.hopline.compat.scrollY` — `GuiEventListener.scrollY` across versions.
- `dev.hopline.compat.withId` — copy of a `GameProfile` with another UUID.
- `dev.hopline.compat.profileWith` — builds a `GameProfile` from id, name and one property.
- `dev.hopline.compat.suggestMatching` — command suggestions filtered by a prefix.
- `dev.hopline.compat.serverAddress` — builds a `ServerAddress` from host and port.
- `dev.hopline.compat.setShown` — shows or hides an `AbstractWidget`.
- `dev.hopline.compat.guiMouseX` — mouse X in the current screen for render signatures that no longer receive it.
- `dev.hopline.compat.guiMouseY` — mouse Y in the current screen for render signatures that no longer receive it.
- `dev.hopline.compat.onlinePlayerSuggestions` — suggestion provider over the online players' names.
- `dev.hopline.compat.resourceId` — builds a `ResourceLocation` from namespace and path.
- `dev.hopline.compat.sendCustomPayload` — sends a custom payload to a player.
- `dev.hopline.compat.PayloadRoutes` — S2C payload senders per payload id, installed by loader entrypoints on platforms that do not route raw custom payload packets to mods (Forge 1.20.1 sends them over a SimpleChannel); `register(id, sender)` and `send(...)`, which returns false when no sender is installed (nothing to route — not an error).
- `dev.hopline.compat.ToastId` — type alias for the vanilla system toast id type.
- `dev.hopline.compat.TOAST_PERIODIC` — toast id for periodic system notifications.
- `dev.hopline.compat.TOAST_UNSECURE` — toast id for insecure-chat system notifications.
- `dev.hopline.compat.MessageScreen` — type alias for the vanilla generic message screen.
- `dev.hopline.compat.readNbtFile` — reads a `CompoundTag` from an NBT file.
- `dev.hopline.compat.writeNbtFile` — writes a `CompoundTag` to an NBT file.
- `dev.hopline.compat.otherServerData` — `ServerData` for a server-list entry that is not the current server.
- `dev.hopline.compat.connectToServer` — connects the client to a server address.
- `dev.hopline.compat.openLocalWorld` — opens a saved local world in the client.
- `dev.hopline.compat.validServerIcon` — returns a valid server icon PNG or null.
- `dev.hopline.compat.markPinged` — marks a server-list entry as pinged.
- `dev.hopline.compat.cursorToEnd` — moves an `EditBox` cursor to the end of its text.
- `dev.hopline.compat.multiLineLabel` — creates a `MultiLineLabel` with the constructor of the running version.
- `dev.hopline.compat.latencyMs` — `ServerPlayer.latencyMs()`: the player's ping in milliseconds.

## dev.hopline.invite

- `dev.hopline.invite.InviteScheme` — one kind of invite code (`prefix`, `nameOf`, `join`, `ping`, server-list callbacks); implement it to register your own invite codes.
- `dev.hopline.invite.InviteSchemes` — registry of invite schemes (`register`, `all`, `find`, `isInvite`, `trimToInvite`).

## dev.hopline.join

- `dev.hopline.join.ActiveTunnel` — the single tunnel the player is connected through, a P2P client or an add-on `RouteTunnel` (`set`, `current`, `close`, `tick`, `takeJustJoined`, `closeIfDisconnected`).
- `dev.hopline.join.TransportConnector` — finds a working path from a host's transports (direct probes, then P2P with the add-on routes alongside) and returns a `Route`.
- `dev.hopline.join.TransportConnector.Phase` — connection phase reported while trying transports (`DIRECT`, `P2P`, `OTHER`).
- `dev.hopline.join.TransportConnector.Route` — where to connect (`host`, `port`, `via`, the owning `p2p` client or null, the add-on `tunnel` or null, `closeable`, `close`).

## dev.hopline.p2p

- `dev.hopline.p2p.Crypto` — key encoding, X25519, HKDF, HMAC and AEAD helpers, protocol sizes (`PUBLIC_KEY_SIZE`, `TOKEN_SIZE`, ...) and probe MACs.
- `dev.hopline.p2p.Endpoint` — host and port of a P2P endpoint (IPv6 hosts without brackets).
- `dev.hopline.p2p.Candidate` — one P2P candidate (`kind` and `endpoint`).
- `dev.hopline.p2p.FrameType` — frame type codes of the P2P session protocol, used by `Crypto`'s probe MAC helpers.
- `dev.hopline.p2p.P2pBridgePorts` — local ports that belong to live P2P tunnels (`add`, `remove`, `contains`).
- `dev.hopline.p2p.P2pClient` — joins a host through its P2P offer (`connect`, `stats`, `reportFailure`, `close`).
- `dev.hopline.p2p.P2pDiagnostics` — last known P2P diagnostic state for status screens.
- `dev.hopline.p2p.P2pHost` — publishes and runs a P2P host for a room (`start`, `stats`, `stop`, `onGuestP2pFailed`).
- `dev.hopline.p2p.RelayHealth` — health of the relay a P2P engine uses (`ownRelay`, `rateLimited`, `throttledForMs`).
- `dev.hopline.p2p.P2pSessionStats` — statistics of one P2P session (peer, address, path kind, RTT, bytes in/out, connected).
- `dev.hopline.p2p.P2pSignal` — signaling wire format helpers (base64, offers, requests, encrypted cloud requests, fail reports, paths).
- `dev.hopline.p2p.SignalCandidate` — candidate address carried in signaling JSON (`kind`, `host`, `port`).
- `dev.hopline.p2p.HostOffer` — the host's P2P offer carried in a `Transport` of type `p2p`.
- `dev.hopline.p2p.ClientRequest` — the guest's encrypted join request sent over relay, ntfy and cloud signaling.
- `dev.hopline.p2p.P2pFailReport` — the guest's failure report for the host.
- `dev.hopline.p2p.EncryptedSignal` — encrypted cloud signaling file envelope (`v`, `enc`).
- `dev.hopline.p2p.SignalStore` — shared-folder signaling backend interface (PermaLAN's cloud storage), with its nested `Entry` and `Blob`.
- `dev.hopline.p2p.SignalStore.Entry` — one signaling file (`path`, `etag`).
- `dev.hopline.p2p.SignalStore.Blob` — a signaling file's bytes (`bytes`, `etag`).
- `dev.hopline.p2p.NtfySignal` — ntfy signaling helpers (`topic`, `key`, `seal`, `open`, `publish`, `Subscriber`).
- `dev.hopline.p2p.NtfySignal.Subscriber` — ntfy subscription with its state and `start`/`stop`.
- `dev.hopline.p2p.relay.RelayMap` — relay list and home-relay choice (`regionOf`, `relays`, `pickHome`, `choose`, `chooseDetailed`, `isOwnRelay`, `lastPick`, `RelayPick`, `PickReason`, `OWN_RELAY_MAX_MS`, `OWN_RELAY_MAX_EXTRA_MS`).
- `dev.hopline.p2p.relay.RelayMap.RelayPick` — a home-relay pick (`url`, `latencyMs`, `reason`).
- `dev.hopline.p2p.relay.RelayMap.PickReason` — why a home relay was picked (`PREFERRED`, `FASTEST`, `NO_REPLY`).

## dev.hopline.players

- `dev.hopline.players.AuthContext` — auth domain of a hosted world (`worldKey`, `passwordsEnabled`).
- `dev.hopline.players.HoplineIdentity` — the active identity registry (`activate`, `deactivate`, `activeRegistry`, `isPremium`, `remap`).
- `dev.hopline.players.IdentitiesFile` — contents of `identities.json` (version and per-player entries), returned by `IdentityRegistry.snapshot()`.
- `dev.hopline.players.IdentityEntry` — one player's stable identity record (name, UUID, Mojang UUID, first seen, public key).
- `dev.hopline.players.IdentityRegistry` — per-world identity store (load, resolve, seed, public keys, flush) backed by a `PlayerDataStore`.
- `dev.hopline.players.JoinPolicy` — how a shared world treats joining players (`onlineMode`, `passwordsEnabled`, `skins`) and `applyOnlineMode`.
- `dev.hopline.players.PlayerDataStore` — small per-world file store used for identities and skins, with its nested types.
- `dev.hopline.players.PlayerDataStore.Versioned` — bytes and content etag read from the store.
- `dev.hopline.players.PlayerDataStore.Write` — result of a conditional write (`Ok` or `Conflict`).
- `dev.hopline.players.PlayerDataStore.Write.Ok` — conditional write succeeded; holds the new etag.
- `dev.hopline.players.PlayerDataStore.Write.Conflict` — conditional write failed; holds the current etag, if any.
- `dev.hopline.players.PlayerDataStore.Entry` — one listed file (`path`, `size`).
- `dev.hopline.players.PlayerHooks` — hook registries: `registerAuthContext`/`authContext` and `registerPlayerJoined`/`firePlayerJoined`.

## dev.hopline.skins

- `dev.hopline.skins.SkinService` — server-side skin service (`start`, `stop`, `applySettings`, `onJoinStatic`, `setFromName`, `setFromUrl`, `reset`, `settings`).
- `dev.hopline.skins.SkinSettings` — skin settings of a world (`skinsEnabled`, `autoSkins`, `customSkinCommands`).

## dev.hopline.transport

- `dev.hopline.transport.HostTransports` — discovers and publishes a host's transports (LAN, Tailscale, UPnP, P2P): `start`, `current`, `best`, `stop`.
- `dev.hopline.transport.Transport` — one way to reach a host (`type`, `addr`); field names are part of the lease and invite formats.

## dev.hopline.update

- `dev.hopline.update.UpdateChecker` — checks GitHub Releases for newer versions of Hopline and of mods registered with it (`register`, `startOnce`, `available`, `availableFor`, `dismiss`, `isEnabled`, `setEnabled`, `addListener`, `API_BASE_PROPERTY`, `ENABLED_PROPERTY`).
- `dev.hopline.update.UpdateChecker.Release` — one GitHub release (`version`, `url`, `name`).
- `dev.hopline.update.UpdateChecker.Update` — a newer release of a registered mod (`modId`, `displayName`, `installed`, `release`, `modrinthUrl`).

## dev.hopline.util

- `dev.hopline.util.Blake3` — BLAKE3 hash and `deriveKey` for inputs up to one chunk (1024 bytes).
- `dev.hopline.util.Hashing` — SHA-256 helpers (`sha256`, `sha256Hex`).
- `dev.hopline.util.toHex` — lowercase hex string of a `ByteArray`.
- `dev.hopline.util.Json` — shared Gson instances (`default`, `compact`, `withNulls`).
- `dev.hopline.util.str` — `JsonObject.str(name)`: field as a string when it is a JSON primitive, else null.
- `dev.hopline.util.obj` — `JsonObject.obj(name)`: field as a JSON object, else null.
- `dev.hopline.util.arr` — `JsonObject.arr(name)`: field as a JSON array, else null.
- `dev.hopline.util.Loopback` — explicit IPv4 loopback: `Loopback.V4` is the `127.0.0.1` `InetAddress` (for sockets that must reach 127.0.0.1 even when the JVM prefers IPv6).
