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
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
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

    private val images = mutableListOf<Uri>()
    private fun card(fill: Int, stroke: Int = fill) = GradientDrawable().apply { setColor(fill); cornerRadius = 36f; setStroke(3, stroke) }
    private fun style(b: Button, primary: Boolean = false) {
        b.isAllCaps = false; b.stateListAnimator = null
        b.background = if (primary) card(gold) else card(Color.rgb(22, 33, 62), Color.rgb(70, 66, 58))
        b.setTextColor(if (primary) Color.rgb(11, 18, 36) else cream)
    }
    private fun gap() = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 10, 0, 10) }

    private fun home() {
        page("VYRAL AI")
        label("AI Video Creator Studio", 14f)
        label("Channel: " + (current()?.optString("name") ?: "none selected") + "\nProjects: " + store.list("projects").size, 18f)
        style(button("＋ Create new video") { images.clear(); editor(null) }, true)
        button("My channels") { channels() }
        button("My projects") { projects() }
        button("Voice studio") { voices() }
        button("AI settings") { settings() }
        style(button("💬 AI assistant") { chat() }, true)
    }

    private fun settings() {
        page("AI settings")
        label(if (Gemini.key(this).isEmpty()) "No API key saved." else "API key saved on this phone.")
        label("Create a key at aistudio.google.com. Topics and scripts you generate are sent to Google.", 13f)
        val input = field("Paste Gemini API key")
        input.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        button("Save key") {
            val k = input.text.toString().trim()
            if (k.isEmpty()) toast("Paste a key first")
            else runCatching { Gemini.saveKey(this, k) }.onSuccess { settings() }.onFailure { toast("Could not save key") }
        }
        button("Remove key") { getSharedPreferences("secure", MODE_PRIVATE).edit().clear().apply(); settings() }
    }

    private fun ask(b: Button, prompt: String, done: (String) -> Unit) {
        val key = Gemini.key(this)
        if (key.isEmpty()) { toast("Add your API key in Home > AI settings"); return }
        val old = b.text
        b.isEnabled = false; b.text = "AI is working…"
        Thread {
            val result = runCatching { Gemini.text(key, prompt) }
            runOnUiThread {
                b.isEnabled = true; b.text = old
                result.onSuccess(done).onFailure { toast(it.message ?: "AI request failed") }
            }
        }.start()
    }

    private val history = mutableListOf<String>()
    private fun chat() {
        page("AI assistant")
        if (history.isEmpty()) label("Ask about scripts, titles, hashtags or ideas.")
        history.forEach { label(it) }
        val input = field("Type your message")
        lateinit var send: Button
        send = button("Send") {
            val q = input.text.toString().trim()
            if (q.isEmpty()) toast("Type a message")
            else {
                val ch = current()
                val prompt = "You are a YouTube creator assistant. Reply in the user's language, in plain text. Do not invent facts. " +
                    "Channel niche: ${ch?.optString("niche").orEmpty()}.\n" + history.takeLast(10).joinToString("\n") + "\nUser: $q"
                ask(send, prompt) { a ->
                    history.add("User: $q"); history.add("AI: $a")
                    if (input.isAttachedToWindow) chat()
                }
            }
        }
        button("Clear chat") { history.clear(); chat() }
    }

    private fun loadImage(u: Uri) = BitmapFactory.Options().let { o ->
        o.inJustDecodeBounds = true
        contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) }
        o.inSampleSize = (maxOf(o.outWidth, o.outHeight) / 1600).coerceAtLeast(1)
        o.inJustDecodeBounds = false
        contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o)!! }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        pending = b?.getString("pending")?.let { File(it) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(11, 18, 36)); fitsSystemWindows = true }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = LinearLayout(this)
        listOf("Home" to ::home, "Channels" to ::channels, "Create" to { images.clear(); editor(null) }, "Voice" to ::voices, "Projects" to ::projects).forEach { (n, go) ->
            nav.addView(Button(this).apply { text = n; textSize = 11f; style(this); setOnClickListener { go() } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
        home()
    }

    override fun onSaveInstanceState(b: Bundle) { super.onSaveInstanceState(b); b.putString("pending", pending?.path) }
    override fun onStop() { super.onStop(); stopRecording(); player?.release(); player = null }

    private fun page(title: String) { body.removeAllViews(); label(title, 24f, gold) }
    private fun label(t: String, size: Float = 16f, color: Int = cream) =
        body.addView(TextView(this).apply { text = t; textSize = size; setTextColor(color); setPadding(8, 14, 8, 14) })
    private fun button(t: String, go: () -> Unit) =
        Button(this).also { it.text = t; style(it); it.setOnClickListener { go() }; body.addView(it, gap()) }
    private fun field(hintText: String, value: String = "") = EditText(this).also {
        it.hint = hintText; it.setText(value); it.setTextColor(cream); it.setHintTextColor(Color.GRAY); it.background = card(Color.rgb(22, 33, 62)); it.setPadding(32, 28, 32, 28); body.addView(it, gap())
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
        label("Write a topic, or leave it empty and ask for ideas.", 13f, gold)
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
        fun channelInfo() = "Channel niche: ${ch?.optString("niche").orEmpty()}. Audience: ${ch?.optString("audience").orEmpty()}. " +
            "Language: ${ch?.optString("language").orEmpty().ifBlank { "English" }}. Style: ${ch?.optString("style").orEmpty()}. "
        lateinit var ideas: Button
        ideas = button("✨ AI topic ideas") {
            ask(ideas, channelInfo() + "Suggest 6 YouTube video topics. One per line, no numbering, no other text. Do not claim they are trending.") { out ->
                val list = out.lines().map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray()
                AlertDialog.Builder(this).setTitle("Pick a topic").setItems(list) { _, i -> topic.setText(list[i]) }.show()
            }
        }
        lateinit var write: Button
        write = button("✨ AI script") {
            if (topic.text.isBlank()) toast("Enter a topic")
            else {
                val length = if (vertical.isChecked) "a YouTube Short of about 100 words" else "a YouTube video of about 600 words"
                ask(write, channelInfo() + "Write the spoken narration for $length about: ${topic.text}. " +
                    "Strong hook first, call to action last. Use 4 to 8 short paragraphs separated by blank lines. " +
                    "Return only the words to be spoken: no headings, labels or markdown. Do not invent facts or numbers.") { script.setText(it) }
            }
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
        button("Add background images (" + images.size + " selected)") {
            open(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 4)
        }
        val narrate = Switch(this).apply { text = "Voiceover (AI voice when API key is saved)"; setTextColor(cream); isChecked = true }
        body.addView(narrate)
        lateinit var export: Button
        export = button("Export video (MP4)") {
            val text = script.text.toString()
            if (text.isBlank()) { toast("Write a script first"); return@button }
            export.isEnabled = false; export.text = "Rendering…"
            val v = vertical.isChecked
            val speak = narrate.isChecked
            val language = ch?.optString("language").orEmpty()
            val picked = images.toList()
            val file = File(cacheDir, "vyral_${System.currentTimeMillis()}.mp4")
            Thread {
                val result = runCatching { Renderer.render(applicationContext, text, v, picked.map { loadImage(it) }, speak, language, file) }
                runOnUiThread {
                    export.isEnabled = true; export.text = "Export video (MP4)"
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
        if (code == 4) {
            if (result != RESULT_OK || data == null) return
            val clip = data.clipData
            if (clip != null) for (i in 0 until clip.itemCount) images.add(clip.getItemAt(i).uri) else data.data?.let { images.add(it) }
            toast("${images.size} images added. They will appear in the exported video.")
            return
        }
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
