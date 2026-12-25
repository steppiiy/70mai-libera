# 70mai Libera

App Android minimale e open source per usare una dashcam **70mai T800E** senza l'app ufficiale. Serve a vedere i file sulla microSD, scaricarli sul telefono ed eliminarli. Non contiene tracker, servizi Google, account o pubblicità. Parla solo con la dashcam, sul suo Wi-Fi locale.

Licenza: [GNU GPL-3.0](LICENSE). Il protocollo HTTP/CGI è quello della libreria open source [70mai_file_protocol](https://github.com/trunone/70mai_file_protocol) di trunone, anch'essa dichiarata GPL-3.0 (copia in `third_party/70mai_file_protocol/`).

## Requisiti

- Android 8 o successivo (nessun root)
- Dashcam 70mai T800E (hotspot `70mai_T800E_xxxx`, rete 2,4 GHz, password predefinita `12345678`, indirizzo `192.168.0.1`)

## Installazione (sideload)

1. Copia l'APK sul telefono (`70mai-libera-0.1.11.apk`).
2. Aprilo con Gestione file o dal browser da cui l'hai scaricato.
3. Se Android lo chiede, consenti l'installazione da fonti sconosciute per quell'app (file manager o browser).
4. Installa e apri **70mai Libera**.

In seguito, se il progetto verrà pubblicato su un repository, si potrà anche aggiornare con Obtainium.

## Riconnessione senza l'app ufficiale (Importa abbinamento)

La T800E richiede un primo abbinamento via Bluetooth + cloud (fatto una volta con l'app ufficiale). Dopo, ogni connessione è solo locale sul Wi-Fi della dashcam. 70mai Libera può riusare quell'abbinamento se gli fornisci quattro dati presi dal database dell'app ufficiale (`DashCam_db`):

- **USER_ID** — l'id numerico dell'account che ha fatto l'abbinamento
- **WIFI_PUBLIC_KEY** — la chiave RSA pubblica della dashcam (base64, ~216 caratteri)
- **SSID** e **password** dell'hotspot (`70mai_T800E_xxxx`)
- opzionali: **BT_AES_KEY** e **BT_MAC** (serviranno solo in futuro per accendere l'hotspot via Bluetooth)

### Come ricavare la riga da incollare (sul PC)

Dal file `DashCam_db` estratto dall'app ufficiale (tabella `device` unita a `deviceInfo` su `DEVICE_ID`), con `sqlite3`:

```bash
sqlite3 -noheader -separator '|' DashCam_db   "select d.USER_ID, d.WIFI_PUBLIC_KEY, i.SSID, i.WIFI_PWD
     from device d
     join deviceInfo i on i.DEVICE_ID = d.DEVICE_ID;"
```

Produce una riga sola nel formato `USER_ID|WIFI_PUBLIC_KEY|SSID|PASSWORD`, da incollare nell'app in **Importa abbinamento → Incolla la riga completa**. Se vuoi anche le chiavi Bluetooth:

```bash
sqlite3 -noheader -separator '|' DashCam_db   "select d.USER_ID, d.WIFI_PUBLIC_KEY, i.SSID, i.WIFI_PWD, d.BT_AES_KEY, d.BT_MAC
     from device d
     join deviceInfo i on i.DEVICE_ID = d.DEVICE_ID;"
```

Nota: `deviceInfo.SSID`/`WIFI_PWD` possono essere vuoti se l'app ufficiale non li ha ancora salvati; in quel caso usa l'SSID stampato sulla dashcam e la password predefinita, e compila i campi a mano.

### Fotocamere in diretta

La T800E ha 3 ottiche (Fronte, Interno, Retro). La sezione **Live** della Home mostra un vero lettore RTSP (androidx media3 ExoPlayer) sul flusso `rtsp://192.168.0.1:554/livestream/12`, l'unico URL RTSP della T800E. I tre pulsanti Fronte / Interno / Retro inviano alla camera `setwifistream.cgi?&-sensor=<0|2|1>` (serve un collegamento già fatto) e ricaricano il flusso. L'abbinamento del sensore 1=retro / 2=interno è **da verificare** sulla camera; 0=fronte è certo. In **Impostazioni → Diagnostica** resta anche la vecchia sonda RTSP di sola diagnostica.

### Collegarsi con l'abbinamento importato

1. In **Importa abbinamento** incolla la riga (o riempi i campi) e tocca **Salva**. I dati restano cifrati sul telefono.
2. Collegati nelle impostazioni Android al Wi-Fi `70mai_T800E_xxxx` e lascia la connessione attiva anche senza internet.
3. Torna nell'app e tocca **Collega (chiave importata)**. L'app esegue `SecretKeyConfirm` con la dashcam, ricava la chiave di sessione e apre la lista dei file. Non serve premere il tasto power né rifare l'abbinamento.

Se compare un errore con un ResultCode, copialo dalla Diagnostica: di solito indica che l'USER_ID non combacia con l'account che ha fatto l'abbinamento, o che la WIFI_PUBLIC_KEY non è più valida (p.es. dopo un nuovo abbinamento con un altro account).

## Uso

1. Accendi la dashcam e attiva il suo Wi-Fi.
2. Nelle impostazioni di Android collegati alla rete `70mai_T800E_xxxx` (password predefinita `12345678`). Il telefono avviserà che la rete non ha internet: è normale, lascia la connessione attiva.
3. Apri 70mai Libera: se hai già importato un abbinamento, prova a collegarsi da sola (schermata «Connessione alla dashcam…»). Al primo avvio chiede il permesso **Dispositivi nelle vicinanze** (rete locale): è indispensabile per raggiungere la dashcam. In caso di problemi usa **Riprova**.
4. Dalla Home scegli:
   - **Live** per la diretta, con i pulsanti Fronte / Interno / Retro.
   - **Video** per sfogliare e scaricare le registrazioni. In modalità **Cartelle** vedi le categorie (Normali, Eventi, Parcheggio, Foto) con una scheda per ripresa e le ottiche Fronte / Interno / Retro scaricabili singolarmente; in modalità **Timeline** vedi tutte le riprese unite e raggruppate per giorno, con gli eventi evidenziati.
5. L'ingranaggio in alto a destra apre **Impostazioni**: importazione/reset dell'abbinamento, associazione legacy (BindByBanya), diagnostica e scollega.

I video scaricati finiscono in **Movies/70mai Libera**, gli altri file in **Download/70mai Libera**. Durante la consultazione la dashcam può mettere in pausa la registrazione: quando hai finito, usa **Scollega** (in Impostazioni) oppure spegni il Wi-Fi della camera.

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
