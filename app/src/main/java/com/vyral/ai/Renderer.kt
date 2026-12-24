package com.vyral.ai

import android.graphics.*
import android.media.*
import android.text.*
import java.io.File

/** Renders each script paragraph as a captioned scene into a silent H.264 MP4. */
object Renderer {
    private const val FPS = 10

    fun render(script: String, vertical: Boolean, out: File) {
        val w = if (vertical) 720 else 1280
        val h = if (vertical) 1280 else 720
        val scenes = script.split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
        require(scenes.isNotEmpty()) { "Script is empty" }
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
            var written = 0L
            val info = MediaCodec.BufferInfo()
            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val i = codec.dequeueOutputBuffer(info, 10_000)
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.outputFormat); mux.start()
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
            for (text in scenes) {
                val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, w - 120)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
                val frames = (text.split(Regex("\\s+")).size / 2.5f).coerceAtLeast(2f).times(FPS).toInt()
                for (f in 0 until frames) {
                    val c = surface.lockHardwareCanvas()
                    c.drawColor(Color.rgb(11, 18, 36))
                    val zoom = 1f + 0.06f * f / frames
                    c.scale(zoom, zoom, w / 2f, h / 2f)
                    c.translate(60f, ((h - layout.height) / 2f).coerceAtLeast(40f))
                    layout.draw(c)
                    surface.unlockCanvasAndPost(c)
                    drain(false)
                    Thread.sleep(15)
                }
            }
            codec.signalEndOfInputStream()
            drain(true)
            mux.stop()
            surface.release()
        } finally {
            muxer?.release()
            codec.release()
        }
    }
}
