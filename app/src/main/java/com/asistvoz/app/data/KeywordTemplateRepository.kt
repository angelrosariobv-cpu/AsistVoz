package com.asistvoz.app.data

import android.content.Context
import android.content.SharedPreferences
import com.asistvoz.app.audio.AudioKeywordMatcher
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
    private const val KEY_WAKE_DTW_THRESHOLD = "wake_dtw_threshold"
    private const val KEY_VOICE_KEY_ON_STAGE1 = "voice_key_on_stage1"

    const val DEFAULT_WAKE_DTW_THRESHOLD = AudioKeywordMatcher.DEFAULT_MATCH_THRESHOLD
    const val MIN_WAKE_DTW_THRESHOLD = 0.25f
    const val MAX_WAKE_DTW_THRESHOLD = 0.75f

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Umbral DTW en vivo para la Etapa 1 (0.25–0.75, por defecto 0.42). */
    fun wakeDtwThreshold(context: Context): Float = prefs(context)
        .getFloat(KEY_WAKE_DTW_THRESHOLD, DEFAULT_WAKE_DTW_THRESHOLD)
        .coerceIn(MIN_WAKE_DTW_THRESHOLD, MAX_WAKE_DTW_THRESHOLD)

    fun setWakeDtwThreshold(context: Context, value: Float): Float {
        val clamped = value.coerceIn(MIN_WAKE_DTW_THRESHOLD, MAX_WAKE_DTW_THRESHOLD)
        prefs(context).edit().putFloat(KEY_WAKE_DTW_THRESHOLD, clamped).apply()
        return clamped
    }

    /** Si true, la Llave de voz también filtra en Etapa 1 con umbral permisivo. */
    fun isVoiceKeyOnStage1(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VOICE_KEY_ON_STAGE1, false)

    fun setVoiceKeyOnStage1(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_VOICE_KEY_ON_STAGE1, enabled).apply()
        return enabled
    }

    /**
     * Registra un callback para detectar cambios en vivo de la configuración
     * de la Etapa 1 sin reiniciar la app ni regrabar las plantillas.
     */
    fun registerChangeListener(
        context: Context,
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        prefs(context).registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(
        context: Context,
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        prefs(context).unregisterOnSharedPreferenceChangeListener(listener)
    }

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
