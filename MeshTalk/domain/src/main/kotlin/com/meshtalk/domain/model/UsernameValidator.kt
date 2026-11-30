package com.meshtalk.domain.model

enum class UsernameError { TOO_SHORT, TOO_LONG, INVALID_CHARACTERS }

object UsernameValidator {
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 24
    private val allowed = Regex("^[\\p{L}\\p{N} ._-]+$")

    /** Returns null when [raw] is a valid username. */
    fun validate(raw: String): UsernameError? {
        val name = raw.trim()
        return when {
            name.length < MIN_LENGTH -> UsernameError.TOO_SHORT
            name.length > MAX_LENGTH -> UsernameError.TOO_LONG
            !allowed.matches(name) -> UsernameError.INVALID_CHARACTERS
            else -> null
        }
    }
}
