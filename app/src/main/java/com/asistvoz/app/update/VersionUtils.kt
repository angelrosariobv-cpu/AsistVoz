package com.asistvoz.app.update

/**
 * Comparación de versiones semánticas simples (1.0.0, v1.0.1, 1.2, etc.).
 */
object VersionUtils {

    /** Devuelve null si el texto no contiene ningún número de versión. */
    fun parse(version: String): List<Int>? {
        val clean = version.trim().removePrefix("v").removePrefix("V").takeWhile { it != '-' && it != '+' }
        if (clean.isBlank()) return null
        val parts = clean.split('.')
        val numbers = parts.map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
        }
        return numbers
    }

    /**
     * Negativo si [a] < [b], cero si son iguales y positivo si [a] > [b].
     * Una versión no parseable se considera menor que una válida.
     */
    fun compare(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        if (pa == null && pb == null) return 0
        if (pa == null) return -1
        if (pb == null) return 1
        val size = maxOf(pa.size, pb.size)
        for (i in 0 until size) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** True si [remote] es estrictamente más nueva que [current]. */
    fun isNewer(remote: String, current: String): Boolean = compare(remote, current) > 0
}
