package com.asistvoz.app.data

import org.json.JSONArray

/** Límites para que la gramática de Vosk no crezca sin control. */
internal const val MAX_GRAMMAR_PHRASES = 400
internal const val MAX_ALIASES_PER_WORD = 12
internal const val MAX_VARIANTS_PER_PHRASE = 24

/**
 * Resumen visible de la gramática activa:
 * - [phraseCount]: frases totales incluidas en el JSON de Vosk (originales +
 *   variantes con alias, sin contar "[unk]").
 * - [aliasCount]: alias efectivos del diccionario de jerga (hasta 12 por
 *   palabra, igual que los que se usan al expandir la gramática).
 */
data class GrammarStats(
    val phraseCount: Int = 0,
    val aliasCount: Int = 0
)

/** Gramática JSON exacta que se pasa a Vosk junto con su resumen. */
data class GrammarPreview(
    val grammarJson: String = "",
    val stats: GrammarStats = GrammarStats()
)

/**
 * Normaliza el diccionario de jerga a un mapa palabra -> alias utilizables.
 * Los alias vacíos, duplicados o iguales a la propia palabra se descartan y
 * se aplica el límite [MAX_ALIASES_PER_WORD] por palabra.
 */
internal fun buildSlangAliasIndex(slangEntries: List<SlangEntry>): Map<String, List<String>> {
    val slangByWord = LinkedHashMap<String, List<String>>()
    for (entry in slangEntries) {
        val word = TextNormalizer.normalizePhrase(entry.word)
        if (word.isEmpty()) continue
        val aliases = entry.aliases
            .asSequence()
            .map { TextNormalizer.normalizePhrase(it) }
            .filter { it.isNotEmpty() && it != word }
            .distinct()
            .take(MAX_ALIASES_PER_WORD)
            .toList()
        if (aliases.isNotEmpty()) {
            slangByWord[word] = aliases
        }
    }
    return slangByWord
}

internal fun countSlangAliases(slangEntries: List<SlangEntry>): Int =
    buildSlangAliasIndex(slangEntries).values.sumOf { it.size }

/** Calcula el resumen de gramática a partir de los datos persistidos. */
internal fun grammarStatsFor(
    commands: List<VoiceCommand>,
    slangEntries: List<SlangEntry>
): GrammarStats = buildGrammarPreview(commands, slangEntries).stats

/**
 * Frases expandidas con alias que se generan para un comando concreto.
 * Sirve para mostrar «Alias activos: ...» en la tarjeta del comando.
 */
internal fun expandedAliasPhrases(
    command: VoiceCommand,
    slangEntries: List<SlangEntry>
): List<String> {
    if (slangEntries.isEmpty()) return emptyList()
    val originals = command.phrases
        .map { TextNormalizer.normalizePhrase(it) }
        .filter { it.isNotEmpty() }
        .toSet()
    val lookup = buildExpandedLookup(listOf(command), slangEntries)
    return lookup.keys.filter { it !in originals }
}

/**
 * Mapa frase expandida (con alias) -> texto visible de traducción, por
 * ejemplo: "llama al mas chueco" -> «"chueco" → ejecutó "llama al mas cueco"».
 */
internal fun buildAliasDescriptions(
    commands: List<VoiceCommand>,
    slangEntries: List<SlangEntry>
): Map<String, String> {
    val slangByWord = buildSlangAliasIndex(slangEntries)
    if (slangByWord.isEmpty()) return emptyMap()
    val lookup = buildExpandedLookup(commands, slangEntries)
    val descriptions = LinkedHashMap<String, String>()
    for ((phrase, command) in lookup) {
        if (command.phrases.any { TextNormalizer.normalizePhrase(it) == phrase }) continue
        val description = describeAliasUsage(phrase, command, slangByWord) ?: continue
        descriptions[phrase] = description
    }
    return descriptions
}

private fun describeAliasUsage(
    recognized: String,
    command: VoiceCommand,
    slangByWord: Map<String, List<String>>
): String? {
    val recognizedTokens = recognized.split(' ')
    for (rawPhrase in command.phrases) {
        val original = TextNormalizer.normalizePhrase(rawPhrase)
        if (original.isEmpty() || original == recognized) continue
        val tokens = original.split(' ').toMutableList()
        if (tokens.size != recognizedTokens.size) continue
        val usedAliases = mutableListOf<String>()
        var attempts = 0

        fun search(index: Int): Boolean {
            if (++attempts > 2000) return false
            if (index == tokens.size) {
                return usedAliases.isNotEmpty() &&
                    tokens.joinToString(" ") == recognized
            }
            val originalToken = tokens[index]
            val aliases = slangByWord[originalToken]
            if (aliases != null) {
                for (alias in aliases) {
                    val previous = tokens[index]
                    tokens[index] = alias
                    usedAliases.add(alias)
                    if (search(index + 1)) return true
                    usedAliases.removeAt(usedAliases.lastIndex)
                    tokens[index] = previous
                }
                // También puede que otra palabra de la frase sea la que cambió.
                val previous = tokens[index]
                tokens[index] = originalToken
                if (search(index + 1)) return true
                tokens[index] = previous
                return false
            }
            return search(index + 1)
        }

        if (search(0)) {
            return "\"${usedAliases.joinToString(", ")}\" → ejecutó \"$original\""
        }
    }
    return null
}

