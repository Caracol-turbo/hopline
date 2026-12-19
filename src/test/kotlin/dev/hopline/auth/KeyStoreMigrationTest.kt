package dev.hopline.auth

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class KeyStoreMigrationTest {

    @TempDir
    lateinit var gameDir: Path

    // PermaLAN 1.2.x KeyStore format (fd9e91f): { "<lower name>": "<base64 seed>" }. Fake seeds.
    private val legacyA = """{"alice":"dGVzdC1zZWVkLTEyMzQ=","bob":"dGVzdC1zZWVkLTU2Nzg="}""".toByteArray(StandardCharsets.UTF_8)
    private val legacyB = """{"carol":"dGVzdC1zZWVkLWFiY2Q="}""".toByteArray(StandardCharsets.UTF_8)
    private val alreadyThere = """{"dave":"dGVzdC1zZWVkLTk5OTk="}""".toByteArray(StandardCharsets.UTF_8)

    private fun legacyDir(): Path = gameDir.resolve("permalan").resolve("keys")

    private fun targetDir(): Path = gameDir.resolve("hopline").resolve("keys")

    @Test
    fun `copies missing legacy files only and is idempotent`() {
        Files.createDirectories(legacyDir())
        Files.createDirectories(targetDir())
        Files.write(legacyDir().resolve("cloud-a.json"), legacyA)
        Files.write(legacyDir().resolve("cloud-b.json"), legacyB)
        Files.write(targetDir().resolve("cloud-b.json"), alreadyThere)

        assertEquals(1, KeyStore.migrateLegacy(gameDir))

        // Missing one copied byte-identical; existing one untouched; originals still there.
        assertContentEquals(legacyA, Files.readAllBytes(targetDir().resolve("cloud-a.json")))
        assertContentEquals(alreadyThere, Files.readAllBytes(targetDir().resolve("cloud-b.json")))
        assertContentEquals(legacyA, Files.readAllBytes(legacyDir().resolve("cloud-a.json")))
        assertContentEquals(legacyB, Files.readAllBytes(legacyDir().resolve("cloud-b.json")))

        assertEquals(0, KeyStore.migrateLegacy(gameDir))
        assertContentEquals(legacyA, Files.readAllBytes(targetDir().resolve("cloud-a.json")))
        assertContentEquals(alreadyThere, Files.readAllBytes(targetDir().resolve("cloud-b.json")))
    }

    @Test
    fun `creates the target folder and ignores non json entries`() {
        Files.createDirectories(legacyDir().resolve("folder.json"))
        Files.write(legacyDir().resolve("notes.txt"), legacyA)
        Files.write(legacyDir().resolve("cloud-c.json"), legacyB)
        assertFalse(Files.exists(targetDir()))

        assertEquals(1, KeyStore.migrateLegacy(gameDir))

        assertContentEquals(legacyB, Files.readAllBytes(targetDir().resolve("cloud-c.json")))
        assertFalse(Files.exists(targetDir().resolve("notes.txt")))
        assertFalse(Files.exists(targetDir().resolve("folder.json")))
    }

    @Test
    fun `no legacy folder copies nothing`() {
        assertEquals(0, KeyStore.migrateLegacy(gameDir))
        assertFalse(Files.exists(targetDir()))
    }
}
