package it.liberafvg.dashcam70mai.net

import com.github.trunone.mai70protocol.Mai70Protocol
import com.github.trunone.mai70protocol.models.Authority

/**
 * Diretta multi-camera della T800E.
 *
 * Prove dai sorgenti dell'app ufficiale:
 *
 * - La T800E è la classe `Mai5400HisiDashCamIntl` (config `DR5400`, plugin
 *   `"Mai5400DashCamIntl"`, prefisso SSID `70mai_T800E_`). Dichiara tre
 *   fotocamere: `supportInsideCamera()==true`, `supportRearCamera()==true`
 *   (più `supportInsideCamPhoto`/`supportRearCamPhoto`).
 *   → `Mai5400HisiDashCamIntl.java` righe 171-172, 249, 289.
 *
 * - Il cambio di camera NON è un URL RTSP diverso: l'app invia prima una
 *   cgi firmata che dice alla camera quale sensore mettere in diretta, poi
 *   ricarica lo **stesso** flusso RTSP.
 *   `setwifistream.cgi?&-sensor=<0|1|2>` — `constants/c.java#G1()` (riga 919,
 *   costante `setwifistream.cgi`, parametro `sensor`), chiamata da
 *   `interactor/hisicardvapi/b4.F()` ← `manager/y.v()` ←
 *   `ui/presenter/impl/HisiMainLoadCommonRearPres.q2()` (requestToggleCamera).
 *
 * - Valori del parametro `sensor` (da `HisiMainLoadCommonRearPres.e2()`,
 *   righe 142-159): `"0"` = frontale; `"1"` = posteriore (quando
 *   `supportRearCamera`); `"2"` = interna/abitacolo (quando la registrazione
 *   interna è attiva, `innerCamIsOpen`).
 *
 * - URL RTSP: `constants/c.java#w2(z10, plugin)` (righe 1667-1676) sceglie
 *   `/livestream/12` (frontale) o `/livestream/13` SOLO per i modelli in
 *   `M2(...)` = {Mai6800/6500/6501/6500Intl}. La T800E
 *   (`"Mai5400DashCamIntl"`) NON è tra questi, quindi usa **sempre**
 *   `rtsp://<host>:554/livestream/12`: è la cgi `setwifistream` a cambiare
 *   quale sensore viaggia su quel flusso.
 *
 * DA VERIFICARE sulla camera reale: che `setwifistream -sensor=1/2` cambi
 * davvero il feed su `/livestream/12`, e l'abbinamento esatto 1↔posteriore /
 * 2↔interna (il valore 0=frontale è certo). I comandi dell'anteprima non
 * erano nei logcat, quindi questi dettagli vengono solo dai sorgenti jadx.
 */
object Mai70LiveStream {

    enum class CameraChannel(val sensor: Int, val label: String) {
        FRONT(0, "Frontale"),
        REAR(1, "Posteriore"),
        INSIDE(2, "Interna")
    }

    const val SET_STREAM_CGI = "setwifistream.cgi?"

    /**
     * URL RTSP della diretta per la T800E: sempre `/livestream/12`
     * (il sensore attivo si sceglie con [switchCgiUrl]).
     */
    fun rtspUrl(host: String, port: Int = 554): String =
        "rtsp://$host:$port/livestream/12"

    /**
     * CGI firmata che seleziona il sensore in diretta
     * (`setwifistream.cgi?&-sensor=<n>&-source=wifi&-timestamp=…&-signkey=…`).
     * Il token di firma è la connectKey di sessione in [authority].
     */
    fun switchCgiUrl(authority: Authority, channel: CameraChannel, tsSeconds: Long): String =
        Mai70Protocol.buildCgiUrl(
            authority,
            SET_STREAM_CGI,
            "&-sensor=${channel.sensor}&-timestamp=$tsSeconds"
        )
}
