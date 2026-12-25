package it.liberafvg.dashcam70mai.ui

/**
 * Destinazione del tasto/gesto «Indietro» di sistema (0.1.11).
 * `null` = schermata radice: il sistema chiude/riduce l'app.
 */
object BackNavigation {
    fun target(screen: Screen, importReturn: Screen?, connected: Boolean): Screen? = when (screen) {
        Screen.Player -> Screen.Video
        Screen.Video, Screen.Live -> Screen.Home
        Screen.Settings -> if (connected) Screen.Home else Screen.Connecting
        Screen.Import -> when (importReturn) {
            Screen.Settings -> Screen.Settings
            Screen.Connecting -> Screen.Connecting
            else -> null
        }
        Screen.Home, Screen.Connecting -> null
    }
}
