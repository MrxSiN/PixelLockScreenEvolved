package my.github.MrxSiN.pixellockscreenevolved.host

import android.media.AudioAttributes
import android.media.AudioPlaybackConfiguration

/** Android's playback SystemApi gives SystemUI the active player's audio session. */
internal object VisualizerPlaybackApi {
    private val active by lazy { runCatching { AudioPlaybackConfiguration::class.java.getMethod("isActive") }.getOrNull() }
    private val sessionId by lazy { runCatching { AudioPlaybackConfiguration::class.java.getMethod("getSessionId") }.getOrNull() }

    /** A single identifiable media session, or null when the visualizer should use the mix. */
    fun activeSession(configs: List<AudioPlaybackConfiguration>): Int? {
        val isActive = active ?: return null
        val getSessionId = sessionId ?: return null
        return runCatching {
            configs.asSequence()
                .filter { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA && isActive.invoke(it) == true }
                .map { (getSessionId.invoke(it) as? Int)?.takeIf { id -> id > 0 } }
                .distinct()
                .singleOrNull()
        }.getOrNull()
    }
}
