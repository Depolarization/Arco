package com.gimw.arco.data.update

data class VersionTriple(val major: Int, val minor: Int, val patch: Int) : Comparable<VersionTriple> {
    override fun compareTo(other: VersionTriple): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
}

fun parseVersion(raw: String?): VersionTriple? {
    var text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (text.startsWith("v") || text.startsWith("V")) {
        text = text.substring(1)
    }
    val core = text.substringBefore('-').substringBefore('+')
    if (core.isEmpty()) return null
    val parts = core.split('.')
    val segments = IntArray(3)
    for (index in 0 until 3) {
        val segment = parts.getOrNull(index) ?: "0"
        if (segment.isEmpty()) return null
        val value = segment.toIntOrNull() ?: return null
        if (value < 0) return null
        segments[index] = value
    }
    return VersionTriple(segments[0], segments[1], segments[2])
}

fun isNewerVersion(remote: String?, current: String?): Boolean {
    val r = parseVersion(remote) ?: return false
    val c = parseVersion(current) ?: return false
    return r > c
}
