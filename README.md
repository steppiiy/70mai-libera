# 70mai Libera

App Android minimale e open source per usare una dashcam **70mai T800E** senza l'app ufficiale. Serve a vedere i file sulla microSD, scaricarli sul telefono ed eliminarli. Non contiene tracker, servizi Google, account o pubblicità. Parla solo con la dashcam, sul suo Wi-Fi locale.

Licenza: [GNU GPL-3.0](LICENSE). Il protocollo HTTP/CGI è quello della libreria open source [70mai_file_protocol](https://github.com/trunone/70mai_file_protocol) di trunone, anch'essa dichiarata GPL-3.0 (copia in `third_party/70mai_file_protocol/`).

## Requisiti

- Android 8 o successivo (nessun root)
- Dashcam 70mai T800E (hotspot `70mai_T800E_xxxx`, rete 2,4 GHz, password predefinita `12345678`, indirizzo `192.168.0.1`)

## Installazione e aggiornamenti con Obtainium

Il repository [steppiiy/70mai-libera](https://github.com/steppiiy/70mai-libera) è **privato**. Gli APK sono pubblicati nelle [release](https://github.com/steppiiy/70mai-libera/releases), con tag `vX.Y.Z` e file `70mai-libera-X.Y.Z.apk`.

1. Su GitHub apri **Settings → Developer settings → Personal access tokens**. Se usi già un token fine-grained per Utilità FVG, aggiungi `70mai-libera` ai repository accessibili a quel token. Altrimenti crea un token fine-grained limitato a questo repository, con permesso di sola lettura **Contents: Read-only** (e Metadata: Read-only). Un token classic esistente con permesso `repo` può già accedere ai repository privati.
2. Nelle impostazioni di **Obtainium**, inserisci lo stesso token nella configurazione di GitHub. Se il token non è cambiato ma Obtainium non vede il nuovo repository, controlla che il token includa anche questo repository.
3. In Obtainium scegli **Aggiungi app** e incolla `https://github.com/steppiiy/70mai-libera`. Aggiungi l'app e installala.
4. Consenti a Obtainium di installare app quando Android lo richiede.

Se hai già installato 70mai Libera, non disinstallarla: Obtainium riconosce l'app esistente e installa gli aggiornamenti sopra, conservando l'abbinamento salvato. L'APK è lo stesso identico file consegnato in precedenza (pacchetto `it.liberafvg.dashcam70mai.debug`).

In alternativa puoi scaricare l'APK dalla pagina delle release, accedendo a GitHub, e aprirlo dal telefono.

## Stato e limiti noti (0.1.11)

È un'app sperimentale, sviluppata per la 70mai T800E e provata su un telefono Android con GrapheneOS.

- **Funzionanti sul telefono**: connessione tramite abbinamento importato, elenco e download dei video (confermati con la 0.1.6 e la 0.1.8).
- **Primo abbinamento**: l'app non può fare da sola il primo abbinamento della T800E, che richiede l'app ufficiale con Bluetooth e cloud. L'app riusa un abbinamento già esistente; i dati vanno importati manualmente e non sono inclusi nel repository né nell'APK.
- **Live**: non funzionava nella 0.1.8. Nella 0.1.9 è stata tentata una correzione, ma non risulta una verifica sul telefono.
- **0.1.10**: gli elenchi separati per interno e retro e la riproduzione in streaming non risultano confermati sul telefono. Anche la corrispondenza dei sensori 1 e 2 nella diretta (retro/interno) è da verificare.
- **0.1.11**: corregge la navigazione Indietro e aggiunge la selezione multipla con coda di download. Non risulta ancora provata sul telefono.
- L'app non usa il cloud né il Bluetooth. L'accensione dell'hotspot via Bluetooth non è implementata.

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

## Compilazione su Linux

Servono **JDK 17**, Android SDK (**Platform 35** e **Build Tools 35.0.0**) e Git. Adatta i percorsi qui sotto al tuo computer:

```bash
git clone https://github.com/steppiiy/70mai-libera.git
cd 70mai-libera
export ANDROID_HOME="$HOME/Android/Sdk"
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :protocol-core:test :app:testDebugUnitTest :app:assembleDebug
```

Se non hai installato l'SDK in quella cartella, puoi comunque impostare `ANDROID_HOME` sul percorso esistente. L'APK firmato si trova in `app/build/outputs/apk/debug/app-debug.apk`.

### Firma per gli aggiornamenti

Tutte le versioni distribuite finora, fino alla 0.1.11, sono build di debug firmate con la stessa chiave. Il nome del pacchetto è `it.liberafvg.dashcam70mai.debug`. Una build `release` non è configurata per essere distribuita e avrebbe un nome di pacchetto diverso: per aggiornare l'app installata usa quindi sempre **assembleDebug**.

Android usa per impostazione predefinita `~/.android/debug.keystore` (alias `androiddebugkey`, password standard di debug `android`). Per conservare la compatibilità con l'app installata, copia su quel computer il keystore originale. È la stessa chiave usata da Utilità FVG. Non inserire mai il keystore in questo repository.

Se il keystore si trova altrove, puoi indicare il suo percorso con la variabile d'ambiente `LIBERA70_KEYSTORE`:

```bash
LIBERA70_KEYSTORE=/percorso/al/debug.keystore ./gradlew :app:assembleDebug
```

Se sul computer non esiste alcuna chiave e non imposti questa variabile, Android ne crea una nuova: l'APK così ottenuto non potrà aggiornare l'app già installata.

Verifica il certificato:

```bash
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs app/build/outputs/apk/debug/app-debug.apk
```

SHA-256 del certificato atteso:

```text
2df2f78626e857299ccc9ae54aecabe39d163a5e5280b5737306a293f6417093
```

### Pubblicare una nuova versione

1. Aumenta `versionCode` di almeno 1 e aggiorna `versionName` in `app/build.gradle.kts`; aggiorna anche `CHANGELOG.md`.
2. Esegui i test, compila con `assembleDebug` e verifica il certificato come sopra.
3. Rinomina l'APK in `70mai-libera-X.Y.Z.apk`, fai il commit e il push, poi crea la release:

```bash
gh release create vX.Y.Z 70mai-libera-X.Y.Z.apk --repo steppiiy/70mai-libera --title X.Y.Z --notes "Novità della versione"
```

Le note tecniche delle versioni precedenti sono in [BUILD-NOTES.md](BUILD-NOTES.md).

## Privacy

- Nessuna libreria Google Play, Firebase o analytics
- Il traffico HTTP in chiaro è permesso perché l'indirizzo della dashcam viene rilevato automaticamente; tutte le richieste restano vincolate al Wi-Fi della camera, che non ha internet
- La chiave di sessione resta nelle preferenze private dell'app e non viene inclusa nei backup cloud
- L'hotspot della dashcam non ha internet: l'app associa le richieste alla rete Wi-Fi, così Android non le manda sui dati mobili

## Nota sullo stemma e sul marchio

«70mai» è un marchio del produttore. Questa è un'app non ufficiale, per uso personale.
