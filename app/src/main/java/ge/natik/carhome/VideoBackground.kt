package ge.natik.carhome

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import kotlin.math.max

/** Зацикленное беззвучное видео на весь экран с обрезкой по краям (как обои). */
class VideoBackground(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    var onError: ((String) -> Unit)? = null

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var uri: Uri? = null
    private var prepared = false
    private var paused = false
    private var videoW = 0
    private var videoH = 0

    init {
        surfaceTextureListener = this
        alpha = 0f
    }

    fun setVideo(u: Uri?) {
        uri = u
        alpha = if (u == null) 0f else 1f
        restart()
    }

    fun pause() {
        paused = true
        if (prepared) try { player?.pause() } catch (e: Exception) { }
    }

    fun resume() {
        paused = false
        if (prepared) try { player?.start() } catch (e: Exception) { }
    }

    fun release() {
        prepared = false
        try { player?.release() } catch (e: Exception) { }
        player = null
    }

    private fun restart() {
        release()
        val s = surface ?: return
        val u = uri ?: return
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setDataSource(context, u)
            mp.setSurface(s)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { _, w, h ->
                videoW = w
                videoH = h
                applyCrop()
            }
            mp.setOnPreparedListener { p ->
                prepared = true
                if (!paused) p.start()
            }
            mp.setOnErrorListener { _, what, extra ->
                prepared = false
                onError?.invoke("Видео не воспроизводится (код $what/$extra). Попробуйте mp4 в H.264")
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            release()
            onError?.invoke("Не удалось открыть видео: ${e.message}")
        }
    }

    private fun applyCrop() {
        if (videoW == 0 || videoH == 0 || width == 0 || height == 0) return
        val s = max(width.toFloat() / videoW, height.toFloat() / videoH)
        val m = Matrix()
        m.setScale(videoW * s / width, videoH * s / height, width / 2f, height / 2f)
        setTransform(m)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyCrop()
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(st)
        restart()
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        applyCrop()
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        release()
        surface?.release()
        surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
}
