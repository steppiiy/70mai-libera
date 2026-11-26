# Note di compilazione — 70mai Libera 0.1.0

## Libreria `70mai_file_protocol`

- Sorgente: https://github.com/trunone/70mai_file_protocol
- Commit vendored: vedi `third_party/70mai_file_protocol/UPSTREAM_COMMIT` (`4ff844f9cabda31cf4f006954b8cb80c5b1e71ad`, 18 ottobre 2026).
- Non è pubblicata su Maven Central né su JitPack (nessuna release). È inclusa come moduli Gradle `:protocol-core` e `:protocol-android`.
- Licenza dichiarata nel README a monte: GNU GPL-3.0, compatibile con questa app. Il repository a monte non contiene un file `LICENSE`.
- L'app di esempio a monte non è stata inclusa perché dipende da `com.google.android.material`.

### Cosa compilava già

Il codice Kotlin di `core` e `android` è stato ripreso così com'è, a parte le adattazioni sotto. I test JUnit della libreria (`Mai70ProtocolTest`, `Mai70ClientTest`, `Mai70AuthTest`) restano nel modulo `:protocol-core` e vengono eseguiti in compilazione.

### Adattamenti locali (ragionevoli)

1. **Gradle.** I file di build originali usano un version catalog (AGP 8.3.2, Kotlin 1.9.22) e un `local.properties` con `sdk.dir=/opt/android-sdk`. Sono stati riscritti per allinearsi all'app (AGP 8.7.3, Kotlin 2.0.21, JDK 17, `sdk.dir=/percorso/android-sdk`).
2. **`clientIp` in `pair()` / `register()`.** A monte `pair()` registra sempre il client come `192.168.0.2`. È stato aggiunto un parametro opzionale (valore predefinito invariato) così l'app può passare l'indirizzo IPv4 reale del telefono sulla rete della dashcam.
3. **Rilevamento Wi-Fi.** `AndroidNetworkTransport` a monte associa la socket solo se il DHCP coincide con `192.168.0.1`. È stato aggiunto un ripiego: rete Wi-Fi sulla stessa sottorete e, in alternativa, rete Wi-Fi senza capacità `INTERNET` (tipica dell'hotspot della dashcam). Non si richiede la capacità internet, come previsto.
4. **Cleartext HTTP.** Il manifest a monte impostava `android:usesCleartextTraffic="true"` su tutta l'applicazione. Nel modulo venduto quella riga è stata tolta. L'app permette l'HTTP in chiaro solo verso `192.168.0.1` tramite `network_security_config.xml`.

I file Kotlin di protocollo (endpoint CGI, firma MD5, parser JSON) non sono stati reinventati.

## Cosa non è stato provato su una dashcam vera

Questa versione è stata compilata e testata solo con test automatici (firma, URL, parser della lista file, formattazione di date e dimensioni). Non c'era una T800E collegata, quindi restano da verificare sul telefono:

- associazione reale (BindByBanya + pressione del tasto power entro 30 secondi)
- binding della rete Wi-Fi con i dati mobili accesi
- elenco, download ed eliminazione dei file sulla microSD
- pause della registrazione in modalità album e relativa ripresa
- tempi e stabilità dei file video grandi
- comportamento su GrapheneOS / Pixel e su telefoni con meno memoria

Se l'associazione o la lista falliscono, il primo controllo è essere collegati al Wi-Fi `70mai_T800E_xxxx` e avere accettato che la rete è senza internet.

## 0.1.1 — collegamento Wi-Fi e diagnostica

Su un telefono Android (GrapheneOS, dati mobili accesi) la 0.1.0 rispondeva «Non raggiungo la dashcam» anche se il telefono era già collegato al Wi-Fi della T800E e il permesso Rete era attivo.

Causa più probabile: l'hotspot della dashcam non ha internet, quindi Android tiene attivi i dati mobili e il traffico HTTP verso `192.168.0.1` finiva sul 4G. Il trasporto della libreria, se il binding non riusciva o il tentativo falliva, ripiegava sul client OkHttp predefinito (rete predefinita = cellulare).

Interventi:

- Nuovo `CameraNetwork` / `CameraHttpTransport` nell'app: `requestNetwork` per il Wi-Fi anche senza capacità INTERNET/VALIDATED, scorrimento di `allNetworks`, `bindProcessToNetwork` e `socketFactory`, con ripiego su `network.openConnection`. Nessun fallback sulla rete cellulare.
- Indirizzo della camera: prima il campo Avanzate, poi il gateway letto da `LinkProperties` (DHCP e rotte), poi gli indirizzi presenti nella libreria/sample (`192.168.0.1`, `192.168.1.1`, `192.168.43.1`, `10.0.0.1`). `192.168.169.1` non compare nelle fonti e non è stato aggiunto.
- Timeout di connessione portato a 20 secondi (8 secondi per la sonda iniziale).
- Sezione Diagnostica con pulsante Copia (SSID solo se il sistema lo rende disponibile, senza richiedere la posizione).
- `CHANGE_NETWORK_STATE` per `requestNetwork`. `NEARBY_WIFI_DEVICES` è opzionale, solo per mostrare il nome della rete. `ACCESS_LOCAL_NETWORK` è dichiarato per Android 17+, ma con `targetSdk` 35 non è ancora obbligatorio.
- Per permettere l'HTTP verso un gateway rilevato automaticamente (non solo `192.168.0.1`), il `network_security_config` consente il cleartext in generale. L'app non fa richieste verso internet e il traffico è vincolato al Wi-Fi della camera.

Resta da verificare sulla T800E vera: binding con 4G acceso, eventuale indirizzo del gateway diverso da `192.168.0.1`, e i download dei file grandi.

## 0.1.2 — perché non partiva nessuna richiesta HTTP

Test della 0.1.1 su un telefono Android (GrapheneOS, Android 17 / SDK 37, dati mobili accesi): Wi-Fi trovato, gateway `192.168.0.1`, binding attivo, ma la diagnostica diceva «Indirizzi provati: 192.168.0.1, 192.168.1.1, 192.168.43.1, 10.0.0.1 — Nessun tentativo HTTP registrato».

Cause trovate nel codice:

1. **Sonda bloccante.** Prima di associare, `findReachableHost` faceva `GET http://IP/` con il client OkHttp dei download (`readTimeout` 5 minuti, `retryOnConnectionFailure`), poi ripeteva la richiesta con `network.openConnection` (30 s) e infine chiamava `BindByBanya.cgi` senza parametri. Se la camera accetta la connessione ma non risponde a `/` (comune sui server CGI delle dashcam), ogni indirizzo poteva tenere l'app ferma per minuti. Un tentativo viene scritto solo quando finisce, quindi nel frattempo non c'era niente da mostrare.
2. **Diagnostica non collegata al client in tempo reale.** Il testo veniva costruito una volta subito dopo il rilevamento del Wi-Fi (con gli indirizzi *candidati* etichettati come «provati» e la lista tentativi ancora vuota) e poi soltanto alla fine della sonda. Il testo copiato durante l'attesa era quindi una fotografia di prima di qualsiasi richiesta.
3. **Tentativi cancellati.** `onResume` chiama `refreshDiagnostics`, che svuotava i tentativi registrati: uscendo e rientrando nell'app (impostazioni Wi-Fi, chat) si perdeva il registro dell'ultima associazione.

Altre ipotesi controllate e scartate: il cleartext è permesso (`base-config cleartextTrafficPermitted="true"`); non c'è nessun `InetAddress.isReachable`/ICMP; la libreria usa solo il nostro `HttpTransport` (nessuna socket propria, `AndroidNetworkTransport` non è usato dall'app). Con `targetSdk` 35 il permesso `ACCESS_LOCAL_NETWORK` di Android 17 è concesso insieme a `INTERNET`, ma ora viene mostrato nella diagnostica e richiesto se risulta negato (se mancasse, i pacchetti verso la LAN vengono scartati in silenzio e si vedrebbero solo timeout).

