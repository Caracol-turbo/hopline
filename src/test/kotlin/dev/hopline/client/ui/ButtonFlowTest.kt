package dev.hopline.client.ui

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ButtonFlowTest {
    @Test
    fun `empty input gives no rows`() {
        assertEquals(emptyList<IntRange>(), ButtonFlow.pack(emptyList(), 400, 4))
    }

    @Test
    fun `three buttons fit one row when there is room`() {
        assertEquals(listOf(0..2), ButtonFlow.pack(listOf(100, 100, 100), 400, 4))
    }

    @Test
    fun `five buttons wrap at the row width`() {
        assertEquals(listOf(0..2, 3..4), ButtonFlow.pack(listOf(100, 100, 100, 100, 100), 320, 4))
    }

    @Test
    fun `a button wider than the row still gets its own row`() {
        assertEquals(listOf(0..0), ButtonFlow.pack(listOf(500), 300, 4))
    }

    @Test
    fun `exact fit stays on one row`() {
        assertEquals(listOf(0..1), ButtonFlow.pack(listOf(100, 100), 204, 4))
    }
}
