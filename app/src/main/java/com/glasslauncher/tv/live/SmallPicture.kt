package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.glasslauncher.tv.HomeKeyService

/**
 * An alert's Small picture over a film or another app: the channel in the corner, without sound, what's on going on
 * behind with the remote. Back closes it; so does going to Live TV. Drawn by the Home button service, in a TextureView
 * (the TV has one video layer, and what's on has it).
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal object SmallPicture {
    private var root: FrameLayout? = null
    private var wm: WindowManager? = null
    private var player: ExoPlayer? = null
    private val main = Handler(Looper.getMainLooper())

    val showing: Boolean get() = root != null

    fun show(service: HomeKeyService, m: LiveHome.Mini) {
        close()
        val dm = service.resources.displayMetrics
        val k = dm.widthPixels / 1920f
        val w = Math.round(560 * k)
        val h = w * 9 / 16
        val app = GlassRound.of(service)
        val video = TextureView(service)
        val words = TextView(service).apply {
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 24 * k)
            typeface = Ui.semibold
            text = m.name + "  ·  " + Ui.tr("Voltar fecha", "Back closes it")
            setPadding(Math.round(20 * k), Math.round(26 * k), Math.round(20 * k), Math.round(14 * k))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0xCC000000.toInt()))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val box = FrameLayout(service).apply {
            setBackgroundColor(Color.BLACK)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, 24 * k * app)
            }
            clipToOutline = true
            addView(video, FrameLayout.LayoutParams(-1, -1))
            addView(words, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        val lp = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.END
        lp.x = Math.round(64 * k)
        lp.y = Math.round(64 * k)
        val manager = service.getSystemService(WindowManager::class.java)
        if (runCatching { manager.addView(box, lp) }.onFailure { AppLog.w("alert: no small picture: $it") }.isFailure) return
        root = box
        wm = manager
        player = make(service).also { p ->
            p.setVideoTextureView(video)
            p.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    AppLog.w("alert: small picture on")
                    main.postDelayed({ if (root === box) words.animate().alpha(0f).setDuration(400).start() }, 5_000)
                }

                override fun onPlayerError(e: PlaybackException) {
                    AppLog.w("alert: small picture: " + e.errorCodeName)
                    words.alpha = 1f
                    words.text = Ui.tr("Não deu para tocar aqui: ", "Couldn't play here: ") + m.name
                    main.postDelayed({ if (root === box) close() }, 4_000)
                }
            })
            p.setMediaItem(MediaItem.Builder().setUri(m.url).apply { if (m.mime.isNotBlank()) setMimeType(m.mime) }.build())
            p.prepare()
        }
    }

    private fun make(c: Context): ExoPlayer {
        val http = DefaultHttpDataSource.Factory().setUserAgent(LiveHome.userAgent()).setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(10_000).setReadTimeoutMs(20_000)
        val p = ExoPlayer.Builder(c).setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(c, http)))
            .setLoadControl(LiveOptions.loadControl(LiveOptions.NORMAL)).build()
        // No sound of its own, and none asked for: what's on keeps it.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setMaxVideoSize(1920, 1080).build()
        p.playWhenReady = true
        return p
    }

    fun close() {
        player?.release()
        player = null
        root?.let { r -> runCatching { wm?.removeView(r) } }
        root = null
    }
}

/** How round Glassio's corners are, against as they come (18). */
internal object GlassRound {
    fun of(c: Context): Float = ((c.applicationContext as? com.glasslauncher.tv.GlassApp)?.settings?.cornerRadius ?: 18) / 18f
}