/** Construye el JSON exacto de gramática y su resumen desde los datos guardados. */
internal fun buildGrammarPreview(
    commands: List<VoiceCommand>,
    slangEntries: List<SlangEntry>
): GrammarPreview {
    val lookup = buildExpandedLookup(commands, slangEntries)
    return GrammarPreview(
        grammarJson = buildGrammarFromLookup(lookup),
        stats = GrammarStats(
            phraseCount = lookup.size,
            aliasCount = countSlangAliases(slangEntries)
        )
    )
}

/**
 * Construye el mapa frase normalizada -> comando incluyendo las variantes
 * generadas con el diccionario de jerga.
 *
 * Para cada frase de cada comando, si alguno de sus tokens coincide con
 * `SlangEntry.word`, se generan todas las combinaciones sustituyendo ese token
 * por cada alias (producto cartesiano si hay varias palabras de jerga en la
 * misma frase). Todas las variantes apuntan al comando original.
 *
 * Ejemplo: comando "apagate xuxa" + jerga "xuxa" -> ["chucha", "sucha"]
 * produce las entradas "apagate chucha" y "apagate sucha" en el mapa, que
 * también se incluyen en el JSON de gramática de Vosk.
 *
 * Las frases originales siempre se incluyen primero. Las variantes se limitan
 * a [MAX_VARIANTS_PER_PHRASE] por frase, [MAX_ALIASES_PER_WORD] alias por
 * palabra y [MAX_GRAMMAR_PHRASES] entradas totales en la gramática.
 */
internal fun buildExpandedLookup(
    commands: List<VoiceCommand>,
    slangEntries: List<SlangEntry>
): Map<String, VoiceCommand> {
    val lookup = LinkedHashMap<String, VoiceCommand>()
    val slangByWord = buildSlangAliasIndex(slangEntries)

    // 1) Todas las frases originales, sin límite, para no perder comandos.
    for (command in commands) {
        for (phrase in command.phrases) {
            val normalized = TextNormalizer.normalizePhrase(phrase)
            if (normalized.isNotEmpty()) lookup.putIfAbsent(normalized, command)
        }
    }

    if (slangByWord.isEmpty()) return lookup

    // 2) Variantes con alias, respetando los límites.
    variants@ for (command in commands) {
        for (phrase in command.phrases) {
            if (lookup.size >= MAX_GRAMMAR_PHRASES) break@variants
            val normalized = TextNormalizer.normalizePhrase(phrase)
            if (normalized.isEmpty()) continue
            val tokens = normalized.split(' ')
            if (tokens.none { it in slangByWord }) continue

            for (variant in expandPhrase(tokens, slangByWord)) {
                if (variant == normalized) continue
                if (lookup.size >= MAX_GRAMMAR_PHRASES) break@variants
                lookup.putIfAbsent(variant, command)
            }
        }
    }

    return lookup
}

private fun expandPhrase(
    tokens: List<String>,
    slangByWord: Map<String, List<String>>
): List<String> {
    val optionsPerToken = tokens.map { token ->
        val aliases = slangByWord[token]
        if (aliases.isNullOrEmpty()) listOf(token) else (listOf(token) + aliases).distinct()
    }

    val results = LinkedHashSet<String>()

    fun backtrack(index: Int, current: MutableList<String>) {
        if (results.size >= MAX_VARIANTS_PER_PHRASE) return
        if (index == optionsPerToken.size) {
            val phrase = TextNormalizer.normalizePhrase(current.joinToString(" "))
            if (phrase.isNotEmpty()) results.add(phrase)
            return
        }
        for (option in optionsPerToken[index]) {
            if (results.size >= MAX_VARIANTS_PER_PHRASE) return
            current.add(option)
            backtrack(index + 1, current)
            current.removeAt(current.lastIndex)
        }
    }

    backtrack(0, mutableListOf())
    return results.toList()
}

/**
 * Gramática JSON de Vosk: todas las frases del mapa (originales + alias) y
 * el token "[unk]" al final. Cada frase se normaliza de nuevo por seguridad
 * (minúsculas, sin tildes ni puntuación, espacios simples).
 */
internal fun buildGrammarFromLookup(lookup: Map<String, VoiceCommand>): String {
    val phrases = LinkedHashSet<String>()
    for (key in lookup.keys) {
        val normalized = TextNormalizer.normalizePhrase(key)
        if (normalized.isNotEmpty()) phrases.add(normalized)
    }
    phrases.add("[unk]")
    return JSONArray(phrases.toList()).toString()
}
