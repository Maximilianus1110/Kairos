package de.kairos.tv

internal fun encode(value: String) = buildString {
    for (byte in value.encodeToByteArray()) {
        val n = byte.toInt() and 255
        if (n.toChar() in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~") append(n.toChar())
        else append("%" + n.toString(16).uppercase().padStart(2, '0'))
    }
}
