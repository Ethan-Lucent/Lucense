package com.exo.musicplayer.ui

/**
 * Immutable navigation history stack for bottom-dock tabs on Android.
 *
 * Visiting a tab moves it to the top (deduplicating any earlier occurrence),
 * so pressing Back walks cleanly back to the previously visited tab rather
 * than always jumping straight to Library.
 */
data class MobileNavHistory(val stack: List<String> = listOf(DEFAULT_ROOT)) {

    val current: String get() = stack.lastOrNull() ?: DEFAULT_ROOT

    val canPop: Boolean get() = stack.size > 1

    fun visit(route: String): MobileNavHistory {
        if (route.isBlank()) return this
        if (stack.lastOrNull() == route) return this
        val next = stack.filterNot { it == route } + route
        return copy(stack = next)
    }

    fun pop(): MobileNavHistory {
        if (stack.size <= 1) return this
        return copy(stack = stack.dropLast(1))
    }

    fun encode(): String = stack.joinToString(",")

    companion object {
        const val DEFAULT_ROOT = "HOME"

        fun decode(raw: String?): MobileNavHistory {
            val parts = raw?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            return if (parts.isEmpty()) MobileNavHistory() else MobileNavHistory(parts.distinct())
        }
    }
}
