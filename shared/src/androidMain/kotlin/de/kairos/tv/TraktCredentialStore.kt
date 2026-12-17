package de.kairos.tv

import android.content.Context
import org.json.JSONObject

internal data class TraktCredentials(
    val clientId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val clientSecret: String = ""
) {
    override fun toString(): String = "TraktCredentials(expiresAtMs=$expiresAtMs)"
}

internal class TraktCredentialStore(context: Context) {
    private val encrypted by lazy { UpdateToken(context, "trakt-credentials") }

    fun read(): TraktCredentials? {
        val raw = encrypted.read() ?: return null
        val value = JSONObject(raw)
        return TraktCredentials(
            clientId = value.getString("client_id"),
            accessToken = value.getString("access_token"),
            refreshToken = value.getString("refresh_token"),
            expiresAtMs = value.getLong("expires"),
            clientSecret = value.optString("client_secret", "")
        )
    }

    fun write(credentials: TraktCredentials) = encrypted.save(
        JSONObject()
            .put("client_id", credentials.clientId)
            .put("client_secret", credentials.clientSecret)
            .put("access_token", credentials.accessToken)
            .put("refresh_token", credentials.refreshToken)
            .put("expires", credentials.expiresAtMs)
            .toString()
    )

    fun clear() = encrypted.clear()
}
