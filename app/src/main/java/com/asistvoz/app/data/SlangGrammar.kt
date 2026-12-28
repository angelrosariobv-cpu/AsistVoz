package com.asistvoz.app.data

import org.json.JSONArray

/**
 * Resumen visible de la gramática activa:
 * - [phraseCount]: frases totales incluidas en el JSON de Vosk (originales +
 *   variantes con alias, sin contar "[unk]").
 * - [aliasCount]: alias efectivos del diccionario de jerga (todos los alias
 *   guardados que se usan al expandir la gramática).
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
 * Los alias vacíos, duplicados o iguales a la propia palabra se descartan;
 * se conservan TODOS los alias guardados, sin recorte por palabra.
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
    val lookup = buildExpandedCommandMap(listOf(command), slangEntries)
    return lookup.keys.filter { it !in originals }
}

/**
 * Mapa frase expandida (con alias) -> texto visible de traducción, por
 * ejemplo: "llama al mas chueco" -> «"chueco" → ejecutó "llama al mas cueco"».
 */
internal fun buildAliasDescriptions(
    commands: List<VoiceCommand>,
    slangEntries: List<SlangEntry>,
    existingLookup: Map<String, VoiceCommand>? = null
): Map<String, String> {
    val slangByWord = buildSlangAliasIndex(slangEntries)
    if (slangByWord.isEmpty()) return emptyMap()
    val lookup = existingLookup ?: buildExpandedCommandMap(commands, slangEntries)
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
    slangEntries: List<SlangEntry>,
    wakeWord: String = ""
): GrammarPreview {
    val lookup = buildExpandedCommandMap(commands, slangEntries)
    return GrammarPreview(
        grammarJson = buildGrammarFromLookup(lookup, wakeWord),
        stats = GrammarStats(
            phraseCount = lookup.size,
            aliasCount = countSlangAliases(slangEntries)
        )
    )
}

/** Variante con varias palabras de activación (cada una prefija cada frase). */
internal fun buildGrammarPreview(
    commands: List<VoiceCommand>,
    slangEntries: List<SlangEntry>,
    wakeWords: List<String>
): GrammarPreview {
    val lookup = buildExpandedCommandMap(commands, slangEntries)
    return GrammarPreview(
        grammarJson = buildGrammarFromLookup(lookup, wakeWords),
        stats = GrammarStats(
            phraseCount = lookup.size,
            aliasCount = countSlangAliases(slangEntries)
        )
    )
}

/**
 * Función ÚNICA y centralizada que construye el mapa completo
 * `fraseNormalizada -> VoiceCommand`. Se usa tanto para generar el JSON de
 * gramática de Vosk como para buscar la acción exacta en onResult (modo
 * gramática y modo libre), de modo que ambos lados siempre coinciden.
 *
 * 1. Normaliza todo (minúsculas, sin tildes, sin puntuación, trim y espacios
 *    simples) con [TextNormalizer].
 * 2. Inserta cada frase normalizada de cada comando: frase -> comando.
 * 3. Por cada entrada `(palabra, alias)` del SlangDictionary, si la frase
 *    normalizada es igual a la palabra o la contiene como palabra completa
 *    (token exacto), genera la variante reemplazando esa palabra completa por
 *    cada alias y la inserta en el mismo mapa (variante -> comando).
 *
 * No hay tope global ni tope de variantes por frase: todas las variantes se
 * conservan. Ejemplo: comando "cueco" + jerga "cueco" -> ["chueco"] produce
 * "cueco" -> comando y "chueco" -> comando.
 */
internal fun buildExpandedCommandMap(
    commands: List<VoiceCommand>,
    slangEntries: List<SlangEntry>
): Map<String, VoiceCommand> {
    val lookup = LinkedHashMap<String, VoiceCommand>()

    // Frases normalizadas de todos los comandos (en orden, sin duplicados).
    val normalizedPhrases = ArrayList<Pair<String, VoiceCommand>>()
    for (command in commands) {
        for (phrase in command.phrases) {
            val normalized = TextNormalizer.normalizePhrase(phrase)
            if (normalized.isEmpty()) continue
            normalizedPhrases.add(normalized to command)
            lookup.putIfAbsent(normalized, command)
        }
    }

    val slangByWord = buildSlangAliasIndex(slangEntries)
    if (slangByWord.isEmpty()) return lookup

    // Variantes con alias para todas las frases, sin recortes.
    for ((normalized, command) in normalizedPhrases) {
        val tokens = normalized.split(' ')
        if (tokens.none { it in slangByWord }) continue
        for (variant in expandPhraseVariants(tokens, slangByWord)) {
            if (variant.phrase == normalized) continue
            lookup.putIfAbsent(variant.phrase, command)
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
        if (index == optionsPerToken.size) {
            val phrase = TextNormalizer.normalizePhrase(currentWords.joinToString(" "))
            if (phrase.isNotEmpty()) {
                results.putIfAbsent(phrase, ExpandedVariant(phrase, usedAliases.toList()))
            }
            return
        }
        for (option in optionsPerToken[index]) {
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
 *
 * Si [wakeWord] no está vacía, se antepone normalizada al inicio de cada frase
 * expandida (por ejemplo «telefono captura», «telefono abre whatsapp»), de modo
 * que en modo gramática Vosk solo pueda reconocer frases con la palabra de
 * activación delante.
 */
internal fun buildGrammarFromLookup(
    lookup: Map<String, VoiceCommand>,
    wakeWord: String = ""
): String = buildGrammarFromLookup(lookup, listOf(wakeWord))

/**
 * Igual que la variante de una palabra, pero antepone cualquiera de
 * [wakeWords] a cada frase. Si la lista queda vacía, la gramática no lleva
 * prefijo (modo push-to-talk).
 */
internal fun buildGrammarFromLookup(
    lookup: Map<String, VoiceCommand>,
    wakeWords: List<String>
): String {
    val prefixes = wakeWords
        .map { TextNormalizer.normalizePhrase(it) }
        .filter { it.isNotEmpty() }
        .distinct()
    val phrases = LinkedHashSet<String>()
    for (key in lookup.keys) {
        val normalized = TextNormalizer.normalizePhrase(key)
        if (normalized.isEmpty()) continue
        if (prefixes.isEmpty()) {
            phrases.add(normalized)
        } else {
            for (prefix in prefixes) phrases.add("$prefix $normalized")
        }
    }
    phrases.add("[unk]")
    return JSONArray(phrases.toList()).toString()
}
