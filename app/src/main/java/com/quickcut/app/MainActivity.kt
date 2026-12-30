package com.quickcut.app

import android.content.ContentValues
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.widget.EditText
import android.provider.MediaStore
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.google.common.collect.ImmutableList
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
    private lateinit var textInput: EditText
    private lateinit var muteBox: CheckBox
    private lateinit var musicButton: Button
    private var musicUri: Uri? = null
    private var filter = 0
    private val filterNames = listOf("कोई नहीं", "ब्लैक एंड व्हाइट", "चटक रंग", "गर्म", "ठंडा", "उजला")
    private lateinit var saveButton: Button
    private var videoUri: Uri? = null
    private var transformer: Transformer? = null

    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) load(uri)
    }

    private val musicPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            musicUri = uri
            musicButton.text = "म्यूज़िक: चुना गया ✓"
        }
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
        textInput = EditText(this).apply {
            hint = "वीडियो पर लिखने के लिए टेक्स्ट (ज़रूरी नहीं)"
            maxLines = 2
        }
        val filterButton = Button(this).apply {
            text = "फ़िल्टर: ${filterNames[filter]}"
            setOnClickListener {
                filter = (filter + 1) % filterNames.size
                text = "फ़िल्टर: ${filterNames[filter]}"
            }
        }
        musicButton = Button(this).apply {
            text = "म्यूज़िक चुनें"
            setOnClickListener { musicPicker.launch("audio/*") }
            // देर तक दबाने से म्यूज़िक हट जाएगा
            setOnLongClickListener {
                musicUri = null
                text = "म्यूज़िक चुनें"
                true
            }
        }
        muteBox = CheckBox(this).apply { text = "वीडियो की असली आवाज़ बंद करें" }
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
        root.addView(textInput)
        val row = LinearLayout(this)
        val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(filterButton, half)
        row.addView(musicButton, LinearLayout.LayoutParams(half))
        root.addView(row)
        root.addView(muteBox)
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
        val effects = filterEffects().toMutableList()
        val text = textInput.text.toString().trim()
        if (text.isNotEmpty()) effects.add(textEffect(text))
        val edited = EditedMediaItem.Builder(item)
            .setRemoveAudio(muteBox.isChecked)
            .setEffects(Effects(emptyList(), effects))
            .build()

        val music = musicUri
        if (music == null) {
            transformer?.start(edited, temp.absolutePath)
        } else {
            // म्यूज़िक वीडियो के बराबर चलेगा; छोटा हुआ तो दोहराएगा
            val song = EditedMediaItem.Builder(MediaItem.fromUri(music)).setRemoveVideo(true).build()
            val composition = Composition.Builder(
                listOf(
                    EditedMediaItemSequence(listOf(edited)),
                    EditedMediaItemSequence(listOf(song), true)
                )
            ).experimentalSetForceAudioTrack(true).build()
            transformer?.start(composition, temp.absolutePath)
        }
    }

    private fun filterEffects(): List<Effect> = when (filter) {
        1 -> listOf(RgbFilter.createGrayscaleFilter())
        2 -> listOf(HslAdjustment.Builder().adjustSaturation(35f).build())
        3 -> listOf(RgbAdjustment.Builder().setRedScale(1.15f).setBlueScale(0.85f).build())
        4 -> listOf(RgbAdjustment.Builder().setRedScale(0.85f).setBlueScale(1.15f).build())
        5 -> listOf(Brightness(0.08f), Contrast(0.1f))
        else -> emptyList()
    }

    private fun textEffect(text: String): OverlayEffect {
        val wrapped = wrap(text)
        val size = player.videoSize
        val textSize = (minOf(size.width, size.height) / 16).coerceAtLeast(24)
        val styled = SpannableString(wrapped)
        listOf(
            AbsoluteSizeSpan(textSize),
            ForegroundColorSpan(Color.WHITE),
            BackgroundColorSpan(Color.argb(160, 0, 0, 0))
        ).forEach { styled.setSpan(it, 0, styled.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        val overlay: TextureOverlay = TextOverlay.createStaticTextOverlay(styled)
        return OverlayEffect(ImmutableList.of(overlay))
    }

    // लंबा टेक्स्ट स्क्रीन से बाहर न जाए, इसलिए लाइनें तोड़ें
    private fun wrap(text: String): String {
        val lines = mutableListOf<String>()
        var line = ""
        for (word in text.split(Regex("\\s+")).flatMap { it.chunked(22) }) {
            if (line.isNotEmpty() && line.length + word.length + 1 > 22) {
                lines.add(line)
                line = word
            } else {
                line = if (line.isEmpty()) word else "$line $word"
            }
        }
        lines.add(line)
        return lines.joinToString("\n")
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
