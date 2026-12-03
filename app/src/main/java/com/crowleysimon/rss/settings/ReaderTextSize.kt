package com.crowleysimon.rss.settings

enum class ReaderTextSize(val scale: Float) {
    SMALL(0.85f),
    STANDARD(1.0f),
    LARGE(1.2f),
    ;

    fun next(): ReaderTextSize = step(1)

    fun step(direction: Int): ReaderTextSize = entries[(ordinal + direction).mod(entries.size)]

    companion object {
        fun fromPreference(value: String?): ReaderTextSize =
            entries.firstOrNull { it.name == value } ?: STANDARD
    }
}
