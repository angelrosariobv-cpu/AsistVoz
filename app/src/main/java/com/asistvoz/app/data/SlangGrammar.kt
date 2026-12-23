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
