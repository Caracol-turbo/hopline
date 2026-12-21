# Decisions

Short records of the choices behind Hopline's build and code, newest last. PermaLAN
(github.com/Gnevoo/permalan) follows the same build conventions.

## 1. Build stack: Stonecutter + Fabric Loom + NeoForge ModDevGradle

Compared in December 2026:

| Option | Verdict |
|---|---|
| **Stonecutter 0.10.1** (latest release) | **Kept.** One source tree, comment-based `//? if` blocks and string replacements per version, one Gradle project per version/loader. Covers 1.20.1 → 26.4.1 with no source copies, and it is what PermaLAN already uses. |
| Architectury Loom + Architectury API | Rejected. The API is a runtime dependency players must install; the "common" module split does not help a client-only mod with tiny loader entrypoints. |
| Fabric Loom (via `loom-back-compat` 0.4.3) + NeoForge ModDevGradle 2.0.151 | **Kept, under Stonecutter.** The official toolchains of each loader. `loom-back-compat` picks remapping Loom for obfuscated versions (≤ 1.21.11) and plain Loom for 26.1+. MDG moved to 2.0.151. Loom stays on 1.19: Loom 1.20 drops the mixin annotation processor by default (refmaps), a change to how mixins are remapped on obfuscated versions that needs in-game testing first. |
| Unimined 2.1 | Rejected. One plugin for every loader, but a smaller community and documentation, and it would replace two official tools that work. |
| MultiLoader-Template (jaredlll08) | Rejected. Common/Fabric/NeoForge modules per *one* Minecraft version; multiple versions would mean branches or copies. |
| Manifold / ReplayMod preprocessor | Rejected. Stonecutter does the same job with active maintenance and better IDE switching. |
| mod-publish-plugin 2.2.1 (modmuss50) | **Kept** for Modrinth/CurseForge uploads; dry run while Hopline has no store projects. |

## 2. Build layout

- Two build scripts, one per loader (`build.fabric.gradle.kts`, `build.neoforge.gradle.kts`), applied by
  Stonecutter to each version project. Each loader's logic exists once.
- **No buildSrc / convention plugin.** Stonecutter is a settings plugin and exposes its `sc` extension to
  build scripts; a precompiled plugin in buildSrc would load a second copy of Stonecutter's classes in
  another classloader and could not use `sc` safely. The per-loader scripts are the convention.
- **Versions in one place each:** tool and test library versions in `gradle/libs.versions.toml`;
  Minecraft, loader, Fabric API, Kotlin adapter versions (which change per Minecraft version) in
  `stonecutter.properties.toml`.
- **Java toolchains** per version: 17 for 1.20.1, 21 for 1.20.5–1.21.x, 25 for 26.x. Gradle runs on 25.
- **Fast builds:** Gradle daemon and build cache on; `./gradlew :<version>-<loader>:build` builds one combo.
- **CI** (`.github/workflows/build.yml`): a matrix job per combo (12), each runs `build` (compile + tests).

## 3. Maven artifacts for PermaLAN

Each combo publishes `dev.hopline:hopline-<loader>-<mc>:<version>` (the same jar players install, plus
sources). `./gradlew publishToMavenLocal` for local work; `./gradlew publish` also writes a file
repository to `build/repo`. PermaLAN compiles against these coordinates and declares Hopline as a required dependency, not
nested in its jar (user decision, 2026-12-19): players install PermaLAN + Hopline, like the Kotlin mod. A composite build (`includeBuild`) was rejected: Loom's
remapping of included-build mods and Stonecutter's per-tree projects make it fragile, while plain
Maven coordinates work the same locally, in CI and from a future public Maven repository.

## 4. Kotlin, not pure Java (user decision)

Decided by the user: keep things exactly as PermaLAN has them. Hopline stays in Kotlin (no Java
rewrite), the Kotlin runtime is not bundled or relocated, and Fabric Language Kotlin (Fabric) / Kotlin
for Forge (NeoForge) are required dependencies that players install, as with PermaLAN. Loader
entrypoints and mixins are Java.

## 5. Players: skins, identities, passwords

Players keep their world data with the world, in Hopline as well as in PermaLAN:

- **Pluggable storage.** `dev.hopline.players.PlayerDataStore` is a tiny per-world file store
  (`readSmall`, `writeIfMatch`, `upload`, `readRange`, `list`, with SHA-256 content etags).
  Hopline alone uses `LocalPlayerDataStore` on `<world>/hopline/`; PermaLAN supplies its cloud
  folder as `CloudPlayerDataStore` (Part P), so the identity, skin and password code exists once.
