package dev.hopline.auth

import dev.hopline.Hopline
import dev.hopline.compat.currentScreen
import dev.hopline.compat.show
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.Arrays
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object AuthClient {

    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Hopline-Auth").apply { isDaemon = true }
    }

    /** The world key (cloud id for PermaLAN worlds) of the challenge last answered; used to forget a rejected key. */
    @Volatile
    private var worldKey: String? = null

    @JvmStatic
    fun worldKey(): String? = worldKey

    fun onChallenge(c: AuthChallengePayload, send: (AuthAnswerPayload) -> Unit) {
        worldKey = c.worldKey
        val mc = Minecraft.getInstance()
        val name = mc.user.name
        try {
            val stored = KeyStore.forWorld(c.worldKey).get(name)
            if (stored != null) {
                worker.execute { answerWithSeed(name, stored, c, send) }
            } else {
                mc.execute {
                    // The connecting screen ticks the connection during configuration: keep it alive underneath.
                    val connecting = mc.currentScreen
                    mc.show(
                        PasswordScreen(c.worldName, register = !c.hasPub, underlying = connecting, onDone = { pw ->
                            if (pw == null) {
                                send(AuthAnswerPayload(null, ByteArray(64), true))
                            } else {
                                val checking = CheckingScreen(connecting)
                                mc.show(checking)
                                worker.execute {
                                    try {
                                        val seed = AuthCore.deriveSeed(pw, c.worldKey, name)
                                        Arrays.fill(pw, '\u0000')
                                        KeyStore.forWorld(c.worldKey).put(name, seed)
                                        answerWithSeed(name, seed, c, send)
                                    } catch (t: Throwable) {
                                        Arrays.fill(pw, '\u0000')
                                        Hopline.LOG.warn("Auth password processing failed: {}", t.message)
                                    } finally {
                                        mc.execute { if (mc.currentScreen === checking) mc.show(connecting) }
                                    }
                                }
                            }
                        })
                    )
                }
            }
        } catch (t: Throwable) {
            Hopline.LOG.warn("Auth challenge handling failed: {}", t.message)
        }
    }

    fun onDisconnectReason(key: String?, worldKey: String?) {
        if (key != "hopline.auth.failed" || worldKey == null) return
        try {
            val name = Minecraft.getInstance().user.name
            KeyStore.forWorld(worldKey).remove(name)
        } catch (t: Throwable) {
            Hopline.LOG.warn("Failed to forget stored password: {}", t.message)
        }
    }

    private fun answerWithSeed(
        name: String,
        seed: ByteArray,
        c: AuthChallengePayload,
        send: (AuthAnswerPayload) -> Unit,
    ) {
        try {
            val msg = AuthCore.message(c.worldKey, name, c.nonce)
            val sig = AuthCore.sign(seed, msg)
            val pub = if (c.hasPub) null else AuthCore.publicKey(seed)
            send(AuthAnswerPayload(pub, sig, false))
        } catch (t: Throwable) {
            Hopline.LOG.warn("Auth answer failed: {}", t.message)
        }
    }

    private class CheckingScreen(private val underlying: Screen?) : Screen(Component.translatable("hopline.auth.checking")) {
        override fun tick() {
            super.tick()
            underlying?.tick()
        }

        override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            //? if >=1.20.5 {
            renderBackground(guiGraphics, mouseX, mouseY, partialTick)
            //?} else
            /*renderBackground(guiGraphics)*/
            guiGraphics.drawCenteredString(font, title, width / 2, height / 2 - font.lineHeight / 2, 0xFFFFFFFF.toInt())
        }
    }
}
