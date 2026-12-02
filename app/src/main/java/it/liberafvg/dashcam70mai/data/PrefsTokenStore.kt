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
            v is String && v.isNotBlank() && (k.startsWith("token:") || k.contains(':') && k != LAST_HOST && k != MANUAL_IP && k != PAIRING_USER)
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

    /**
     * Stable 7-digit id sent as `-usr` to BindByBanya (the official app
     * sends the 70mai account id, e.g. 1935132). Kept across "Scollega".
     */
    fun pairingUserId(): String {
        prefs.getString(PAIRING_USER, null)?.takeIf { it.length == 7 }?.let { return it }
        val id = (1_000_000 + java.security.SecureRandom().nextInt(9_000_000)).toString()
        prefs.edit().putString(PAIRING_USER, id).apply()
        return id
    }

    /**
     * Pins the USER_ID imported from the official app. The SecretKeyConfirm
     * path uses this id verbatim (the camera checks it against the account
     * that paired): never the random fallback above.
     */
    fun setPairingUserId(userId: String) {
        prefs.edit().putString(PAIRING_USER, userId).apply()
    }

    fun clear() {
        val manual = prefs.getString(MANUAL_IP, null)
        val user = prefs.getString(PAIRING_USER, null)
        prefs.edit().clear().apply()
        val editor = prefs.edit()
        if (!manual.isNullOrBlank()) editor.putString(MANUAL_IP, manual)
        if (!user.isNullOrBlank()) editor.putString(PAIRING_USER, user)
        editor.apply()
    }

    private fun key(host: String, port: Int) = "token:$host:$port"

    companion object {
        private const val PREFS = "70mai_session"
        private const val LAST_HOST = "last_host"
        private const val MANUAL_IP = "manual_ip"
        private const val PAIRING_USER = "pairing_user"
    }
}
