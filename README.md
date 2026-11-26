# 70mai Libera

App Android minimale e open source per usare una dashcam **70mai T800E** senza l'app ufficiale. Serve a vedere i file sulla microSD, scaricarli sul telefono ed eliminarli. Non contiene tracker, servizi Google, account o pubblicità. Parla solo con la dashcam, sul suo Wi-Fi locale.

Licenza: [GNU GPL-3.0](LICENSE). Il protocollo HTTP/CGI è quello della libreria open source [70mai_file_protocol](https://github.com/trunone/70mai_file_protocol) di trunone, anch'essa dichiarata GPL-3.0 (copia in `third_party/70mai_file_protocol/`).

## Requisiti

- Android 8 o successivo (nessun root)
- Dashcam 70mai T800E (hotspot `70mai_T800E_xxxx`, rete 2,4 GHz, password predefinita `12345678`, indirizzo `192.168.0.1`)

## Installazione (sideload)

1. Copia l'APK sul telefono (`70mai-libera-0.1.2.apk`).
2. Aprilo con Gestione file o dal browser da cui l'hai scaricato.
3. Se Android lo chiede, consenti l'installazione da fonti sconosciute per quell'app (file manager o browser).
4. Installa e apri **70mai Libera**.

In seguito, se il progetto verrà pubblicato su un repository, si potrà anche aggiornare con Obtainium.

## Uso

1. Accendi la dashcam e attiva il suo Wi-Fi.
2. Nelle impostazioni di Android collegati alla rete `70mai_T800E_xxxx` (password predefinita `12345678`). Il telefono avviserà che la rete non ha internet: è normale, lascia la connessione attiva.
3. Apri 70mai Libera e tocca **Associa**.
4. Entro 30 secondi premi il tasto power sulla dashcam. L'app memorizza la chiave di sessione solo sul telefono.
5. Nella lista vedi i file divisi in Normali, Eventi, Parcheggio, Foto e, se presenti, Time-lapse. Per ciascuno puoi scaricare o eliminare (con conferma).

I video finiscono in **Filmato/70mai** (cartella Film o Movies), gli altri file in **Download/70mai**. Durante la consultazione la dashcam può mettere in pausa la registrazione: quando hai finito, usa **Disassocia** oppure spegni il Wi-Fi della camera.

Se i dati mobili sono accesi, lasciali pure: l'app forza il traffico sul Wi-Fi della dashcam. Se l'associazione non riesce, apri **Diagnostica**, tocca **Copia** e incolla il testo in chat. In **Avanzate** puoi indicare a mano l'indirizzo IP della camera, se lo conosci.

Su GrapheneOS il permesso **Rete** deve restare attivo (Impostazioni > App > 70mai Libera > Autorizzazioni).

## Compilazione

Serve JDK 17 e Android SDK. Sul computer di sviluppo usato per questa versione:

```bash
export JAVA_HOME=/percorso/jdk17
export ANDROID_HOME="$HOME/Android/Sdk"
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :protocol-core:test :app:testDebugUnitTest :app:assembleDebug
```

L'APK di debug firmato si trova in `app/build/outputs/apk/debug/`. La firma usa il keystore di debug di Android (`~/.android/debug.keystore`), che non va committato.

## Privacy

- Nessuna libreria Google Play, Firebase o analytics
- Il traffico HTTP in chiaro è permesso perché l'indirizzo della dashcam viene rilevato automaticamente; tutte le richieste restano vincolate al Wi-Fi della camera, che non ha internet
- La chiave di sessione resta nelle preferenze private dell'app e non viene inclusa nei backup cloud
- L'hotspot della dashcam non ha internet: l'app associa le richieste alla rete Wi-Fi, così Android non le manda sui dati mobili

## Nota sullo stemma e sul marchio

«70mai» è un marchio del produttore. Questa è un'app non ufficiale, per uso personale.
