package de.kairos.tv

import android.content.Context
import org.json.JSONObject

internal data class TraktCredentials(
    val clientId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long
) {
    override fun toString(): String = "TraktCredentials(expiresAtMs=$expiresAtMs)"
}

internal class TraktCredentialStore(context: Context) {
    private val encrypted by lazy { UpdateToken(context, "trakt-credentials") }

    fun read(): TraktCredentials? {
        val raw = encrypted.read() ?: return null
        val value = JSONObject(raw)
        return TraktCredentials(
            value.getString("client_id"), value.getString("access_token"),
            value.getString("refresh_token"), value.getLong("expires")
        )
    }

    fun write(credentials: TraktCredentials) = encrypted.save(
        JSONObject().put("client_id", credentials.clientId)
            .put("access_token", credentials.accessToken).put("refresh_token", credentials.refreshToken)
            .put("expires", credentials.expiresAtMs).toString()
    )

    fun clear() = encrypted.clear()
}
