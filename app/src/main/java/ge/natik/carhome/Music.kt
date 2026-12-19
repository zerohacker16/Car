package ge.natik.carhome

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

/** Пустой сервис: нужен только чтобы система разрешила читать, что сейчас играет. */
class MediaListener : NotificationListenerService()

/**
 * «Сейчас играет». Название трека видно только после выдачи доступа к уведомлениям.
 * Кнопки работают и без доступа — через медиа-клавиши.
 */
class Music(
    private val ctx: Context,
    private val onChange: (title: String?, artist: String?, playing: Boolean) -> Unit,
) {
    private val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val comp = ComponentName(ctx, MediaListener::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null

    var hasAccess = false
        private set

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { push() }
        override fun onPlaybackStateChanged(state: PlaybackState?) { push() }
        override fun onSessionDestroyed() { attach(null) }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list) }

    fun start() {
        try {
            val list = msm.getActiveSessions(comp)
            hasAccess = true
            msm.addOnActiveSessionsChangedListener(sessionsListener, comp)
            pick(list)
        } catch (e: SecurityException) {
            hasAccess = false
            onChange(null, null, false)
        }
    }

    fun stop() {
        try { msm.removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: Exception) { }
        attach(null)
    }

    fun playPause() {
        val c = controller
        if (c == null) { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); return }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    fun next() {
        val c = controller
        if (c == null) key(KeyEvent.KEYCODE_MEDIA_NEXT) else c.transportControls.skipToNext()
    }

    fun prev() {
        val c = controller
        if (c == null) key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) else c.transportControls.skipToPrevious()
    }

    private fun pick(list: List<MediaController>?) {
        val best = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull()
        attach(best)
    }

    private fun attach(c: MediaController?) {
        if (c != null && c.sessionToken == controller?.sessionToken) { push(); return }
        controller?.unregisterCallback(callback)
        controller = c
        c?.registerCallback(callback, main)
        push()
    }

    private fun push() {
        val c = controller
        val m = c?.metadata
        onChange(
            m?.getString(MediaMetadata.METADATA_KEY_TITLE),
            m?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            c?.playbackState?.state == PlaybackState.STATE_PLAYING,
        )
    }

    private fun key(code: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
