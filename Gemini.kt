package com.vyral.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

object Gemini {
    private const val TEXT_MODEL = "gemini-3.8-flash"
    private const val VOICE_MODEL = "gemini-3.8-flash-lite-tts"

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("vyral", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("vyral", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun prefs(c: Context) = c.getSharedPreferences("secure", Context.MODE_PRIVATE)

    fun saveKey(c: Context, key: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val data = cipher.iv + cipher.doFinal(key.toByteArray())
        prefs(c).edit().putString("key", Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }

    fun key(c: Context): String = runCatching {
        val data = Base64.decode(prefs(c).getString("key", "")!!, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, data, 0, 12))
        String(cipher.doFinal(data, 12, data.size - 12))
    }.getOrDefault("")

    private fun call(key: String, model: String, body: JSONObject): JSONObject {
        for (attempt in 0..2) {
            val h = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpsURLConnection
            try {
                h.requestMethod = "POST"; h.doOutput = true; h.connectTimeout = 20_000; h.readTimeout = 180_000
                h.setRequestProperty("Content-Type", "application/json")
                h.setRequestProperty("x-goog-api-key", key)
                h.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = h.responseCode
                if (code == 429 && attempt < 2) { Thread.sleep(35_000); continue }
                val text = (if (code < 300) h.inputStream else h.errorStream)?.bufferedReader()?.readText().orEmpty()
                check(code < 300) {
                    "Gemini $code: " + (runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrNull() ?: "request failed")
                }
                return JSONObject(text)
            } finally { h.disconnect() }
        }
        error("Gemini limit reached, try later")
    }

    private fun request(prompt: String) = JSONObject().put("contents",
        JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))

    private fun parts(r: JSONObject) = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")

    fun text(key: String, prompt: String): String {
        val p = parts(call(key, TEXT_MODEL, request(prompt)))
        return (0 until p.length()).joinToString("") { p.getJSONObject(it).optString("text") }.trim()
    }

    fun speech(key: String, text: String): ByteArray {
        val config = JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("voice", "Kore")))
        val p = parts(call(key, VOICE_MODEL, request(text).put("generationConfig", config)))
        return Base64.decode(p.getJSONObject(0).getJSONObject("inlineData").getString("data"), Base64.DEFAULT)
    }
}
