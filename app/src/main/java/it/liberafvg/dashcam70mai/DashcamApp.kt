package it.liberafvg.dashcam70mai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.github.trunone.mai70protocol.Mai70Client
import it.liberafvg.dashcam70mai.data.ImportedPairingStore
import it.liberafvg.dashcam70mai.data.PrefsTokenStore
import it.liberafvg.dashcam70mai.download.DownloadService
import it.liberafvg.dashcam70mai.net.CameraHttpTransport
import it.liberafvg.dashcam70mai.net.CameraNetwork
import it.liberafvg.dashcam70mai.util.CameraIps

class DashcamApp : Application() {

    lateinit var tokenStore: PrefsTokenStore
        private set

    lateinit var importStore: ImportedPairingStore
        private set

    lateinit var cameraNetwork: CameraNetwork
        private set

    lateinit var transport: CameraHttpTransport
        private set

    @Volatile
    var client: Mai70Client? = null
        private set

    @Volatile
    var currentHost: String = CameraIps.DEFAULT
        private set

    override fun onCreate() {
        super.onCreate()
        tokenStore = PrefsTokenStore(this)
        importStore = ImportedPairingStore(this)
        currentHost = tokenStore.lastHost() ?: CameraIps.DEFAULT
        cameraNetwork = CameraNetwork(this)
        cameraNetwork.start()
        transport = CameraHttpTransport(cameraNetwork)
        ensureNotificationChannel()
        if (tokenStore.hasAnyToken()) {
            client = newClient(currentHost)
        }
    }

    fun newClient(host: String = currentHost): Mai70Client {
        currentHost = host
        tokenStore.setLastHost(host)
        val created = Mai70Client(
            transport = transport,
            tokenStore = tokenStore,
            host = host,
            port = CAMERA_PORT
        )
        client = created
        return created
    }

    fun clearSession() {
        tokenStore.clear()
        client = null
        currentHost = tokenStore.manualIp() ?: CameraIps.DEFAULT
        cameraNetwork.unbind()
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
        const val CAMERA_PORT = 80
    }
}
