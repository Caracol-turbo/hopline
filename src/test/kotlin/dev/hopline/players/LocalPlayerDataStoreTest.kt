package dev.hopline.players

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalPlayerDataStoreTest {

    @TempDir
    lateinit var tmp: Path

    private fun store(): LocalPlayerDataStore = LocalPlayerDataStore(tmp.resolve("world"))

    @Test
    fun `readSmall is null when absent`() {
        assertNull(store().readSmall("identities.json"))
    }

    @Test
    fun `create if absent twice gives ok then conflict`() {
        val store = store()
        val first = store.writeIfMatch("identities.json", "one".toByteArray(), null)
        val ok = assertIs<PlayerDataStore.Write.Ok>(first)
        val read = assertNotNull(store.readSmall("identities.json"))
        assertContentEquals("one".toByteArray(), read.bytes)
        assertEquals(ok.etag, read.etag)

        val second = store.writeIfMatch("identities.json", "two".toByteArray(), null)
        val conflict = assertIs<PlayerDataStore.Write.Conflict>(second)
        assertEquals(ok.etag, conflict.currentEtag)
        assertEquals(ok.etag, store.readSmall("identities.json")?.etag)
    }

    @Test
    fun `update with right and wrong etag`() {
        val store = store()
        assertIs<PlayerDataStore.Write.Ok>(store.writeIfMatch("identities.json", "one".toByteArray(), null))
        val etag = assertNotNull(store.readSmall("identities.json")).etag

        val wrong = store.writeIfMatch("identities.json", "bad".toByteArray(), "not-the-etag")
        val conflict = assertIs<PlayerDataStore.Write.Conflict>(wrong)
        assertEquals(etag, conflict.currentEtag)
        assertContentEquals("one".toByteArray(), store.readSmall("identities.json")?.bytes)

        val right = store.writeIfMatch("identities.json", "two".toByteArray(), etag)
        val ok = assertIs<PlayerDataStore.Write.Ok>(right)
        assertTrue(ok.etag != etag)
        val read = assertNotNull(store.readSmall("identities.json"))
        assertContentEquals("two".toByteArray(), read.bytes)
        assertEquals(ok.etag, read.etag)
    }

    @Test
    fun `list returns entries under prefix with relative paths`() {
        val store = store()
        assertTrue(store.list("skins/").isEmpty())
        store.writeIfMatch("skins.json", "index".toByteArray(), null)
        store.writeIfMatch("skins/aaa.png", ByteArray(3), null)
        store.writeIfMatch("skins/bbb.png", ByteArray(5), null)

        val skins = store.list("skins/")
        assertEquals(listOf("skins/aaa.png", "skins/bbb.png"), skins.map { it.path })
        assertEquals(listOf(3L, 5L), skins.map { it.size })

        val all = store.list("")
        assertEquals(listOf("skins.json", "skins/aaa.png", "skins/bbb.png"), all.map { it.path })
    }

    @Test
    fun `readRange reads slices`() {
        val store = store()
        store.writeIfMatch("big.bin", (0 until 100).map { it.toByte() }.toByteArray(), null)
        assertContentEquals(ByteArray(10) { (20 + it).toByte() }, store.readRange("big.bin", 20, 10))
        assertContentEquals(ByteArray(5) { (95 + it).toByte() }, store.readRange("big.bin", 95, 10))
        assertTrue(store.readRange("big.bin", 200, 10).isEmpty())
        assertTrue(store.readRange("big.bin", 10, 0).isEmpty())
    }

    @Test
    fun `upload copies the file under the store root`() {
        val store = store()
        val src = tmp.resolve("incoming.png")
        val bytes = ByteArray(128) { (it * 7).toByte() }
        Files.write(src, bytes)
        store.upload("skins/abc.png", src)
        assertContentEquals(bytes, store.readRange("skins/abc.png", 0, bytes.size))
        assertEquals(listOf("skins/abc.png"), store.list("skins/").map { it.path })
        assertEquals(bytes.size.toLong(), store.list("skins/").single().size)
    }
}
