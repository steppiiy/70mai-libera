package it.liberafvg.dashcam70mai.data

import android.content.Context
import com.github.trunone.mai70protocol.TokenStore
import com.github.trunone.mai70protocol.models.Authority
import it.liberafvg.dashcam70mai.util.CameraIps

class PrefsTokenStore(context: Context) : TokenStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun getToken(authority: Authority): String? {
        return read(authority.host, authority.port)
            ?: authority.token.takeIf { it.isNotEmpty() }
    }

    override fun saveToken(authority: Authority, token: String) {
        prefs.edit()
            .putString(key(authority.host, authority.port), token)
            .putString(legacyKey(authority.host, authority.port), token)
            .putString(LAST_HOST, authority.host)
            .apply()
    }

    fun hasToken(host: String, port: Int = 80): Boolean {
        return !read(host, port).isNullOrBlank()
    }

    private fun read(host: String, port: Int): String? {
        return prefs.getString(key(host, port), null)
            ?: prefs.getString(legacyKey(host, port), null)
    }

    private fun legacyKey(host: String, port: Int) = "$host:$port"

    fun hasAnyToken(): Boolean {
        return prefs.all.any { (k, v) ->
            v is String && v.isNotBlank() && (k.startsWith("token:") || k.contains(':') && k != LAST_HOST && k != MANUAL_IP)
        }
    }

    fun lastHost(): String? = prefs.getString(LAST_HOST, null)?.takeIf { it.isNotBlank() }

    fun setLastHost(host: String) {
        prefs.edit().putString(LAST_HOST, host).apply()
    }

    fun manualIp(): String? = CameraIps.normalize(prefs.getString(MANUAL_IP, null))

    fun setManualIp(ip: String?) {
        val normalized = CameraIps.normalize(ip)
        val editor = prefs.edit()
        if (normalized == null) editor.remove(MANUAL_IP) else editor.putString(MANUAL_IP, normalized)
        editor.apply()
    }

    fun clear() {
        val manual = prefs.getString(MANUAL_IP, null)
        prefs.edit().clear().apply()
        if (!manual.isNullOrBlank()) {
            prefs.edit().putString(MANUAL_IP, manual).apply()
        }
    }

    private fun key(host: String, port: Int) = "token:$host:$port"

    companion object {
        private const val PREFS = "70mai_session"
        private const val LAST_HOST = "last_host"
        private const val MANUAL_IP = "manual_ip"
    }
}
