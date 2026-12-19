package com.shuffle.player

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

class MainActivity : ComponentActivity() {
    private var future: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private lateinit var title: TextView
    private lateinit var info: TextView
    private lateinit var playBtn: Button

    private val askPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { connect() }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playBtn.text = if (isPlaying) "⏸" else "▶"
        }
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            title.text = mediaMetadata.title ?: "Shuffle Player"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = TextView(this).apply {
            text = "Shuffle Player"; textSize = 24f; gravity = Gravity.CENTER
            setPadding(32, 32, 32, 16)
        }
        info = TextView(this).apply {
            gravity = Gravity.CENTER; setPadding(32, 0, 32, 48)
        }
        val prev = button("⏮") { player?.seekToPrevious() }
        playBtn = button("▶") { player?.let { if (it.isPlaying) it.pause() else it.play() } }
        val next = button("⏭") { player?.seekToNext() }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            addView(prev); addView(playBtn); addView(next)
        }
        val again = button("Shuffle all songs again") { loadSongs() }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(title); addView(info); addView(row); addView(again)
        })

        val needed = if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (needed.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) connect()
        else askPermissions.launch(needed)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; textSize = 22f; setOnClickListener { onClick() }
    }

    private fun connect() {
        if (future != null) return
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        future = f
        f.addListener({
            val c = f.get()
            player = c
            c.addListener(listener)
            playBtn.text = if (c.isPlaying) "⏸" else "▶"
            c.mediaMetadata.title?.let { title.text = it }
            if (c.mediaItemCount == 0) loadSongs() else info.text = "${c.mediaItemCount} songs"
        }, ContextCompat.getMainExecutor(this))
    }

    private fun loadSongs() {
        val c = player ?: return
        val base = if (Build.VERSION.SDK_INT >= 29)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val cols = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST
        )
        val where = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 30000"
        val items = mutableListOf<MediaItem>()
        contentResolver.query(base, cols, where, null, null)?.use { q ->
            while (q.moveToNext()) {
                val meta = MediaMetadata.Builder()
                    .setTitle(q.getString(1)).setArtist(q.getString(2)).build()
                items += MediaItem.Builder()
                    .setUri(ContentUris.withAppendedId(base, q.getLong(0)))
                    .setMediaMetadata(meta).build()
            }
        }
        if (items.isEmpty()) { info.text = "No songs found on this phone"; return }
        info.text = "${items.size} songs"
        c.shuffleModeEnabled = true
        c.repeatMode = Player.REPEAT_MODE_ALL
        c.setMediaItems(items, (0 until items.size).random(), 0L)
        c.prepare()
        c.play()
    }

    override fun onDestroy() {
        player?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }
}
