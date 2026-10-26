package dev.mynah.app

data class EditSnapshot(val text: String, val start: Int, val end: Int) {
    val valid: Boolean get() = start in 0..text.length && end in start..text.length

    fun insert(transcript: String): EditSnapshot? {
        if (!valid || transcript.isBlank()) return null
        val result = text.substring(0, start) + transcript + text.substring(end)
        val cursor = start + transcript.length
        return EditSnapshot(result, cursor, cursor)
    }
}
