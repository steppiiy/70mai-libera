package it.liberafvg.dashcam70mai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.github.trunone.mai70protocol.Mai70Client
import com.github.trunone.mai70protocol.android.AndroidNetworkTransport
import it.liberafvg.dashcam70mai.data.PrefsTokenStore
import it.liberafvg.dashcam70mai.download.DownloadService
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class DashcamApp : Application() {

    lateinit var tokenStore: PrefsTokenStore
        private set

    lateinit var transport: AndroidNetworkTransport
        private set

    @Volatile
    var client: Mai70Client? = null
        private set

    override fun onCreate() {
        super.onCreate()
        tokenStore = PrefsTokenStore(this)
        val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
        transport = AndroidNetworkTransport(
            context = this,
            defaultCameraIp = CAMERA_IP,
            baseClient = http
        )
        ensureNotificationChannel()
        if (tokenStore.hasToken(CAMERA_IP)) {
            client = newClient()
        }
    }

    fun newClient(): Mai70Client {
        val created = Mai70Client(
            transport = transport,
            tokenStore = tokenStore,
            host = CAMERA_IP,
            port = CAMERA_PORT
        )
        client = created
        return created
    }

    fun clearSession() {
        tokenStore.clear()
        client = null
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            DownloadService.CHANNEL_ID,
            getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CAMERA_IP = "192.168.0.1"
        const val CAMERA_PORT = 80
    }
}
