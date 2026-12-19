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
repository to `build/repo`. PermaLAN depends on these coordinates and nests the jar (Fabric `include`,
NeoForge `jarJar`), so players install one file. A composite build (`includeBuild`) was rejected: Loom's
remapping of included-build mods and Stonecutter's per-tree projects make it fragile, while plain
Maven coordinates work the same locally, in CI and from a future public Maven repository.

## 4. Kotlin, not pure Java

The network engine (~6,000 lines) is Kotlin and well tested. A Java port would be a rewrite of
security-sensitive code (KCP, SecureChannel, relay protocol) for one benefit: not requiring the Kotlin
language adapter. Hopline keeps Kotlin and requires Fabric Language Kotlin / Kotlin for Forge, which
PermaLAN players already have and which mod launchers install automatically as a listed dependency.
Loader entrypoints and mixins are Java. Revisit if users report the adapter as a real obstacle.
