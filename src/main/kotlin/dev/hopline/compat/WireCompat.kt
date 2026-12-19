package dev.hopline.compat
/**
 * Frozen protocol identifiers. They still say "permalan" because PermaLAN 1.2.1 clients and hosts use the exact same bytes;
 * changing any of them breaks compatibility. Never rename or reformat.
 */
object WireCompat {
    const val P2P_HANDSHAKE_SALT = "permalan-p2p-v1"
    const val NTFY_TOPIC_PREFIX = "permalan-ntfy-topic-v1|"
    const val NTFY_KEY_PREFIX = "permalan-ntfy-key-v1|"
    const val AUTH_SALT_PREFIX = "permalan|"
    const val AUTH_LOGIN_PREFIX = "permalan-login-v1|"
    const val PAYLOAD_NAMESPACE = "permalan"
    const val AUTH_TASK_ID = "permalan:auth"
    const val AUTH_CHALLENGE_PATH = "auth_challenge"
    const val AUTH_ANSWER_PATH = "auth_answer"
    const val SKIN_PATH = "skin"
    const val RELAY_PLACEHOLDER_HOST = "relay.permalan.invalid"
}
