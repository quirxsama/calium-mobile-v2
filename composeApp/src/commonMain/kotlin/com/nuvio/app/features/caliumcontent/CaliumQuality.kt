package com.nuvio.app.features.caliumcontent

/** Compare provider labels by vertical resolution, preserving the displayed label. */
internal fun caliumQualityRank(label: String?): Int {
    val value = label?.trim()?.lowercase() ?: return 0
    return when (value) {
        "4k" -> 2160
        "8k" -> 4320
        else -> value.filter(Char::isDigit).take(4).toIntOrNull() ?: 0
    }
}
