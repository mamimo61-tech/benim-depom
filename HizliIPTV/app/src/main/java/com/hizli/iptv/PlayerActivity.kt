package com.hizli.iptv

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private var pos = 0
    private var triedHls = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Playlist.shown.isEmpty()) return finish()
        pos = state?.getInt("pos") ?: intent.getIntExtra("pos", 0)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = PlayerView(this)
        setContentView(view)
    }

    override fun onStart() {
        super.onStart()
        if (Playlist.shown.isEmpty()) return
        // Hızlı açılış: 0,5 sn veri gelince oynat, arkada 30 sn'ye kadar tamponla
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 30_000, 500, 1_500).build()
        val http = OkHttpDataSource.Factory(Net.client).setUserAgent("HizliIPTV/1.0")
        val source = DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))
        player = ExoPlayer.Builder(this).setLoadControl(load).setMediaSourceFactory(source).build().also {
            view.player = it
            it.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (!triedHls) { triedHls = true; play(true) }
                    else Toast.makeText(this@PlayerActivity, "Kanal açılamadı", Toast.LENGTH_SHORT).show()
                }
            })
        }
        play(false)
    }

    private fun play(hls: Boolean) {
        val channel = Playlist.shown[pos]
        val item = MediaItem.Builder().setUri(channel.url)
        if (hls) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        player?.run { setMediaItem(item.build()); prepare(); playWhenReady = true }
    }

    private fun zap(step: Int) {
        pos = (pos + step + Playlist.shown.size) % Playlist.shown.size
        triedHls = false
        Toast.makeText(this, Playlist.shown[pos].name, Toast.LENGTH_SHORT).show()
        play(false)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val step = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            else -> return super.dispatchKeyEvent(e)
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) zap(step)
        return true
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("pos", pos)
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
