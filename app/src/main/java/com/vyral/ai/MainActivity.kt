package com.vyral.ai

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.*
import android.net.Uri
import android.os.Bundle
import android.widget.*
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var body: LinearLayout
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var pending: File? = null
    private val cream = Color.rgb(245, 238, 220)
    private val gold = Color.rgb(198, 166, 98)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        pending = b?.getString("pending")?.let { File(it) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(11, 18, 36)); fitsSystemWindows = true }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = LinearLayout(this)
        listOf("Channels" to ::channels, "Create" to { editor(null) }, "Voice" to ::voices, "Projects" to ::projects).forEach { (n, go) ->
            nav.addView(Button(this).apply { text = n; isAllCaps = false; setOnClickListener { go() } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
        channels()
    }

    override fun onSaveInstanceState(b: Bundle) { super.onSaveInstanceState(b); b.putString("pending", pending?.path) }
    override fun onStop() { super.onStop(); stopRecording(); player?.release(); player = null }

    private fun page(title: String) { body.removeAllViews(); label(title, 24f, gold) }
    private fun label(t: String, size: Float = 16f, color: Int = cream) =
        body.addView(TextView(this).apply { text = t; textSize = size; setTextColor(color); setPadding(0, 12, 0, 12) })
    private fun button(t: String, go: () -> Unit) =
        Button(this).also { it.text = t; it.isAllCaps = false; it.setOnClickListener { go() }; body.addView(it) }
    private fun field(hintText: String, value: String = "") = EditText(this).also {
        it.hint = hintText; it.setText(value); it.setTextColor(cream); it.setHintTextColor(Color.GRAY); body.addView(it)
    }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
    private fun confirm(t: String, yes: () -> Unit) {
        AlertDialog.Builder(this).setMessage(t).setPositiveButton("Delete") { _, _ -> yes() }.setNegativeButton("Cancel", null).show()
    }
    private fun current() = store.list("channels").find { it.optString("id") == store.channel }

    private fun channels() {
        page("VYRAL AI · Channels")
        label("Active: " + (current()?.optString("name") ?: "none"))
        button("Add channel") { channelForm(null) }
        val all = store.list("channels")
        if (all.isEmpty()) label("No channels yet.")
        all.forEach { c ->
            label(c.optString("name") + " · " + c.optString("niche"), 18f)
            button("Use") { store.channel = c.optString("id"); channels() }
            button("Edit") { channelForm(c) }
            button("Delete") { confirm("Delete this channel?") { store.save("channels", all.filter { it !== c }); channels() } }
        }
    }

    private fun channelForm(old: JSONObject?) {
        page(if (old == null) "New channel" else "Edit channel")
        val keys = listOf("name", "niche", "audience", "language", "style", "branding")
        val inputs = keys.map { field(it.replaceFirstChar(Char::uppercase), old?.optString(it) ?: "") }
        val vertical = Switch(this).apply { text = "Shorts (9:16)"; setTextColor(cream); isChecked = old?.optBoolean("vertical", true) ?: true }
        body.addView(vertical)
        button("Save") {
            if (inputs[0].text.isBlank()) { toast("Name is required"); return@button }
            val c = JSONObject().put("id", old?.optString("id") ?: System.currentTimeMillis().toString()).put("vertical", vertical.isChecked)
            keys.forEachIndexed { i, k -> c.put(k, inputs[i].text.toString().trim()) }
            val all = store.list("channels").filter { it.optString("id") != c.getString("id") } + c
            store.save("channels", all); store.channel = c.getString("id"); channels()
        }
    }

    private fun editor(project: JSONObject?) {
        page("Script Studio")
        val ch = current()
        val id = project?.optString("id") ?: System.currentTimeMillis().toString()
        val topic = field("Topic", project?.optString("topic") ?: "")
        label("Offline template (AI generation: pending integration)", 13f, gold)
        val script = field("Script: one scene per paragraph", project?.optString("script") ?: "")
        val vertical = Switch(this).apply { text = "Shorts (9:16)"; setTextColor(cream); isChecked = project?.optBoolean("vertical") ?: ch?.optBoolean("vertical", true) ?: true }
        body.addView(vertical)
        fun template(long: Boolean) {
            val t = topic.text.toString().trim()
            if (t.isEmpty()) { toast("Enter a topic"); return }
            val who = ch?.optString("audience").orEmpty().ifBlank { "everyone" }
            val points = (1..if (long) 6 else 3).joinToString("\n\n") { "Point $it: [add a verified fact about $t]" }
            val make = { script.setText("Stop scrolling: $t, explained for $who.\n\nHere is what you need to know.\n\n$points\n\nFollow for more.") }
            if (script.text.isBlank()) make() else AlertDialog.Builder(this).setMessage("Replace current script?")
                .setPositiveButton("Replace") { _, _ -> make() }.setNegativeButton("Cancel", null).show()
        }
        button("Short template") { template(false) }
        button("Long template") { template(true) }
        button("Research on Google Trends") {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("https://trends.google.com/trends/explore?q=" + Uri.encode(topic.text.toString()))))
        }
        button("Save project") {
            if (topic.text.isBlank()) { toast("Enter a topic"); return@button }
            val p = JSONObject().put("id", id).put("topic", topic.text.toString()).put("script", script.text.toString())
                .put("vertical", vertical.isChecked).put("channel", project?.optString("channel") ?: store.channel)
            store.save("projects", store.list("projects").filter { it.optString("id") != id } + p); toast("Saved")
        }
        button("Share script text") {
            open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, script.text.toString()), "Share"))
        }
        lateinit var export: Button
        export = button("Export MP4 (captions, silent)") {
            val text = script.text.toString()
            if (text.isBlank()) { toast("Write a script first"); return@button }
            export.isEnabled = false; export.text = "Rendering…"
            val v = vertical.isChecked
            val file = File(cacheDir, "vyral_${System.currentTimeMillis()}.mp4")
            Thread {
                val result = runCatching { Renderer.render(text, v, file) }
                runOnUiThread {
                    export.isEnabled = true; export.text = "Export MP4 (captions, silent)"
                    result.onSuccess {
                        pending = file
                        open(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/mp4").putExtra(Intent.EXTRA_TITLE, file.name), 2)
                    }.onFailure { toast("Render failed: ${it.message}") }
                }
            }.start()
        }
    }

    private fun open(i: Intent, code: Int = 0) {
        runCatching { if (code == 0) startActivity(i) else startActivityForResult(i, code) }.onFailure { toast("No app can handle this") }
    }

    private fun projects() {
        page("Projects")
        val all = store.list("projects")
        val mine = all.filter { it.optString("channel") == store.channel }
        if (mine.isEmpty()) label("No projects for this channel.")
        mine.forEach { p ->
            label(p.optString("topic"), 18f)
            button("Open") { editor(p) }
            button("Duplicate") {
                val copy = JSONObject(p.toString()).put("id", System.currentTimeMillis().toString()).put("topic", p.optString("topic") + " (copy)")
                store.save("projects", all + copy); projects()
            }
            button("Delete") { confirm("Delete this project?") { store.save("projects", all.filter { it !== p }); projects() } }
        }
    }

    private fun voiceDir() = File(filesDir, "voices/" + store.channel.ifBlank { "general" }).apply { mkdirs() }
    private fun newSample() = File(voiceDir(), "sample_${System.currentTimeMillis()}.m4a")

    private fun voices() {
        page("Voice Studio")
        label("Record only voices you have consent to use. Voice cloning and TTS: pending.", 13f)
        button(if (recorder == null) "Record" else "Stop recording") { if (recorder == null) record() else stopRecording(); voices() }
        button("Import audio") { open(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), 1) }
        voiceDir().listFiles()?.sorted()?.forEach { f ->
            label(f.name)
            button("Play") {
                player?.release(); player = null
                runCatching { player = MediaPlayer().apply { setDataSource(f.path); prepare(); start() } }.onFailure { toast("Cannot play file") }
            }
            button("Delete") { confirm("Delete this sample?") { f.delete(); voices() } }
        }
    }

    @Suppress("DEPRECATION")
    private fun record() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 3); return
        }
        val r = MediaRecorder()
        runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setOutputFile(newSample().path)
            r.prepare(); r.start(); recorder = r
        }.onFailure { r.release(); toast("Recording failed") }
    }

    private fun stopRecording() {
        recorder?.let { r -> runCatching { r.stop() }; r.release() }
        recorder = null
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) toast("Permission granted, tap Record")
        else toast("Microphone permission denied")
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (result != RESULT_OK || uri == null) return
        runCatching {
            if (code == 1) {
                contentResolver.openInputStream(uri)!!.use { i -> newSample().outputStream().use { i.copyTo(it) } }
                voices()
            } else {
                contentResolver.openOutputStream(uri)!!.use { o -> pending!!.inputStream().use { it.copyTo(o) } }
                toast("Video exported")
            }
        }.onFailure { toast("File error: ${it.message}") }
    }
}
