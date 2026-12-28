package com.asistvoz.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Plantilla acústica normalizada de la palabra clave + vector spk de la toma. */
data class KeywordTemplate(
    val frames: List<FloatArray>,
    val spkVector: FloatArray?
)

/**
 * Persistencia de las 3 plantillas acústicas de la palabra clave ("Jarvis").
 * Sustituye a los alias de texto: la detección en reposo se hace por audio
 * (MFCC + DTW) y no por cómo Vosk transcriba la palabra.
 */
object KeywordTemplateRepository {

    private const val PREFS_NAME = "asistvoz_keyword_templates"
    private const val KEY_TEMPLATES = "templates_v1"

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasTemplates(context: Context): Boolean {
        val raw = prefs(context).getString(KEY_TEMPLATES, null)
        return !raw.isNullOrBlank()
    }

    fun loadTemplates(context: Context): List<KeywordTemplate> {
        val raw = prefs(context).getString(KEY_TEMPLATES, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val templates = ArrayList<KeywordTemplate>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val framesArray = obj.optJSONArray("frames") ?: continue
            val frames = ArrayList<FloatArray>()
            for (f in 0 until framesArray.length()) {
                val frameArray = framesArray.optJSONArray(f) ?: continue
                if (frameArray.length() == 0) continue
                val frame = FloatArray(frameArray.length())
                var valid = true
                for (c in 0 until frameArray.length()) {
                    val value = frameArray.optDouble(c, Double.NaN)
                    if (value.isNaN() || value.isInfinite()) {
                        valid = false
                        break
                    }
                    frame[c] = value.toFloat()
                }
                if (valid) frames.add(frame)
            }
            if (frames.isEmpty()) continue
            val spkArray = obj.optJSONArray("spk")
            val spkVector = if (spkArray != null && spkArray.length() > 0) {
                val spk = FloatArray(spkArray.length())
                var valid = true
                for (c in 0 until spkArray.length()) {
                    val value = spkArray.optDouble(c, Double.NaN)
                    if (value.isNaN() || value.isInfinite()) {
                        valid = false
                        break
                    }
                    spk[c] = value.toFloat()
                }
                spk.takeIf { valid }
            } else {
                null
            }
            templates.add(KeywordTemplate(frames = frames, spkVector = spkVector))
        }
        return templates
    }

    fun templateCount(context: Context): Int = loadTemplates(context).size

    fun saveTemplates(context: Context, templates: List<KeywordTemplate>): Boolean {
        val validTemplates = templates.filter { it.frames.isNotEmpty() }
        if (validTemplates.isEmpty()) return false
        val array = JSONArray()
        for (template in validTemplates) {
            val obj = JSONObject()
            val framesArray = JSONArray()
            for (frame in template.frames) {
                val frameArray = JSONArray()
                for (value in frame) frameArray.put(value.toDouble())
                framesArray.put(frameArray)
            }
            obj.put("frames", framesArray)
            val spk = template.spkVector
            if (spk != null && spk.isNotEmpty()) {
                val spkArray = JSONArray()
                for (value in spk) spkArray.put(value.toDouble())
                obj.put("spk", spkArray)
            }
            array.put(obj)
        }
        prefs(context).edit().putString(KEY_TEMPLATES, array.toString()).apply()
        return true
    }

    fun clearTemplates(context: Context) {
        prefs(context).edit().remove(KEY_TEMPLATES).apply()
    }
}