Interventi:

- Sonda nuova: connessione TCP alla porta 80 di ogni candidato tramite `network.socketFactory` (3 s), poi sul primo che accetta `GET /` e `getfilecount.cgi` non firmato (sola lettura, 4 s connessione / 5 s risposta), solo per registrare come risponde il server. Se nessun indirizzo accetta TCP, un `GET /` di controllo sul primo candidato. Non si chiama più `BindByBanya.cgi` senza parametri.
- Timeout per tipo di chiamata: CGI 8 s / 15 s, download 10 s / 5 min, `retryOnConnectionFailure` disattivato. Il ripiego su `network.openConnection` si usa solo se OkHttp non ha ricevuto alcuna risposta HTTP.
- Ogni tentativo registra ora, metodo (`CONNECT`, `GET`, `HEAD`), URL, percorso (`okhttp+socketFactory`, `network.openConnection`, `TCP socketFactory`), rete usata (tipo, `netId`, se il processo è vincolato a quella rete), esito (codice HTTP con estratto del corpo, oppure classe ed eccezione completa) e durata in ms. Le eccezioni vengono catturate come `Throwable`.
- Il registro è un `StateFlow`: la diagnostica si aggiorna a ogni tentativo e mostra la «Fase» corrente. Righe «Indirizzi candidati» e «Indirizzi contattati» separate. Elenco di tutte le reti con trasporti, IPv4, interfaccia e flag VPN. Massimo 150 tentativi (i primi 40 e gli ultimi, durante il polling di `UserconfirmByBanya`).
- `refreshDiagnostics` non svuota più i tentativi; viene annullata quando parte un'associazione.

Verifica: test unitari dell'app (28) e della libreria (16) passano. Un tentativo di prova sull'emulatore con una finta dashcam non è andato a buon fine (l'emulatore non si avvia su questa macchina), quindi il comportamento va confermato sulla T800E.
