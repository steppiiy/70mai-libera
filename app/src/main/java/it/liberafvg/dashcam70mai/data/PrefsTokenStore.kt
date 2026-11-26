package it.liberafvg.dashcam70mai.data

import android.content.Context
import com.github.trunone.mai70protocol.TokenStore
import com.github.trunone.mai70protocol.models.Authority

class PrefsTokenStore(context: Context) : TokenStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun getToken(authority: Authority): String? {
        return prefs.getString(key(authority.host, authority.port), null)
            ?: authority.token.takeIf { it.isNotEmpty() }
    }

    override fun saveToken(authority: Authority, token: String) {
        prefs.edit().putString(key(authority.host, authority.port), token).apply()
    }

    fun hasToken(host: String, port: Int = 80): Boolean {
        return !prefs.getString(key(host, port), null).isNullOrBlank()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun key(host: String, port: Int) = "$host:$port"

    companion object {
        private const val PREFS = "70mai_session"
    }
}
