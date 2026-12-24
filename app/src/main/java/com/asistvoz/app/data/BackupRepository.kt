package com.asistvoz.app.data

import org.json.JSONArray
import org.json.JSONObject

enum class ImportMode {
    MERGE,
    REPLACE
}

data class BackupData(
    val version: Int,
    val commands: List<VoiceCommand>,
    val slangEntries: List<SlangEntry>
)

data class BackupSummary(
    val commandCount: Int,
    val slangCount: Int,
    val aliasCount: Int
)

/**
 * Respaldo JSON único con comandos (incluidas macros) y Diccionario de Jerga:
 * {
 *   "version": 1,
 *   "commands": [ ... VoiceCommand.toJson() ... ],
 *   "slangDictionary": [ ... SlangEntry.toJson() ... ]
 * }
 */
object BackupRepository {

    const val FORMAT_VERSION = 1
    const val DEFAULT_FILE_NAME = "asistvoz_backup.json"

    fun encode(
        commands: List<VoiceCommand>,
        slangEntries: List<SlangEntry>
    ): String {
        val commandsArray = JSONArray()
        commands.forEach { commandsArray.put(it.toJson()) }
        val slangArray = JSONArray()
        slangEntries.forEach { slangArray.put(it.toJson()) }
        return JSONObject()
            .put("version", FORMAT_VERSION)
            .put("commands", commandsArray)
            .put("slangDictionary", slangArray)
            .toString(2)
    }

    fun decode(raw: String): BackupData {
        if (raw.isBlank()) {
            throw IllegalArgumentException("El archivo está vacío.")
        }
        val root = JSONObject(raw)
        if (!root.has("commands") && !root.has("slangDictionary")) {
            throw IllegalArgumentException("El archivo no es un respaldo válido de AsistVoz.")
        }
        val version = root.optInt("version", FORMAT_VERSION)
        if (version < 1 || version > FORMAT_VERSION) {
            throw IllegalArgumentException("Versión de respaldo no compatible: $version.")
        }

        val commands = ArrayList<VoiceCommand>()
        val commandsArray = root.optJSONArray("commands") ?: JSONArray()
        for (i in 0 until commandsArray.length()) {
            val obj = commandsArray.optJSONObject(i) ?: continue
            VoiceCommand.fromJson(obj)?.let { commands.add(it) }
        }

        val slangEntries = ArrayList<SlangEntry>()
        val slangArray = root.optJSONArray("slangDictionary") ?: JSONArray()
        for (i in 0 until slangArray.length()) {
            val obj = slangArray.optJSONObject(i) ?: continue
            SlangEntry.fromJson(obj)?.let { slangEntries.add(it) }
        }

        return BackupData(
            version = version,
            commands = commands.distinctBy { it.id },
            slangEntries = slangEntries.distinctBy { it.id }
        )
    }

    fun summary(
        commands: List<VoiceCommand>,
        slangEntries: List<SlangEntry>
    ): BackupSummary = BackupSummary(
        commandCount = commands.size,
        slangCount = slangEntries.size,
        aliasCount = slangEntries.sumOf { it.aliases.size }
    )
}