- **Identities.** `identities.json` keeps a stable UUID per player name (premium or not) so
  inventories survive mod changes, VPNs and online/offline switches; the login is remapped by
  `ServerLoginRemapMixin` before the player list sees it. Same file format as PermaLAN.
- **Skins.** `skins.json` plus immutable `skins/<sha256>.png` blobs, `/skin`, automatic premium
  skins and a client cache (`SkinCache` + `PlayerInfoSkinMixin`). The `permalan:skin` payload id is
  unchanged.
- **Passwords (optional).** Ed25519 login proof (`AuthCore`) with the challenge issued during the
  configuration phase; `permalan:auth_challenge` / `permalan:auth_answer` payload ids and the
  `permalan-login-v1` message format stay unchanged for wire compatibility with PermaLAN 1.2.1.
  Keys live in `<gameDir>/hopline/keys/<worldKey>.json`; an existing `permalan/keys` file is
  copied once. Passwords are off by default in Hopline alone and are enabled from PermaLAN's world
  settings UI, which also supplies the auth domain through a provider registered with
  `PlayerHooks.registerAuthContext`.
- **Join policy.** `JoinPolicy` (`onlineMode`, `passwordsEnabled`, `skins`) lives in
  `<world>/hopline/settings.json` and is applied with `JoinPolicy.applyOnlineMode` (exactly what
  PermaLAN's `WorldSettingsApplier` did). `onlineMode=false` lets non-premium friends join; the
  Invite screen toggles it.
- **Hooks.** Mods register listeners with `PlayerHooks.registerAuthContext` /
  `registerPlayerJoined` and `HoplineHooks.registerInviteHandledElsewhere`, and get a
  `HookRegistration` to close. `PlayerHooks.firePlayerJoined` is called from `PlayerListMixin`
  after a player joins (`placeNewPlayer` TAIL); PermaLAN registers its guest-link logic there.
  Hopline's mixins use `hopline$` handler/accessor names so they never clash with PermaLAN's on
  the same class.
- A world that reopened with `<world>/hopline/identities.json` re-activates its players at
  `IntegratedServer` creation (no seeding); Hopline's own invite activates them and seeds the
  players already online.

## 6. Public API and hooks

[PUBLIC_API.md](PUBLIC_API.md) is the contract for mods built on Hopline (PermaLAN): the classes
and functions listed there follow semantic versioning (breaking changes only in 2.0), and
everything else in Hopline's jars is internal. Some unlisted classes stay public in bytecode only
because Hopline's own Java mixins and loader entrypoints use them. Hooks are registries, not
assignable globals: a mod calls `PlayerHooks.registerAuthContext`,
`PlayerHooks.registerPlayerJoined` or `HoplineHooks.registerInviteHandledElsewhere` and gets a
`HookRegistration` to close. `WireCompat` holds the frozen wire identifiers (they still say
"permalan" because PermaLAN 1.2.1 uses the same bytes). Mixin targets shared with PermaLAN never
rely on injection order; PermaLAN changes Hopline's behaviour only through Hopline hooks.

Shared vanilla targets were checked: `IntegratedServer.<init>` TAIL (both: PermaLAN activates its cloud identities; Hopline returns early when `inviteHandledElsewhere` says the world is PermaLAN's, and that check reads PermaLAN's binding store, not state set by PermaLAN's own hook, so order does not matter); `PauseScreen.init` TAIL (both add a button at the same place, but Hopline's "Invite friends" is hidden through `inviteHandledElsewhere` exactly when PermaLAN adds its status button); `PlayerList` (Hopline `placeNewPlayer` TAIL vs PermaLAN `loadPlayerData`/`load` ModifyExpressionValue: different points); `Minecraft` (`tick` TAIL in both, independent; PermaLAN `stop` HEAD, Hopline `disconnect`/`setScreen` HEAD: different methods); `MinecraftServer` (accessors only, with distinct names, plus PermaLAN's stop/save hooks). No behaviour depends on injection order, so no mixin `priority` is set; PermaLAN changes Hopline's behaviour only through Hopline hooks.

## 7. How iroh-relay 1.7.0 denies a rejected token

Observed against the local iroh-relay 1.7.0 (token `localtest123`), probing a wrong token and no
token with a raw WebSocket and with `RelayClient`: the WebSocket upgrade always succeeds (no HTTP
401/403 on the handshake). The relay then sends a `Challenge` frame (type 0, 16 bytes), the client
sends its signed `ClientAuth`, and the relay answers with an `AuthDenied` frame (type 3, reason
"not authorized", bytes `03 0e "not authorized"`). It does not send a WebSocket close frame for
this. `RelayClient` therefore treats an `AuthDenied` frame as terminal (`State.DENIED`, `onDenied`
called once per connection attempt, no reconnect); an HTTP 401/403 on the upgrade is handled the
same way defensively. The host marks that relay unhealthy for 30 minutes and restarts the relay
once on a new home pick (at most twice per host session); the guest only logs it and falls back to
the other session paths.

## 8. Built-in Heroku relay and per-relay tokens

User decision: PermaLAN runs its own iroh-relay 1.7.0 on Heroku in the US (always on), added to
`RelayMap.BUILTIN_RELAYS` next to n0's four public relays with region "us". It requires an access
token (the `HEROKU_TOKEN` constant in `RelayMap`); the token is public by design and lives in the
source, because it only stops casual abuse, and it is never logged (a rejection logs "access
denied", not the value). n0's relays get no token. `RelayMap.tokenFor` matches relays by normalized
origin (scheme, lowercase host, effective port; path ignored; `wss`≡`https`, `ws`≡`http`), so a
token is sent only to the host that owns it: a custom `hopline.relays` list gets
`hopline.relay.token` only on its own origins, and no token ever goes to another host. Regions
come from the built-in entries (Heroku and n0's use1/usw1 are "us") to break near-ties by the PC's
timezone; the lowest measured latency still wins first.

How a rejection is detected: see section 7 (iroh-relay 1.7.0 sends an `AuthDenied` frame after
the challenge instead of an HTTP 401/403; `RelayClient` also handles 401/403 defensively). A
rejected relay is marked unhealthy for 30 minutes and skipped by `pickHome`; the host restarts
once on a new home pick (at most twice per session), and the guest only logs it and falls back.

## 9. Update check

Hopline asks GitHub Releases once a launch (daemon thread, on the first client tick) whether a
newer version exists, and mods built on it (PermaLAN) register their own repo with
`UpdateChecker.register`. Endpoint: `GET <apiBase>/repos/<Owner>/name/releases/latest` with
`apiBase` defaulting to `https://api.github.com` (override `-Dhopline.updateCheck.apiBase`),
headers `User-Agent: Hopline/<hopline version>` and `Accept: application/vnd.github+json`,
5 s request and connect timeouts; drafts and pre-releases are ignored and any other status or
error is treated as "no answer". Each answer is cached for 24 hours in
`<gameDir>/hopline/update-check.json` (written atomically through a temporary file): a launch
within 24 h uses the cached releases and makes no request, and a failed fetch keeps the previous
cached release for that repo. Versions are compared numerically per part with `Versions`
(`1.3.0 < 1.3.1 < 1.10.0`); dismissed versions live in the same file and hide only that exact
version. Opt-out: `-Dhopline.updateCheck=false` or the setting (`UpdateChecker.setEnabled`,
persisted as `"enabled": false`); when disabled no request is made. Only the request itself is
sent (no game or player data, nothing else): GitHub sees the IP address and the User-Agent.

## Transport API for add-on routes (user decision, 2026-12-20; ships in 1.1.0)

The user: "Hacer una api en hopline para añadir conexiones y lanzar lo de steam como un añadido".
Hopline 1.0.0 (and PermaLAN 1.3.0) ship with neither the API nor Steam. From 1.1.0, other mods add
routes through `dev.hopline.api.transport` (version 1, additive only). The Steam route (app 480)
lives in the separate "Hopline Steam" add-on repo; Hopline itself has no Steam code.

- **No Minecraft classes in the API.** Fabric 1.20.1–1.21.11 run with intermediary names, so an
  add-on that touched `Component` would need one build per version. Texts are `Text` (translation
  key + plain args) that the add-on ships in its own lang files.
- **Join order.** Add-on routes start with the P2P phase. A direct P2P path wins and cancels them; a
  P2P session that only reached the host through a relay is kept as the fallback while the routes
  get `joinBudgetMs` (default 25 s), so a cold route has time to connect.
- **Slow-relay advice.** Hopline decides when a session is slow (`SlowRelay`: n0's public relay, or
  an own relay rate-limited, throttled over 10 s, or above 400 ms on two samples in a row) and asks
  each route `slowRelayAdvice`. It shows the first answer once per session: guest, a toast and a
  chat line; host, a status-screen section listing the players on the slow relay and a chat line.
  "Don't show again" is per route type (`/hopline hint off <type>`, `<gameDir>/hopline/settings.json`).
- **Status.** Each route gets a line in the status screen's invite section (ready, waiting,
  unavailable or its own `detail`), and its tunnel's `summary` goes to chat after joining.
