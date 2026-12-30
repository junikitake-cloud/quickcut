package com.quickcut.app

import android.app.AlertDialog
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.content.ContentUris
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.util.Size
import android.widget.ScrollView
import androidx.activity.OnBackPressedCallback
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import com.google.common.collect.ImmutableList
import java.io.File
import kotlin.concurrent.thread

private const val ACCENT = 0xFF2EE6A8.toInt()
private const val PANEL = 0xFF201C3D.toInt()

class MainActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var startBar: SeekBar
    private lateinit var endBar: SeekBar
    private lateinit var info: TextView
    private lateinit var saveButton: Button
    private lateinit var textPreview: TextView
    private lateinit var captionPreview: TextView
    private lateinit var audioPanel: LinearLayout
    private lateinit var textPanel: LinearLayout
    private lateinit var filterPanel: HorizontalScrollView
    private lateinit var captionPanel: LinearLayout
    private lateinit var filterRow: LinearLayout
    private lateinit var textInput: EditText
    private lateinit var muteBox: CheckBox
    private lateinit var musicButton: Button

    private var videoUri: Uri? = null
    private lateinit var editor: LinearLayout
    private lateinit var home: ScrollView
    private lateinit var recentRow: LinearLayout
    private val backToHome = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showHome()
    }
    private var musicUri: Uri? = null
    private var filter = 0
    private var captions = listOf<Caption>()
    private var captionStart = 0L
    private var busy = false
    private var ready = false
    private var transformer: Transformer? = null

    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            load(uri)
            showEditor()
        }
    }
    private val musicPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            musicUri = uri
            musicButton.text = "Music: Selected ✓"
        }
    }

    // प्रीव्यू पर कैप्शन वीडियो के साथ-साथ दिखाएँ
    private val ticker = object : Runnable {
        override fun run() {
            val time = player.currentPosition - captionStart
            val line = captions.firstOrNull { time >= it.startMs && time <= it.endMs }?.text.orEmpty()
            captionPreview.text = line
            captionPreview.visibility = if (line.isEmpty()) View.GONE else View.VISIBLE
            captionPreview.postDelayed(this, 100)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun button(label: String, color: Int = 0xFF2F2A55.toInt(), action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(if (color == ACCENT) Color.BLACK else Color.WHITE)
        background.setTint(color)
        setOnClickListener { action() }
    }

    private fun overlayText() = TextView(this).apply {
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.argb(160, 0, 0, 0))
        textSize = 16f
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(4), dp(8), dp(4))
        visibility = View.GONE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        player = ExoPlayer.Builder(this).build()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF15122B.toInt())
            window.statusBarColor = 0xFF15122B.toInt()
            window.navigationBarColor = 0xFF15122B.toInt()
            fitsSystemWindows = true
        }

        // ऊपर की पट्टी
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        top.addView(button("←", 0xFF15122B.toInt()) { showHome() }, LinearLayout.LayoutParams(dp(56), -2))
        top.addView(TextView(this).apply {
            text = "ReelKaari"
            textSize = 20f
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        saveButton = button("Export", ACCENT) { export() }.apply { isEnabled = false }
        top.addView(saveButton)
        root.addView(top)

        // प्रीव्यू
        val stage = FrameLayout(this)
        playerView = layoutInflater.inflate(R.layout.player, stage, false) as PlayerView
        playerView.player = player
        stage.addView(playerView)
        textPreview = overlayText()
        stage.addView(textPreview, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        captionPreview = overlayText()
        stage.addView(captionPreview, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply {
            bottomMargin = dp(56)
        })
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))

        // ट्रिम
        info = TextView(this).apply {
            text = ""
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        root.addView(info)
        startBar = SeekBar(this)
        endBar = SeekBar(this)
        for (bar in listOf(startBar, endBar)) {
            bar.thumbTintList = android.content.res.ColorStateList.valueOf(0xFFFF5C6C.toInt())
            bar.progressTintList = android.content.res.ColorStateList.valueOf(ACCENT)
        }
        for ((label, bar) in listOf("Start" to startBar, "End" to endBar)) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(this).apply {
                text = label
                setTextColor(Color.LTGRAY)
                setPadding(dp(12), 0, 0, 0)
            }, LinearLayout.LayoutParams(dp(52), -2))
            row.addView(bar, LinearLayout.LayoutParams(0, dp(36), 1f))
            root.addView(row)
        }

        buildPanels()
        for (panel in listOf(audioPanel, textPanel, filterPanel, captionPanel)) {
            panel.visibility = View.GONE
            panel.setBackgroundColor(PANEL)
            root.addView(panel, LinearLayout.LayoutParams(-1, -2))
        }

        // नीचे के टूल
        val tools = LinearLayout(this)
        val items = listOf<Pair<String, () -> Unit>>(
            "➕\nVideo" to { pickVideo() },
            "🎵\nAudio" to { show(audioPanel) },
            "🔤\nText" to { show(textPanel) },
            "🎨\nFilter" to { show(filterPanel) },
            "💬\nCaption" to { show(captionPanel) }
        )
        for ((label, action) in items) {
            tools.addView(button(label, PANEL, action), LinearLayout.LayoutParams(0, dp(64), 1f))
        }
        root.addView(tools)
        editor = root
        buildHome()
        val screens = FrameLayout(this)
        screens.addView(editor)
        screens.addView(home)
        setContentView(screens)
        onBackPressedDispatcher.addCallback(this, backToHome)
        showHome()

        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                player.seekTo(value.toLong())
                showRange()
                if (captions.isNotEmpty()) {
                    captions = emptyList()
                    toast("Trim changed. Please create captions again.")
                }
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        }
        startBar.setOnSeekBarChangeListener(listener)
        endBar.setOnSeekBarChangeListener(listener)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && !ready) {
                    ready = true
                    val length = player.duration.toInt()
                    startBar.max = length
                    endBar.max = length
                    startBar.progress = 0
                    endBar.progress = length
                    saveButton.isEnabled = !busy
                    showRange()
                }
            }
        })
        captionPreview.post(ticker)
    }

    private fun pickVideo() =
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))

    private fun rounded(vararg colors: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
        cornerRadius = dp(20).toFloat()
    }

    private fun label(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
    }

    // ऐप खुलते ही दिखने वाली स्क्रीन
    private fun buildHome() {
        home = ScrollView(this).apply {
            setBackgroundColor(0xFF15122B.toInt())
            fitsSystemWindows = true
            isFillViewport = true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        val brand = LinearLayout(this).apply { gravity = Gravity.CENTER }
        brand.addView(ImageView(this).apply { setImageResource(R.drawable.ic_mark) }, LinearLayout.LayoutParams(dp(72), dp(72)))
        brand.addView(label("ReelKaari", 30f))
        box.addView(brand)
        box.addView(label("Cut. Style. Share.", 14f, ACCENT))

        val create = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rounded(ACCENT, 0xFF7BF0C9.toInt())
            isClickable = true
            setOnClickListener { pickVideo() }
        }
        create.addView(label("＋", 48f, 0xFF15122B.toInt()))
        create.addView(label("New Video", 22f, 0xFF15122B.toInt()))
        box.addView(create, LinearLayout.LayoutParams(-1, dp(200)).apply { topMargin = dp(32) })

        box.addView(label("Trim  •  Music  •  Text  •  Filters  •  Captions", 13f, Color.LTGRAY).apply {
            setPadding(0, dp(16), 0, dp(32))
        })
        box.addView(label("My Videos", 18f).apply { gravity = Gravity.START })
        val scroll = HorizontalScrollView(this)
        recentRow = LinearLayout(this).apply { setPadding(0, dp(12), 0, 0) }
        scroll.addView(recentRow)
        box.addView(scroll)
        home.addView(box)
    }

    private fun showHome() {
        player.pause()
        editor.visibility = View.GONE
        home.visibility = View.VISIBLE
        backToHome.isEnabled = false
        loadRecent()
    }

    private fun showEditor() {
        home.visibility = View.GONE
        editor.visibility = View.VISIBLE
        backToHome.isEnabled = true
    }

    // इस ऐप से सेव किए हुए वीडियो
    private fun loadRecent() {
        thread {
            val videos = mutableListOf<Pair<Uri, Bitmap?>>()
            try {
                contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Video.Media._ID),
                    "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
                    arrayOf("Movies/ReelKaari%"),
                    "${MediaStore.Video.Media.DATE_ADDED} DESC"
                )?.use { cursor ->
                    while (videos.size < 10 && cursor.moveToNext()) {
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0))
                        val image = try {
                            contentResolver.loadThumbnail(uri, Size(240, 320), null)
                        } catch (e: Exception) {
                            null
                        }
                        videos.add(uri to image)
                    }
                }
            } catch (e: Exception) {
                // सूची न मिले तो होम स्क्रीन खाली सूची के साथ दिखे
            }
            runOnUiThread { showRecent(videos) }
        }
    }

    private fun showRecent(videos: List<Pair<Uri, Bitmap?>>) {
        recentRow.removeAllViews()
        if (videos.isEmpty()) {
            recentRow.addView(label("Your saved videos will appear here", 14f, Color.GRAY))
        }
        for ((uri, image) in videos) {
            val view = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = rounded(0xFF2F2A55.toInt(), 0xFF2F2A55.toInt())
                clipToOutline = true
                setImageBitmap(image)
                setOnClickListener {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, "video/mp4")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } catch (e: Exception) {
                        toast("No video player found")
                    }
                }
            }
            recentRow.addView(view, LinearLayout.LayoutParams(dp(110), dp(150)).apply { marginEnd = dp(10) })
        }
    }

    private fun buildPanels() {
        audioPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        musicButton = button("Add Music") { musicPicker.launch("audio/*") }
        audioPanel.addView(musicButton)
        audioPanel.addView(button("Remove Music") {
            musicUri = null
            musicButton.text = "Add Music"
        })
        muteBox = CheckBox(this).apply {
            text = "Mute original sound"
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, checked -> player.volume = if (checked) 0f else 1f }
        }
        audioPanel.addView(muteBox)

        textPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textInput = EditText(this).apply {
            hint = "Text on video"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            maxLines = 2
            doAfterTextChanged {
                textPreview.text = it.toString()
                textPreview.visibility = if (it.isNullOrBlank()) View.GONE else View.VISIBLE
            }
        }
        textPanel.addView(textInput)

        filterPanel = HorizontalScrollView(this)
        filterRow = LinearLayout(this)
        filterPanel.addView(filterRow)
        showThumbnails(null)

        captionPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        captionPanel.addView(button("Auto Caption: English speech") { makeCaptions(false) })
        captionPanel.addView(button("Auto Caption: Hindi speech → Hinglish") { makeCaptions(true) })
        val row = LinearLayout(this)
        row.addView(button("Edit") { editCaptions() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(button("Remove") { captions = emptyList() }, LinearLayout.LayoutParams(0, -2, 1f))
        captionPanel.addView(row)
    }

    private fun show(panel: View) {
        val open = panel.visibility != View.VISIBLE
        listOf(audioPanel, textPanel, filterPanel, captionPanel).forEach { it.visibility = View.GONE }
        if (open) panel.visibility = View.VISIBLE
    }

    // हर फ़िल्टर का छोटा नमूना, चुने हुए वीडियो की तस्वीर पर
    private fun showThumbnails(frame: Bitmap?) {
        filterRow.removeAllViews()
        FILTERS.forEachIndexed { index, f ->
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(6), dp(4), dp(6))
            }
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                if (frame != null) setImageBitmap(frame) else setImageDrawable(
                    android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        intArrayOf(0xFFE57373.toInt(), 0xFF81C784.toInt(), 0xFF64B5F6.toInt())
                    )
                )
                colorFilter = ColorMatrixColorFilter(f.matrix)
            }
            box.addView(image, LinearLayout.LayoutParams(dp(60), dp(60)))
            box.addView(TextView(this).apply {
                text = f.name
                textSize = 12f
                setTextColor(if (index == filter) ACCENT else Color.WHITE)
            })
            box.setOnClickListener {
                filter = index
                applyPreviewFilter()
                showThumbnails(frame)
            }
            filterRow.addView(box)
        }
    }

    private fun applyPreviewFilter() {
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(FILTERS[filter].matrix) }
        playerView.videoSurfaceView?.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
    }

    private fun load(uri: Uri) {
        videoUri = uri
        captions = emptyList()
        ready = false
        saveButton.isEnabled = false
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        thread {
            val frame = try {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(this, uri)
                    retriever.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 200, 200)
                } finally {
                    retriever.release()
                }
            } catch (e: Exception) {
                null
            }
            runOnUiThread { if (videoUri == uri) showThumbnails(frame) }
        }
    }

    private fun showRange() {
        info.text = "%.1f to %.1f sec".format(startBar.progress / 1000f, endBar.progress / 1000f)
    }

    private fun setBusy(value: Boolean, message: String) {
        busy = value
        saveButton.isEnabled = !value && ready
        info.text = message
    }

    private fun makeCaptions(hindi: Boolean) {
        val uri = videoUri
        if (uri == null || !ready || busy) {
            toast("Select a video first, or wait")
            return
        }
        val start = startBar.progress.toLong()
        val end = endBar.progress.toLong()
        player.pause()
        setBusy(true, "Listening... please keep the app open")
        thread {
            var error: String? = null
            val result = try {
                Captions.generate(this, uri, start, end, hindi)
            } catch (e: Throwable) {
                error = e.message
                emptyList()
            }
            runOnUiThread {
                if (videoUri != uri || startBar.progress.toLong() != start || endBar.progress.toLong() != end) {
                    setBusy(false, "Video or trim changed. Create captions again.")
                } else {
                    captions = result
                    captionStart = start
                    val message = when {
                        error != null -> "Caption failed: $error"
                        result.isEmpty() -> "No speech found"
                        else -> "${result.size} captions ready. Tap Edit to fix mistakes."
                    }
                    setBusy(false, message)
                    player.seekTo(start)
                }
            }
        }
    }

    private fun editCaptions() {
        if (captions.isEmpty()) {
            toast("Create captions first")
            return
        }
        val box = EditText(this).apply { setText(captions.joinToString("\n") { it.text }) }
        AlertDialog.Builder(this)
            .setTitle("Edit captions (one per line)")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val lines = box.text.toString().split("\n")
                captions.forEachIndexed { i, c -> c.text = lines.getOrElse(i) { "" }.trim() }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun export() {
        val uri = videoUri ?: return
        val start = startBar.progress.toLong()
        val end = endBar.progress.toLong()
        if (end - start < 500) {
            toast("End must be after Start")
            return
        }
        player.pause()
        setBusy(true, "Saving...")

        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(start)
            .setEndPositionMs(end)
            .build()
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()
        val temp = File(cacheDir, "export.mp4")
        temp.delete()

        val effects = FILTERS[filter].effects.toMutableList<Effect>()
        val overlays = mutableListOf<TextureOverlay>()
        val text = textInput.text.toString().trim()
        val size = player.videoSize
        val textSize = (minOf(size.width, size.height) / 18).coerceAtLeast(24)
        if (text.isNotEmpty()) {
            val title = styled(wrap(text), textSize)
            overlays.add(TextOverlay.createStaticTextOverlay(title))
        }
        if (captions.isNotEmpty()) overlays.add(captionOverlay(captions.map { it.copy() }, textSize))
        if (overlays.isNotEmpty()) effects.add(OverlayEffect(ImmutableList.copyOf(overlays)))

        val edited = EditedMediaItem.Builder(item)
            .setRemoveAudio(muteBox.isChecked)
            .setEffects(Effects(emptyList(), effects))
            .build()

        transformer = Transformer.Builder(this)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) {
                    saveToGallery(temp)
                }
                override fun onError(composition: Composition, result: ExportResult, e: ExportException) {
                    finishExport("Error: ${e.errorCodeName}")
                }
            })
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

    private fun styled(text: String, size: Int): SpannableString {
        val result = SpannableString(text)
        listOf(
            AbsoluteSizeSpan(size),
            ForegroundColorSpan(Color.WHITE),
            BackgroundColorSpan(Color.argb(160, 0, 0, 0))
        ).forEach { result.setSpan(it, 0, result.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        return result
    }

    private fun captionOverlay(list: List<Caption>, size: Int): TextureOverlay {
        val texts = list.map { if (it.text.isBlank()) null else styled(wrap(it.text), size) }
        val empty = SpannableString(" ")
        val settings = OverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.65f).build()
        return object : TextOverlay() {
            private var first = -1L
            override fun getText(presentationTimeUs: Long): SpannableString {
                if (first < 0) first = presentationTimeUs
                val time = (presentationTimeUs - first) / 1000
                val index = list.indexOfFirst { time >= it.startMs && time <= it.endMs }
                return texts.getOrNull(index) ?: empty
            }
            override fun getOverlaySettings(presentationTimeUs: Long) = settings
        }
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
                    put(MediaStore.Video.Media.DISPLAY_NAME, "ReelKaari_${System.currentTimeMillis()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ReelKaari")
                }
                val target = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
                contentResolver.openOutputStream(target)!!.use { out ->
                    temp.inputStream().use { it.copyTo(out) }
                }
                "Saved to Gallery"
            } catch (e: Exception) {
                "Save failed: ${e.message}"
            }
            runOnUiThread { finishExport(message) }
        }
    }

    private fun finishExport(message: String) {
        transformer = null
        setBusy(false, message)
        toast(message)
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onStop() {
        super.onStop()
        player.pause()
    }

    override fun onDestroy() {
        captionPreview.removeCallbacks(ticker)
        transformer?.cancel()
        player.release()
        super.onDestroy()
    }
}
