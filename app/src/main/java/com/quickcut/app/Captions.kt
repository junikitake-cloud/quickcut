package com.quickcut.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteOrder

data class Caption(val startMs: Long, val endMs: Long, var text: String)

object Captions {
    /** वीडियो के चुने हुए हिस्से की आवाज़ से कैप्शन (फ़ोन पर ही, बिना इंटरनेट) */
    fun generate(context: Context, uri: Uri, startMs: Long, endMs: Long, hindi: Boolean): List<Caption> {
        val model = Model(unpack(context, if (hindi) "model-hi" else "model-en").absolutePath)
        var recognizer: Recognizer? = null
        val words = mutableListOf<Caption>()

        fun collect(json: String) {
            val list = JSONObject(json).optJSONArray("result") ?: return
            for (i in 0 until list.length()) {
                val w = list.getJSONObject(i)
                val word = w.getString("word")
                words.add(Caption(
                    (w.getDouble("start") * 1000).toLong(),
                    (w.getDouble("end") * 1000).toLong(),
                    if (hindi) Roman.convert(word) else word
                ))
            }
        }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
            } ?: error("This video has no sound")
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        val time = extractor.sampleTime
                        if (size < 0 || time > endMs * 1000) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, time, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, 10_000)
                if (out < 0) continue
                if (info.size > 0 && info.presentationTimeUs >= startMs * 1000) {
                    val output = decoder.outputFormat
                    val channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val buffer = decoder.getOutputBuffer(out)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val pcm = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val mono = ShortArray(pcm.remaining() / channels)
                    for (i in mono.indices) {
                        var sum = 0
                        for (c in 0 until channels) sum += pcm.get()
                        mono[i] = (sum / channels).toShort()
                    }
                    val r = recognizer ?: Recognizer(model, rate.toFloat()).also {
                        it.setWords(true)
                        recognizer = it
                    }
                    if (r.acceptWaveForm(mono, mono.size)) collect(r.result)
                }
                decoder.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            recognizer?.let { collect(it.finalResult) }
        } finally {
            codec?.release()
            extractor.release()
            recognizer?.close()
            model.close()
        }
        return group(words)
    }

    // 4-4 शब्दों के कैप्शन; बीच में चुप्पी हो तो नया कैप्शन
    private fun group(words: List<Caption>): List<Caption> {
        val result = mutableListOf<Caption>()
        var count = 0
        for (w in words) {
            val last = result.lastOrNull()
            if (last != null && count < 4 && w.startMs - last.endMs < 700) {
                result[result.size - 1] = Caption(last.startMs, w.endMs, "${last.text} ${w.text}")
                count++
            } else {
                result.add(w)
                count = 1
            }
        }
        return result
    }

    private fun unpack(context: Context, name: String): File {
        val target = File(context.filesDir, name)
        val done = File(context.filesDir, "$name.done")
        if (!done.exists()) {
            target.deleteRecursively()
            copy(context, name, target)
            done.createNewFile()
        }
        return target
    }

    private fun copy(context: Context, path: String, target: File) {
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
        } else {
            target.mkdirs()
            children.forEach { copy(context, "$path/$it", File(target, it)) }
        }
    }
}
