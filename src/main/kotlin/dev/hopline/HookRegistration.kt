package dev.hopline

/** A hook listener registered with Hopline. Closing it removes the listener; closing twice is harmless. */
fun interface HookRegistration : AutoCloseable {
    override fun close()
}
