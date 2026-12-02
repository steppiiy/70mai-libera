package it.liberafvg.dashcam70mai.util

/**
 * Le tre ottiche della 70mai T800E.
 *
 * Evidenze dai sorgenti ufficiali:
 * - `model/hisi/HisiFileNode.java`: ogni registrazione ha i campi
 *   `master` (frontale), `cabin` (interna) e `rear` (posteriore).
 * - `constants/c.java`: token nei nomi file e nelle cartelle —
 *   `Front`/`F.MP4` (frontale), `Cabin`/`C.MP4` (interna),
 *   `Rear`/`R.MP4` e `Back`/`B.MP4` (posteriore).
 * - Diretta: `setwifistream.cgi?&-sensor=0` frontale, `1` posteriore,
 *   `2` interna (vedi Mai70LiveStream; mapping 1/2 da verificare sul campo).
 */
enum class CameraAngle(val label: String, val sensor: Int) {
    FRONT("Fronte", 0),
    INSIDE("Interno", 2),
    REAR("Retro", 1);

    companion object {
        /** Ordine di presentazione nelle UI. */
        val displayOrder: List<CameraAngle> = listOf(FRONT, INSIDE, REAR)
    }
}
