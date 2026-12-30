package com.quickcut.app

import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import java.io.File
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var startBar: SeekBar
    private lateinit var endBar: SeekBar
    private lateinit var info: TextView
    private lateinit var saveButton: Button
    private var videoUri: Uri? = null
    private var transformer: Transformer? = null

    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) load(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = ExoPlayer.Builder(this).build()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            fitsSystemWindows = true
        }
        val pickButton = Button(this).apply {
            text = "वीडियो चुनें"
            setOnClickListener {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
        }
        val view = PlayerView(this)
        view.player = player
        info = TextView(this).apply { text = "पहले वीडियो चुनें"; textSize = 16f }
        startBar = SeekBar(this)
        endBar = SeekBar(this)
        saveButton = Button(this).apply {
            text = "ट्रिम करके सेव करें"
            isEnabled = false
            setOnClickListener { export() }
        }

        root.addView(pickButton)
        root.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(info)
        root.addView(TextView(this).apply { text = "शुरू" })
        root.addView(startBar)
        root.addView(TextView(this).apply { text = "अंत" })
        root.addView(endBar)
        root.addView(saveButton)
        setContentView(root)

        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) {
                    player.seekTo(value.toLong())
                    showRange()
                }
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        }
        startBar.setOnSeekBarChangeListener(listener)
        endBar.setOnSeekBarChangeListener(listener)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && !saveButton.isEnabled && transformer == null) {
                    val length = player.duration.toInt()
                    startBar.max = length
                    endBar.max = length
                    startBar.progress = 0
                    endBar.progress = length
                    saveButton.isEnabled = true
                    showRange()
                }
            }
        })
    }

    private fun load(uri: Uri) {
        videoUri = uri
        saveButton.isEnabled = false
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
    }

    private fun showRange() {
        info.text = "%.1f से %.1f सेकंड".format(startBar.progress / 1000f, endBar.progress / 1000f)
    }

    private fun export() {
        val uri = videoUri ?: return
        val start = startBar.progress.toLong()
        val end = endBar.progress.toLong()
        if (end - start < 500) {
            toast("अंत, शुरू से बाद में रखें")
            return
        }
        player.pause()
        saveButton.isEnabled = false

        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(start)
            .setEndPositionMs(end)
            .build()
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()
        val temp = File(cacheDir, "trim.mp4")
        temp.delete()

        transformer = Transformer.Builder(this)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) {
                    saveToGallery(temp)
                }
                override fun onError(composition: Composition, result: ExportResult, e: ExportException) {
                    finishExport("एरर: ${e.errorCodeName}")
                }
            })
            .build()
        info.text = "सेव हो रहा है..."
        transformer?.start(item, temp.absolutePath)
    }

    private fun saveToGallery(temp: File) {
        thread {
            val message = try {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "QuickCut_${System.currentTimeMillis()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/QuickCut")
                }
                val target = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
                contentResolver.openOutputStream(target)!!.use { out ->
                    temp.inputStream().use { it.copyTo(out) }
                }
                "गैलरी में सेव हो गया"
            } catch (e: Exception) {
                "सेव नहीं हुआ: ${e.message}"
            }
            runOnUiThread { finishExport(message) }
        }
    }

    private fun finishExport(message: String) {
        transformer = null
        saveButton.isEnabled = true
        info.text = message
        toast(message)
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onStop() {
        super.onStop()
        player.pause()
    }

    override fun onDestroy() {
        transformer?.cancel()
        player.release()
        super.onDestroy()
    }
}
