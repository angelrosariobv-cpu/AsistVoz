package com.asistvoz.app.data

import org.json.JSONArray

/** Límites para que la gramática de Vosk no crezca sin control. */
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

    for (command in commands) {
        val originalPhrases = command.phrases
            .map { TextNormalizer.normalizePhrase(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        for (original in originalPhrases) {
            val tokens = original.split(' ')
            if (tokens.none { it in slangByWord }) continue
            for (variant in expandPhraseVariants(tokens, slangByWord)) {
                if (variant.usedAliases.isEmpty() || variant.phrase == original) continue
                if (variant.phrase in originalPhrases) continue
                // Solo describimos variantes que realmente apuntan a este comando
                // en el mapa final (las frases originales tienen prioridad).
                if (lookup[variant.phrase] != command) continue
                if (variant.phrase in descriptions) continue
                val aliases = variant.usedAliases.distinct().joinToString(", ")
                descriptions[variant.phrase] = "\"$aliases\" → ejecutó \"$original\""
            }
        }
    }
    return descriptions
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
 * Las frases originales siempre se incluyen primero y TODAS las variantes
 * generadas se conservan: no existe un tope global de frases que pueda dejar
 * fuera el alias de un comando (por ejemplo «cueco → chueco»). No hay tope
 * global de frases: el mapa de búsqueda y la gramática de Vosk son siempre el
 * mapa expandido completo. Solo se aplican [MAX_VARIANTS_PER_PHRASE]
 * variantes por frase y [MAX_ALIASES_PER_WORD] alias por palabra.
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

    // 2) Variantes con alias de todos los comandos, sin tope global.
    for (command in commands) {
        for (phrase in command.phrases) {
            val normalized = TextNormalizer.normalizePhrase(phrase)
            if (normalized.isEmpty()) continue
            val tokens = normalized.split(' ')
            if (tokens.none { it in slangByWord }) continue

            for (variant in expandPhraseVariants(tokens, slangByWord)) {
                if (variant.phrase == normalized) continue
                lookup.putIfAbsent(variant.phrase, command)
            }
        }
    }

    return lookup
}

private data class ExpandedVariant(
    val phrase: String,
    val usedAliases: List<String>
)

private data class TokenOption(
    val text: String,
    val alias: String?
)

/**
 * Genera todas las variantes de una frase sustituyendo cada token que
 * coincide con una palabra de jerga por sus alias. Cada variante conserva la
 * lista de alias usados para poder mostrar «"chueco" → ejecutó "cueco"».
 */
private fun expandPhraseVariants(
    tokens: List<String>,
    slangByWord: Map<String, List<String>>
): List<ExpandedVariant> {
    val optionsPerToken = tokens.map { token ->
        val aliases = slangByWord[token]
        if (aliases.isNullOrEmpty()) {
            listOf(TokenOption(token, null))
        } else {
            listOf(TokenOption(token, null)) +
                aliases.distinct().map { alias -> TokenOption(alias, alias) }
        }
    }

    val results = LinkedHashMap<String, ExpandedVariant>()

    fun backtrack(index: Int, currentWords: List<String>, usedAliases: List<String>) {
        if (results.size >= MAX_VARIANTS_PER_PHRASE) return
        if (index == optionsPerToken.size) {
            val phrase = TextNormalizer.normalizePhrase(currentWords.joinToString(" "))
            if (phrase.isNotEmpty()) {
                results.putIfAbsent(phrase, ExpandedVariant(phrase, usedAliases.toList()))
            }
            return
        }
        for (option in optionsPerToken[index]) {
            if (results.size >= MAX_VARIANTS_PER_PHRASE) return
            val nextWords = currentWords + option.text
            val nextAliases = if (option.alias != null) usedAliases + option.alias else usedAliases
            backtrack(index + 1, nextWords, nextAliases)
        }
    }

    backtrack(0, emptyList(), emptyList())
    return results.values.toList()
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
