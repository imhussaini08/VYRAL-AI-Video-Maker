package com.vyral.ai

import android.content.Context
import android.graphics.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.media.*
import android.text.*
import java.io.File

/** Renders each script paragraph as a scene: image, timed captions and optional voiceover. */
object Renderer {
    private const val FPS = 10

    private class Speech(val rate: Int, val channels: Int, val pcm: ByteArray)
    private class Chunk(val data: ByteArray, val time: Long)

    private fun readWav(bytes: ByteArray): Speech {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var at = 12; var rate = 0; var ch = 1
        while (at + 8 <= b.limit()) {
            val id = String(b.array(), at, 4); val size = b.getInt(at + 4)
            if (id == "fmt ") {
                ch = b.getShort(at + 10).toInt(); rate = b.getInt(at + 12)
                check(b.getShort(at + 22).toInt() == 16) { "Unsupported voice format" }
            }
            if (id == "data") {
                val end = if (size <= 0 || size > b.limit() - at - 8) b.limit() else at + 8 + size
                return Speech(rate, ch, b.array().copyOfRange(at + 8, end))
            }
            at += 8 + size + (size and 1)
        }
        error("Voice file has no audio")
    }

    private fun speak(c: Context, scenes: List<String>, language: String): List<Speech> {
        val ready = CountDownLatch(1)
        var status = TextToSpeech.ERROR
        val tts = TextToSpeech(c) { status = it; ready.countDown() }
        try {
            check(ready.await(15, TimeUnit.SECONDS) && status == TextToSpeech.SUCCESS) { "Text to speech is not available" }
            val locale = when {
                language.contains("urdu", true) -> Locale("ur", "PK")
                language.contains("hindi", true) -> Locale("hi", "IN")
                else -> Locale("en", "IN")
            }
            check(tts.setLanguage(locale) >= 0) { "Install the $locale voice in phone settings" }
            return scenes.mapIndexed { i, text ->
                val done = CountDownLatch(1)
                var ok = false
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { ok = true; done.countDown() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { done.countDown() }
                })
                val f = File(c.cacheDir, "speech_$i.wav")
                tts.synthesizeToFile(text, null, f, "s$i")
                check(done.await(90, TimeUnit.SECONDS) && ok) { "Voiceover failed on scene ${i + 1}" }
                readWav(f.readBytes()).also { f.delete() }
            }
        } finally { tts.shutdown() }
    }

    private fun encodeAac(pcm: ByteArray, rate: Int, channels: Int): Pair<MediaFormat, List<Chunk>> {
        val format = MediaFormat.createAudioFormat("audio/mp4a-latm", rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000 * channels)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType("audio/mp4a-latm")
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val chunks = mutableListOf<Chunk>()
            val info = MediaCodec.BufferInfo()
            var sent = 0; var eos = false; var output: MediaFormat? = null
            var deadline = System.currentTimeMillis() + 10_000
            while (true) {
                check(System.currentTimeMillis() < deadline) { "Audio encoder timed out" }
                if (!eos) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = minOf(buf.capacity(), pcm.size - sent)
                        buf.put(pcm, sent, n)
                        eos = n == 0
                        codec.queueInputBuffer(i, 0, n, sent / (2L * channels) * 1_000_000 / rate,
                            if (eos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        sent += n
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) output = codec.outputFormat
                else if (o >= 0) {
                    deadline = System.currentTimeMillis() + 10_000
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val data = ByteArray(info.size)
                        codec.getOutputBuffer(o)!!.apply { position(info.offset); get(data) }
                        chunks.add(Chunk(data, info.presentationTimeUs))
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            return output!! to chunks
        } finally { codec.release() }
    }

    fun render(context: Context, script: String, vertical: Boolean, images: List<Bitmap>, narrate: Boolean, language: String, out: File) {
        val w = if (vertical) 720 else 1280
        val h = if (vertical) 1280 else 720
        val scenes = script.split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
        require(scenes.isNotEmpty()) { "Script is empty" }
        val key = Gemini.key(context)
        val speech = when {
            !narrate -> emptyList()
            key.isEmpty() -> speak(context, scenes, language)
            else -> runCatching { scenes.map {
                val audio = Gemini.speech(key, it)
                if (String(audio, 0, minOf(4, audio.size)) == "RIFF") readWav(audio) else Speech(24000, 1, audio)
            } }.getOrElse { speak(context, scenes, language) }
        }
        val pcm = ByteArrayOutputStream()
        val counts = scenes.mapIndexed { i, text ->
            val voice = speech.getOrNull(i)
            if (voice == null) (text.split(Regex("\\s+")).size / 2.5f).coerceAtLeast(2f).times(FPS).toInt()
            else {
                val frame = voice.rate / FPS * voice.channels * 2
                val n = (voice.pcm.size + frame - 1) / frame + 3
                pcm.write(voice.pcm); pcm.write(ByteArray(n * frame - voice.pcm.size)); n
            }
        }
        val audio = speech.firstOrNull()?.let { encodeAac(pcm.toByteArray(), it.rate, it.channels) }
        val format = MediaFormat.createVideoFormat("video/avc", w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 3_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType("video/avc")
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            var track = -1
            var audioTrack = -1
            var written = 0L
            val info = MediaCodec.BufferInfo()
            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val i = codec.dequeueOutputBuffer(info, 10_000)
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.outputFormat); audio?.let { audioTrack = mux.addTrack(it.first) }; mux.start()
                    } else if (i >= 0) {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0) {
                            info.presentationTimeUs = written++ * 1_000_000L / FPS
                            mux.writeSampleData(track, codec.getOutputBuffer(i)!!, info)
                        }
                        codec.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    } else if (!end) return
                    else check(++idle < 500) { "Encoder timed out" }
                }
            }
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(245, 238, 220); textSize = 44f }
            paint.textSize = 52f
            paint.setShadowLayer(8f, 0f, 3f, Color.BLACK)
            for ((n, text) in scenes.withIndex()) {
                val captions = text.split(Regex("\\s+")).chunked(6).map {
                    val line = it.joinToString(" ")
                    StaticLayout.Builder.obtain(line, 0, line.length, paint, w - 120).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
                }
                val frames = counts[n]
                val image = if (images.isEmpty()) null else images[n % images.size]
                for (f in 0 until frames) {
                    val c = surface.lockHardwareCanvas()
                    c.drawColor(Color.rgb(11, 18, 36))
                    if (image == null) {
                        val top = intArrayOf(Color.rgb(79, 55, 160), Color.rgb(20, 90, 120), Color.rgb(130, 60, 80))[n % 3]
                        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h * (1f + f.toFloat() / frames), top, Color.rgb(11, 18, 36), Shader.TileMode.CLAMP) })
                    }
                    if (image != null) {
                        val scale = maxOf(w.toFloat() / image.width, h.toFloat() / image.height) * (1f + 0.08f * f / frames)
                        val dw = image.width * scale; val dh = image.height * scale
                        c.drawBitmap(image, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                        c.drawColor(Color.argb(80, 0, 0, 0))
                    }
                    c.translate(60f, h * 0.62f)
                    captions[f * captions.size / frames].draw(c)
                    surface.unlockCanvasAndPost(c)
                    drain(false)
                    Thread.sleep(15)
                }
            }
            codec.signalEndOfInputStream()
            drain(true)
            audio?.second?.forEach {
                val i = MediaCodec.BufferInfo().apply { set(0, it.data.size, it.time, MediaCodec.BUFFER_FLAG_KEY_FRAME) }
                mux.writeSampleData(audioTrack, ByteBuffer.wrap(it.data), i)
            }
            mux.stop()
            surface.release()
        } finally {
            muxer?.release()
            codec.release()
        }
    }
}
