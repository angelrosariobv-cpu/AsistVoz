package com.asistvoz.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistencia ligera con SharedPreferences + JSON (sin bases de datos ni kapt).
 * La primera vez que se abre la app se guardan los comandos de ejemplo.
 */
object CommandRepository {

    private const val PREFS_NAME = "asistvoz_commands"
    private const val KEY_COMMANDS = "commands_json"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_WAKE_LOCKSCREEN_SEEDED = "wake_lockscreen_seeded_v1"

    private val lock = Any()

    fun loadCommands(context: Context): List<VoiceCommand> = synchronized(lock) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
            val defaults = defaultCommands()
            prefs.edit()
                .putString(KEY_COMMANDS, serialize(defaults))
                .putBoolean(KEY_INITIALIZED, true)
                .putBoolean(KEY_WAKE_LOCKSCREEN_SEEDED, true)
                .commit()
            return defaults
        }
        val stored = parseCommands(prefs.getString(KEY_COMMANDS, null))
        if (prefs.getBoolean(KEY_WAKE_LOCKSCREEN_SEEDED, false)) return stored
        val alreadyPresent = stored.any { command ->
            command.action == ActionType.WAKE_AND_OPEN_LOCKSCREEN ||
                command.phrases.any { phrase ->
                    phrase == "despierta" || phrase == "pantalla" || phrase == "abrir pantalla"
                }
        }
        val updated = if (alreadyPresent) {
            stored
        } else {
            stored + wakeAndOpenLockscreenCommand()
        }
        prefs.edit()
            .putString(KEY_COMMANDS, serialize(updated))
            .putBoolean(KEY_WAKE_LOCKSCREEN_SEEDED, true)
            .commit()
        updated
    }

    fun saveCommands(
        context: Context,
        commands: List<VoiceCommand>,
        notifyService: Boolean = true
    ) {
        val appContext = context.applicationContext
        synchronized(lock) {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            // commit() garantiza que el servicio lea los datos frescos al
            // instante, aunque viva en otra instancia o proceso.
            prefs.edit()
                .putString(KEY_COMMANDS, serialize(commands))
                .putBoolean(KEY_INITIALIZED, true)
                .commit()
        }
        if (notifyService) {
            GrammarRevision.bump(appContext)
            // Recarga la gramática en caliente si el servicio está escuchando.
            com.asistvoz.app.audio.VoiceListenerService.notifyGrammarChanged(appContext)
        }
    }

    /**
     * Comandos de ejemplo del primer inicio.
     *
     * El modelo pequeño de español no contiene "proyectate" ni "apagate" como
     * palabras sueltas del vocabulario; Vosk ignora esas palabras si se usan
     * solas en la gramática. Por eso cada ejemplo incluye, además de la frase
     * principal pedida, variantes que sí existen en el vocabulario ("cel
     * proyecta", "cell proyecta", "apaga") para que funcionen al hablar.
     */
    fun defaultCommands(): List<VoiceCommand> = listOf(
        VoiceCommand(
            id = "6f1c1a2e-5b1e-4a0e-9d0a-000000000001",
            phrases = listOf(
                "cell proyectate",
                "cel proyectate",
                "cel proyecta",
                "cell proyecta"
            ),
            action = ActionType.LINTERNA_ON,
            value = ""
        ),
        VoiceCommand(
            id = "6f1c1a2e-5b1e-4a0e-9d0a-000000000002",
            phrases = listOf("apagate", "apaga"),
            action = ActionType.LINTERNA_OFF,
            value = ""
        ),
        wakeAndOpenLockscreenCommand()
    )

    private fun wakeAndOpenLockscreenCommand(): VoiceCommand = VoiceCommand(
        id = "6f1c1a2e-5b1e-4a0e-9d0a-000000000003",
        phrases = listOf("despierta", "pantalla", "abrir pantalla"),
        action = ActionType.WAKE_AND_OPEN_LOCKSCREEN,
        value = ""
    )

    private fun serialize(commands: List<VoiceCommand>): String {
        val array = JSONArray()
        commands.forEach { array.put(it.toJson()) }
        return array.toString()
    }

    private fun parseCommands(raw: String?): List<VoiceCommand> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    VoiceCommand.fromJson(obj)?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }
}
