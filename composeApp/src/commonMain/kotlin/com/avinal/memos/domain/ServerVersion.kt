package com.avinal.memos.domain

object ServerVersion {

    const val MIN_SUPPORTED = "26.10.0"

    fun isSupported(version: String): Boolean =
        version.isNotBlank() && compare(version, MIN_SUPPORTED) >= 0

    fun compare(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    private fun parse(version: String): List<Int> =
        version.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
}
