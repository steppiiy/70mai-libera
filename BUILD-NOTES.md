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

## 0.1.3 — associazione con la T800E

Prova della 0.1.2 (modalità aereo + Wi-Fi): TCP ok in 55 ms, `GET /` → 403, `getfilecount.cgi` senza firma → `{"ResultCode":"-6677"}`, poi cinque `BindByBanya.cgi` in circa 100 ms, tutti `HTTP 200` con corpo vuoto. La dashcam non ha emesso suoni né chiesto conferma. Sul telefono compariva «Non raggiungo la dashcam… i dati mobili sono accesi», cioè un messaggio sbagliato.

### Cosa dicono le fonti

- alu.dog, «Reverse engineering the 70mai app» (A500S): `BindByBanya.cgi?&-usr=<id utente>&-signkey=md5(<id> + "73VpsAfdety8FDd0")` → `{"ResultCode":"0","Result":{"Token":"…","timestamp":"…"}}`; poi `UserconfirmByBanya.cgi?&-timestamp=<ts>&-signkey=md5(<ts> + sale)` interrogato finché risponde `-6674`, poi `0` dopo la pressione del tasto. Il Token firma le chiamate successive: `md5(query + Token)`.
- XuZhen86/70MaiM300Toolbox, `generatetoken.py` (M300): stesso flusso e stesso sale (`MAGIC_STRING`). Sulla M300 `UserconfirmByBanya` resta in attesa fino alla pressione invece di rispondere subito.
- Issue #1 dello stesso progetto (cattura dell'app ufficiale su A500S, 2024): intestazioni `_os_: Android`, `_ver_: 3.5.4`, `_product_: 70mai`, `User-Agent: volley/0`; server `thttpd/2.29`; `-6674` fino alla conferma.
- dashcamtalk.com, discussione «70mai Pro RTSP stream & photo capture»: `-6677` = errore di autorizzazione (la firma non corrisponde). È quindi normale per la richiesta di prova senza Token.
- Manuale T800 (70mai.my): l'app ufficiale associa la T800 **via Bluetooth** («nell'elenco Bluetooth tocca il nome della dash cam e conferma l'autorizzazione sulla dash cam») e solo dopo passa al Wi-Fi. Per la T800 non esiste una cattura pubblica del flusso HTTP.

Verifica della firma: `md5("1935132" + sale)` = `b2426fa0…` e `md5("1609430587" + sale)` = `6a75e504…`, identici ai valori catturati da alu.dog (test `CameraPairingTest`). Nella 0.1.2 la variante 2 di 5 (`signkey=bc9ebd17…`) era già esattamente quella documentata, e ha ricevuto anch'essa un 200 vuoto. Il formato e la firma quindi non bastano a spiegare il silenzio della T800E.

Difetti della libreria vendorizzata (`Mai70Auth.pair`), ora non più usata per l'associazione: cinque varianti di firma in raffica (quattro non documentate), il Token cercato al primo livello del JSON invece che dentro `Result`, e un corpo vuoto trattato come «nessuna risposta» senza attese.

### Cosa cambia

- Nuovo `CameraPairing` nell'app: una sola `BindByBanya` con la firma documentata e un id utente fisso di 7 cifre (salvato nelle preferenze, come l'id account dell'app ufficiale). Se il corpo è vuoto ripete **la stessa** richiesta ogni 3 secondi per 30 secondi, con conto alla rovescia e il testo «Se suona o chiede conferma, premi il tasto power». Con `ResultCode 0` + Token passa a `UserconfirmByBanya` ogni secondo per 30 secondi («Premi il tasto power sulla dashcam entro 30 secondi»), con un timeout di lettura che copre tutta la finestra (modelli che tengono aperta la richiesta). Con un ResultCode diverso da 0 si ferma e lo spiega.
- Tutte le richieste portano le intestazioni dell'app ufficiale (`_os_`, `_ver_`, `_product_`, `User-Agent: volley/0`).
- Dopo la conferma, il Token viene salvato e si registra il telefono con `client.cgi`.
- Diagnostica: ogni risposta riporta il corpo (oppure «corpo vuoto») con Content-Length, Content-Type, Transfer-Encoding, Server e Connection, più il significato del ResultCode. Le righe `APP:` riportano le decisioni prese («corpo vuoto, ripeto tra 3 s», «interrompo perché…») e il messaggio mostrato all'utente.
- Messaggi: con qualsiasi risposta HTTP dalla camera non compaiono più «Non raggiungo» né i dati mobili. Ogni esito dell'associazione ha un messaggio dedicato. I dati mobili sono letti da una callback sulla rete cellulare, quindi seguono la modalità aereo.

### Se la T800E risponde ancora con un corpo vuoto

L'ipotesi più probabile è che sulla T800 l'autorizzazione iniziale passi dal Bluetooth (come dice il manuale) e che `BindByBanya` via HTTP sia disattivato o richieda un passaggio precedente. Prossimi passi possibili: catturare il traffico dell'app ufficiale (mitmproxy come proxy HTTP del Wi-Fi, come su alu.dog), oppure verificare se la camera era già associata all'app ufficiale e serve scollegarla o ripristinare il Wi-Fi.

## 0.1.3b — perché la T800E non si associa via Wi-Fi: serve il Bluetooth (ricerca)

Prova della 0.1.3 sulla T800E (modalità aereo + Wi-Fi): `BindByBanya.cgi` con la firma corretta e le intestazioni dell'app ufficiale ha risposto **HTTP 200 con corpo vuoto** per 30 secondi (server `thttpd/2.29 23May2018`, `Content-Type: text/plain`), senza mai chiedere conferma sul display. `getfilecount.cgi` senza firma → `{"ResultCode":"-6677"}` (non autorizzato). `GET /` → 403. È stato confermato che la camera **non è mai stata associata all'app ufficiale** (quindi nessun legame residuo).

### Cosa ho esaminato

Ho decompilato l'app ufficiale 70mai con jadx (`com.banyac.midrive.app.intl` 4.5.0, build 275, scaricata da APKPure; APK **non installata né eseguita**). File chiave: `com/banyac/dashcam/ble/*`, `com/banyac/dashcam/ui/activity/bind/ble/BleBindActivity.java`, `s1/c.java`, `com/banyac/dashcam/interactor/hisicardvapi/w0.java`, `com/banyac/dashcam/constants/c.java`. Fonti pubbliche a conferma: alu.dog, XuZhen86/70MaiM300Toolbox (+ issue #1), geo-chen/70mai (CVE-2025-11942), manuale T800 e scheda FCC 2AOK9-T800E (BLE 5.0).

### Il flusso reale dei modelli recenti (T800/T800E, A510, A810, M500, Omni…)

L'associazione **non** è più il vecchio `BindByBanya` via Wi-Fi: quello è il percorso legacy (A500S/M300) e la T800E lo ignora (200 vuoto). I modelli nuovi si associano **prima via Bluetooth LE**, con un challenge-response verificato dal **cloud 70mai**:

1. **BLE GATT.** Servizio `0000FD4E-0000-1000-8000-00805F9B34FB`; caratteristiche `00000001`, `00000002` (scrittura comandi), `00000010`, `00000011` (notifiche) — coppie in `com/banyac/dashcam/ble/g.java`. I pacchetti sono Protocol Buffers (`DashcamProtos.DashcamPacket`, `AuthenticationProtos`).
2. **authSync (packet id 3).** Il telefono manda `SyncInfo` con lo `userId` dell'account 70mai e `AES(btAesKey, userId)`. La camera risponde con un `AuthInfo.encryptData` = **challenge**.
3. **challengeAuth sul cloud.** Il telefono inoltra il challenge al server 70mai: `POST {base}/offlineDeviceApi/V3/challengeAuth` con `deviceId, btMac, wifiMac, ssid, challengeBody` e il token dell'account (`s1/c.java`). Il server risponde con `challengeRespBody`, `btAesKey` e **`wifiPublicKey`** (`AuthChallengeResponse`).
4. **sendAuthResult (packet id 2).** Il telefono rimanda `challengeRespBody` alla camera via BLE; la camera autorizza e salva `btAesKey`/`wifiPublicKey`.
5. **Wi-Fi autenticato.** Sui modelli nuovi la sessione Wi-Fi non usa `BindByBanya` ma `SecretKeyConfirm.cgi` (`constants/c.java`, `interactor/hisicardvapi/w0.java`): il telefono genera una chiave AES-128 casuale, cifra in **RSA/ECB/PKCS1Padding** con la `wifiPublicKey` la stringa `user=<userId>,source=wifi,aeskey=<aeskey>,ts=<ms>`, la invia a `SecretKeyConfirm.cgi` e riceve un `Token` (cifrato AES con quella aeskey). Quel Token firma poi le chiamate.

### Conclusione decisiva

Il segreto che autorizza la camera **sta sui server 70mai**, non nel dispositivo. Nel vecchio protocollo il sale (`73VpsAfdety8FDd0`) era dentro `libbanyackey.so` ed era replicabile offline; qui no: il `challengeRespBody` e la `wifiPublicKey` arrivano dal cloud dopo il login con un account 70mai. Senza quel giro (account + `challengeAuth`), la T800E risponde con corpo vuoto a `BindByBanya` e con `-6677` alle chiamate firmate. Un ripristino di fabbrica **non** aiuta, perché non è un legame residuo: è il meccanismo stesso.

### Fattibilità in «70mai Libera» (senza librerie Google)

- Crittografia e BLE: fattibili con le sole API standard. `javax.crypto`/`java.security` coprono RSA e AES; `android.bluetooth.BluetoothGatt` copre il BLE; i protobuf si possono generare o scrivere a mano. Nessuna libreria Google necessaria.
- **Ostacolo insormontabile offline:** il passo 3 richiede un account 70mai e una chiamata al loro cloud, la cui risposta non è calcolabile sul telefono. Quindi «associazione 70mai-free» della T800E **non è realizzabile** replicando il protocollo. Stima solo per BLE+crypto+protobuf: ~2–4 giorni; ma non porterebbe comunque all'associazione senza il cloud.

### Alternative senza associazione

- **RTSP (porta 554)** e **telnet (porta 23)**: su alcuni modelli più vecchi/altri firmware sono aperti senza associazione (geo-chen, CVE-2025-11942, M300/Omni). Sulla T800E il web su :80 è bloccato (403 / -6677), quindi è incerto. Per questo la 0.1.3b aggiunge una **sonda diagnostica** che prova le porte 554 e 23 (solo connessione TCP, nessun dato) e le registra: se 554 risponde, i file/lo streaming potrebbero essere raggiungibili senza associarsi.
- **File via HTTP non firmati** (`/sd/`, directory listing): disabilitati sulla T800E (403).

### Prossimo passo consigliato

1. Con la 0.1.3b, rifare la prova e guardare in Diagnostica le righe `CONNECT tcp://192.168.0.1:554` e `:23`. Se **554 = connesso**, vale la pena tentare RTSP (`rtsp://192.168.0.1:554/…`) per vedere il live; se **23 = connesso**, c'è una via telnet (invasiva, dipende dal modello).
2. Se entrambe sono chiuse, l'unica strada per l'associazione resta il Bluetooth con il cloud 70mai: o si accetta una prima associazione con l'app ufficiale (che richiede un account) e poi si studia se riusare `wifiPublicKey`+`userId` per `SecretKeyConfirm.cgi` dalla nostra app, oppure si rinuncia all'obiettivo «senza app ufficiale» per la T800E.

Materiali di analisi non inclusi nel repository.

## 0.1.5 — RTSP: cosa dice l'app ufficiale e sonda diagnostica

Prova della 0.1.4 sulla T800E: porta **554 aperta** (connessa in 9 ms), porta **23 (telnet) rifiutata** (ECONNREFUSED). La porta 80 resta bloccata (403 su `/`, `-6677` sulle cgi non firmate, `BindByBanya` 200 vuoto). Quindi l'unica porta non-HTTP aperta è l'RTSP.

### Cosa rivela l'app ufficiale sull'RTSP (decompilata)

- L'unico URL RTSP nel codice è `rtsp://192.168.0.1:554/livestream/12` (`com/banyac/midrive/app/debug/e.java`, e `constants/c.w2()`): **flusso principale** `:554/livestream/12`, **flusso secondario** `:554/livestream/13`. L'host viene da `u.k()` (l'IP della camera).
- **Nessun token né autenticazione nell'URL**: l'app passa l'URL così com'è al player (ijkplayer, `RtspMediaController`). Durante la guida iniziale (controllo angolo camera, `firstguide/Fragment/g0.java`) apre direttamente `c.v2()` = `rtsp://192.168.0.1:554/livestream/12`.
- L'RTSP è **solo diretta**: i file registrati si scaricano via HTTP (cgi), non via RTSP. Non esistono URL RTSP con percorso di file.
- Esistono però cgi di contorno — `getstreamlicensed.cgi`, `setwifistream.cgi`, `setremoteliveenable.cgi` (`constants/c.java`) — che potrebbero dover abilitare o licenziare lo streaming **prima** della diretta. Sono richieste **firmate**, quindi richiederebbero il token di sessione (cioè l'associazione). Non è certo che la T800E serva l'RTSP senza una di queste: lo dirà la sonda.

### Sonda aggiunta (0.1.5)

`CameraRtsp` parla RTSP 1.0 in chiaro (RFC 2326) su una socket legata al Wi-Fi della camera, senza librerie esterne:
- `OPTIONS rtsp://ip:554/` una volta (per leggere `Server` e i metodi in `Public`).
- `DESCRIBE` con `Accept: application/sdp` su un elenco di percorsi 70mai/HiSilicon/Novatek: `/livestream/12`, `/livestream/13`, `/livestream/11`, `/liveRTSP/av4`, `/`, `/live`, `/stream`, `/main`, `/sub`, `/ch0`, `/cam1/h264`, `/h264`, `/media/stream1`.
- Per ogni richiesta registra riga di stato, intestazioni utili (`Server`, `Public`, `WWW-Authenticate`, `Content-Base`, `Content-Type`, `Content-Length`) e fino a ~1500 caratteri dell'SDP. Si ferma al primo `DESCRIBE` con 200, ma tiene quanto già registrato. Timeout brevi (3 s connessione, 5 s lettura).
- Si avvia da sola dopo un'associazione fallita (la porta 554 è aperta) e da un pulsante «Prova video (RTSP)» in Diagnostica.

Interpretazione attesa dei risultati:
- **DESCRIBE 200 + SDP con `m=video`**: il flusso è raggiungibile senza associazione; varrebbe la pena implementare un player RTSP (prossimo passo, non in questa versione).
- **401/403 con `WWW-Authenticate`**: l'RTSP richiede autenticazione → serve comunque passare dall'associazione/Bluetooth.
- **454/455/4xx senza SDP**: il server c'è ma vuole prima un `setwifistream.cgi`/`getstreamlicensed.cgi` firmato → serve il token.
- **Nessuna risposta**: l'RTSP è aperto solo a livello TCP ma non serve flussi in questo stato.

Non è stato implementato alcun player: la 0.1.5 raccoglie solo la diagnostica.

## 0.1.6 — riconnessione T800E con SecretKeyConfirm e import dell'abbinamento

Obiettivo: usare la T800E da un telefono Android (GrapheneOS) senza l'app ufficiale, riusando l'abbinamento già fatto (via BLE+cloud) una volta sola. Riconnessione confermata dai log reali del 2 dic 2026 (hotspot `70mai_T800E_xxxx`, gateway 192.168.0.1, telefono 192.168.0.20, RTSP `rtsp://192.168.0.1:554/livestream/12`, firmware 1.2.67ww, `WIFI_PUBLIC_KEY` base64 X.509 RSA 1024 bit da 216 caratteri, `BT_AES_KEY` 32 caratteri, `USER_ID` numerico a 7 cifre).

### Protocollo (dai sorgenti jadx)

Verificato su `com/banyac/dashcam/interactor/hisicardvapi/w0.java` (`G`/`H`/`x`), `constants/c.java` (`h0`, `d`, inner `b`/`C0517c`, `d`), `com/xiaomi/common/util/DeviceAesCrypt.java` e `ByteUtil.java`:

- **AES key di sessione**: 16 byte casuali → 32 hex **maiuscoli** (`%02X`).
- **Plaintext**: `user=<USER_ID>,source=wifi,aeskey=<HEX>,ts=<System.currentTimeMillis()>`.
- **RSA**: `RSA/ECB/PKCS1Padding`, chiave `X509EncodedKeySpec(base64decode(WIFI_PUBLIC_KEY))`, blocchi da **117 byte**, concatenati, Base64 **NO_WRAP**.
- **Richiesta**: `GET /cgi-bin/SecretKeyConfirm.cgi?&-secretbody=<urlencode(base64), + → %20>` — **senza firma, senza timestamp, senza -source**.
- **Risposta**: `{"ResultCode":"0","Result":{"Token":"<base64>"}}`. Il `Token` sta annidato dentro `Result` (vedi `d5.onResponse` → `optString("Result")` → `w0.x`).
- **connectKey**: `AES/CBC/PKCS5Padding` decrypt, chiave = hex(aeskey)→16 byte, IV = `00 01 … 0F`, dati = base64decode(Token). Il testo risultante è la connectKey, usata come `token` di firma.
- **Firma dei comandi**: `md5("<cgi>?" + "&-k1=v1&-k2=v2" + "&-source=wifi" + "&-timestamp=<sec>" + connectKey)`, valori **non** url-encodati nella stringa firmata; ordine: parametri, poi `source`, poi `timestamp`, poi `signkey`. Mappatura ResultCode della camera: `-6677 → -3`, `-6800 → -9`.

### Modifiche al codice

- `net/MaiSecretKey.kt` (nuovo): crypto puro con solo `java.security`/`javax.crypto` e `java.util.Base64` (niente `android.util.Base64` così gira nei test JVM; niente Tink/Play Services). AES key hex, plaintext, RSA a blocchi, URL SecretKeyConfirm, parse Token/ResultCode, decrypt AES. Helper `encryptTokenForTest` solo per i test.
- `net/CameraPairing.kt`: aggiunto `secretKeyConnect(publicKeyB64)` (e `secretKeyUrl`) che sostituisce BindByBanya per la T800E; nuovi esiti `SECRET_*`. La connectKey viene restituita come `Outcome.Success.token`.
- `Mai70Protocol.buildCgiUrl` (`third_party`): nuovo `injectSourceWifi(...)` che inserisce `-source=wifi` subito prima di `-timestamp` nella stringa firmata **e** nell'URL (solo sulle chiamate firmate che hanno già il timestamp; `SecretKeyConfirm` è non firmata e non passa di qui). Parametro `addSourceWifi` (default `true`). I test senza timestamp (register) restano invariati.
- `data/ImportedPairing.kt` (nuovo): modello + `ImportValidation` puro (USER_ID solo cifre, chiave RSA X.509 valida, parsing della riga `USER_ID|WIFI_PUBLIC_KEY|SSID|WIFI_PWD`).
- `data/ImportedPairingStore.kt` (nuovo): salvataggio cifrato con chiave AES-256-GCM nel **AndroidKeyStore** di sistema, nelle prefs private (`base64(iv):base64(ciphertext)`), senza librerie esterne.
- `data/PrefsTokenStore.kt`: aggiunto `setPairingUserId(...)`; il percorso SecretKeyConfirm usa l'USER_ID importato (niente id casuale a 7 cifre).
- `ui/ImportScreen.kt` (nuovo) + voci in `ConnectScreen`/`MainActivity`/`MainViewModel`: schermata «Importa abbinamento» e pulsante «Collega (chiave importata)». Dopo la connessione: `client.register(<ip telefono>)` → `getFileCounts`/`listFiles` (come 0.1.5) e, in caso di errore, sonda RTSP di diagnostica. Messaggi in italiano con il ResultCode grezzo.

### Dati necessari e comando sqlite3

Dal `DashCam_db` (tabella `device` unita a `deviceInfo` su `DEVICE_ID`):

```bash
sqlite3 -noheader -separator '|' DashCam_db \
  "select d.USER_ID, d.WIFI_PUBLIC_KEY, i.SSID, i.WIFI_PWD
     from device d
     join deviceInfo i on i.DEVICE_ID = d.DEVICE_ID;"
```

→ riga `USER_ID|WIFI_PUBLIC_KEY|SSID|PASSWORD` da incollare in «Importa abbinamento».

### Non ancora provato su dashcam vera

Le chiamate CGI dell'anteprima non erano nei logcat, quindi i formati esatti vengono dai sorgenti jadx. Da verificare sulla T800E:
- che `SecretKeyConfirm` risponda con `ResultCode 0` e un `Token` da un telefono diverso (USER_ID in chiaro accettato se combacia con l'account);
- quali cgi precedono l'RTSP (p.es. `getstreamlicensed.cgi`/`setwifistream.cgi`) e se l'anteprima richiede una di queste;
- che la firma con `-source=wifi` + connectKey sia accettata da `getfilecount`/`getfilelist`;
- stabilità dell'hotspot (se si spegne serve la fase BLE con `BT_AES_KEY`, non ancora implementata).

### 0.1.6b — diretta a 3 fotocamere (selettore camera)

Scoperta chiave per la T800E: è la classe `Mai5400HisiDashCamIntl` (config `DR5400`, plugin `"Mai5400DashCamIntl"`, SSID `70mai_T800E_`) e supporta 3 ottiche (`supportInsideCamera`/`supportRearCamera` = true).

Il cambio di fotocamera **non** è un URL RTSP diverso: l'app invia una cgi firmata `setwifistream.cgi?&-sensor=<0|1|2>` (0 frontale, 1 posteriore, 2 interna) e poi ricarica lo stesso flusso. La T800E usa **sempre** `rtsp://<host>:554/livestream/12`; `/livestream/13` è riservato ai modelli 6800/6500 (funzione `M2` in `constants/c.java`), tra cui la T800E non rientra.

Evidenze (classe/metodo nell'app ufficiale):
- `com/banyac/dashcam/Mai5400HisiDashCamIntl.java`: `getWifiSSidPrefixs` → `70mai_T800E_`; `supportInsideCamera()` (riga 249), `supportRearCamera()` (riga 289), `getConfigKey()`=`DR5400`, `getPlugin()`=`"Mai5400DashCamIntl"`.
- `com/banyac/dashcam/constants/c.java#G1()` (riga 919): `setwifistream.cgi` + param `sensor` (firmata).
- `com/banyac/dashcam/interactor/hisicardvapi/b4.java#F()` → `manager/y.java#v()/n()` → `ui/presenter/impl/HisiMainLoadCommonRearPres.java#q2()` (requestToggleCamera) e `e2()` (valori sensor 0/1/2).
- `com/banyac/dashcam/constants/c.java#w2()` (righe 1667-1676) + `M2()` (righe 1054-1066): `/livestream/12` vs `/13` solo per 6800/6500.

Implementazione: `net/Mai70LiveStream.kt` (enum `CameraChannel` FRONT/REAR/INSIDE con i rispettivi `sensor`, `switchCgiUrl` firmata, `rtspUrl` = `/livestream/12`). Selettore «Frontale / Interna / Posteriore» nella sezione Diagnostica (accanto a «Prova video (RTSP)»): invia `setwifistream` con la connectKey di sessione e poi la sonda RTSP. Nell'UI e nelle note l'abbinamento 1↔posteriore / 2↔interna è marcato **DA VERIFICARE** (0↔frontale è certo); i cgi dell'anteprima non erano nei logcat. Test JVM in `Mai70LiveStreamTest` (mappatura sensori, URL `/livestream/12`, firma di `setwifistream` con `-sensor`/`-source=wifi`/`-timestamp`/connectKey).

## 0.1.7 — UI ridisegnata, lettore RTSP, Timeline

versionCode 8, versionName `0.1.7-debug`.

### Navigazione
Nuova macchina a stati (`Screen`): `Connecting` → `Home` → {`Live`, `Video`, `Settings`}, più `Import`. All'avvio, se esiste un abbinamento importato, si entra in `Connecting` e la schermata tenta `connectImported()` una sola volta (il permesso di rete locale è chiesto prima, in `MainActivity.connectWithLocalNetworkCheck()`). Senza abbinamento si va a `Import`. In caso d'errore c'è un pulsante «Riprova». Diagnostica, import e reset/scollega sono stati spostati da `ConnectScreen`/`FileListScreen` (rimossi) alla nuova `SettingsScreen`.

### Permesso di rete locale (campo, 0.1.6)
Su un telefono Android (GrapheneOS, no Play Services) la 0.1.6 falliva con timeout TCP finché il permesso «Dispositivi nelle vicinanze» (rete locale) era negato; concedendolo, import+connessione+download funzionavano. Per questo la 0.1.7 lo richiede **in anticipo** all'avvio, con una riga di spiegazione. Il permesso Sensori non viene richiesto.

### Lettore in diretta — scelta libreria
Scelto **androidx media3 ExoPlayer** con **media3-exoplayer-rtsp** (+ media3-ui), versione 1.4.1. Motivazioni: è AndroidX puro, licenza Apache-2.0, **nessun servizio o libreria Google Play**, e supporta RTSP nativamente (nessun binario nativo come LibVLC). `RtspMediaSource.Factory().setForceUseRtpTcp(true)` forza RTP su TCP (più affidabile dietro NAT dell'hotspot). Il traffico esce dal Wi-Fi della dashcam perché il processo è vincolato a quella rete (`bindProcessToNetwork` in `CameraNetwork`), quindi non serve un socketFactory custom nel player. Niente androidx.security-crypto/Tink.

**Impatto sulle dimensioni**: APK da ~9,1 MB (0.1.6) a ~12,5 MB (0.1.7), +~3,4 MB per media3. Ampiamente sotto il limite di 25 MB.

Nota compilazione: su questa toolchain `TopAppBar` dava un errore di opt-in sperimentale solo in `LiveScreen` quando combinato con `@OptIn(UnstableApi::class, …)`; risolto togliendo Scaffold/TopAppBar da `LiveScreen` e usando una semplice intestazione `Row`. Le altre schermate usano Scaffold+TopAppBar normalmente.

### Raggruppamento file per ottica (prove da jadx)
Da `model/hisi/HisiFileNode.java`: ogni registrazione è un nodo con i membri `master` (frontale), `cabin` (interna) e `rear` (posteriore). Da `constants/c.java`: i nomi file portano il suffisso d'ottica prima dell'estensione — `…F.MP4` (fronte), `…C.MP4` (interno/cabin), `…R.MP4` e `…B.MP4` (retro/back); le cartelle usano i token `Front`/`Cabin`/`Rear`/`Back`. `ClipGrouping` deduce l'ottica prima dal suffisso del nome e, in mancanza, dal percorso, e raggruppa i file piatti della camera per «chiave di ripresa» (nome senza suffisso d'ottica), producendo una `Recording` con una voce per ottica. Le categorie restano quelle della libreria (`Normal`/`Event`/`Parking`/`Photo`/`TimeLapse`).

### Timeline
`Timeline.build()` unisce le `Recording` di tutte le categorie, deduplica per `(categoria, chiave)`, filtra quelle con data nel nome (regex `AAAAMMGG-hhmmss`), raggruppa per giorno (più recenti in alto), ordina le riprese del giorno dal più recente, ed evidenzia i giorni con eventi (`hasEvents`). Le riprese senza data finiscono in una sezione «Senza data» in fondo.

### Mappatura sensori diretta — ancora da verificare sul campo
Invariato dalla 0.1.6: `setwifistream.cgi -sensor=0` = fronte (certo). `1` = retro e `2` = interno sono dedotti dai sorgenti (`HisiMainLoadCommonRearPres.e2()`), **non** confermati sulla camera, perché i comandi dell'anteprima non erano nei logcat. Nell'UI i pulsanti usano le etichette chiare Fronte/Interno/Retro; l'incertezza è annotata qui e nel codice, non mostrata nell'UI.

### Download
Logica invariata (`DownloadService` in foreground, un file alla volta, `MediaStoreWriter`). Cambiata solo la cartella di destinazione: `Movies/70mai Libera` per i video, `Download/70mai Libera` per il resto.

### Test
`ClipGroupingTest` (mappatura suffisso/percorso, tre ottiche in una ripresa, timestamp distinti, default fronte) e `TimelineTest` (unione+raggruppamento per giorno, sezione «Senza data», deduplica). Tutti i test JVM (`:protocol-core:test`, `:app:testDebugUnitTest`) passano. Nessun segreto reale nei test o nel repository.

## 0.1.8 — correzione della connessione silenziosa

### Causa (riscontrata sul campo il 3/12 durante una prova)
Nella 0.1.7 `MainViewModel.autoConnect()` iniziava con
`if (st.pairing || st.connecting || st.hasToken) return`, e anche il `LaunchedEffect` di `ConnectingScreen` richiedeva `!state.hasToken`. `hasToken` è inizializzato da `PrefsTokenStore.hasAnyToken()`, che è vero appena esiste una chiave salvata: la 0.1.6 l'aveva salvata (`saveToken`) alla connessione riuscita del 2/12. Risultato dopo l'aggiornamento: né l'avvio automatico né «Riprova a collegarti» (`connectWithLocalNetworkCheck()` → `autoConnect()`) avviavano `connectImported()`, e non veniva impostato nessun errore. Inoltre `closeImport()` mandava alla Home se `hasToken`, quindi «Indietro»/salvataggio portava a una Home scollegata (`cameraHost` nullo → Live in caricamento infinito, Video vuoto). Nella 0.1.6 non succedeva perché il pulsante «Collega (chiave importata)» chiamava `connectImported()` direttamente, senza quel controllo.

### Correzioni
- Tolto il controllo su `hasToken` da `autoConnect()` e dalla schermata; nuovo stato `connected` (vero solo dopo SecretKeyConfirm + register ok), usato da `goHome()`/`closeImport()`.
- `connectImported()` imposta `pairing/connecting` in modo sincrono (niente doppie partenze), controlla subito il permesso di rete locale (SDK ≥ 37), fasi numerate, watchdog di 75 s che annulla il tentativo e mostra la fase in cui si è fermato.
- `ConnectingScreen`: `LaunchedEffect(state.autoConnectTried)` (si riarma dopo il salvataggio dell'abbinamento o al ritorno in primo piano), diagnostica sempre visibile con «Copia diagnostica», contatore secondi.
- `onResume` → `onForeground()`: riarma il tentativo solo se l'ultimo era fallito e il permesso c'è (niente cicli con la finestra del permesso).
- Live: `RtspMediaSource.Factory().setForceUseRtpTcp(true).setTimeoutMs(8000).setSocketFactory(<rete della camera>)`, timeout di 15 s con messaggio, errore se manca l'host.
- Rimossa `openExistingSession()` (portava alla Home senza connessione; non più usata).

### Limiti
Non provato con la dashcam (nessun accesso fisico). La logica di navigazione è nel ViewModel Android, non coperta da test JVM; i test esistenti (69) passano.

## 0.1.9 — diretta: modalità album, catena UDP/TCP, diagnostica RTSP

### Riscontro sul campo (0.1.8, 5/12)
Connessione OK (SecretKeyConfirm, Home). Live: `ERROR_CODE_IO_UNSPECIFIED` quasi subito, anche dopo «Riprova» e su Interno/Retro. L'app ufficiale il 2/12 mostrava la diretta con IJKPlayer su `rtsp://192.168.0.1:554/livestream/12`.

### Cosa fa l'app ufficiale (jadx)
- URL: `constants/c.v2()` → `w2(true, null)` → `rtsp://<host>:554/livestream/12` (T800E non è in `M2()`, quindi niente `/13`). Nessun URL http/ts né porta 8554 per la diretta principale.
- Sequenza prima della diretta (`ui/presenter/impl/HisiMainLoadSuperPresenter`): `hisicardvapi.a0` (stato SD) → classe interna `k.onResponse` → `t0()` → `hisicardvapi.h.F()` = `getAllMenu.cgi` (`c.E()`, costante `f26373x`) → classe `m.onResponse/a` → `setMediaUrl(s0())` + `load()`. Nessun `startpreview`/`workmodecmd`/`setlivestream`: il cambio ottica usa `setwifistream.cgi -sensor` (`HisiMainLoadCommonRearPres.q2()/e2()`).
- Modalità album: `setaccessalbum.cgi` (`c.X`), `c.Z1(ctx, z)` con il valore del parametro dipende dallo stato richiesto; `manager/c0.g()` → `hisicardvapi/c.H()` entra, `c0.j()` → `c.E()` esce, chiamato da `ui/presenter/impl/k3.onBackPressed()` (uscita dall'album) e `utils/f0.L()`. La nostra libreria (`Mai70Client.prepareCameraAccess`) entra in album prima di `getFileCounts`/`listFiles`, e la 0.1.8 chiamava `refreshFiles()` subito dopo la connessione → **dashcam in modalità album quando si apriva Live** (causa più probabile).
- Lettore: `utils/f0.T0()` sceglie `IjkRtspStreamPlayerFragment` (`viewer/f.c()`); per Mai5400 `rtspLowDelay()==true` → `codecLowDelay`. `setOverTcp()` solo se `f0.o2()`: plugin in {Mai2820, Mai2820Intl, Mai2821Intl} **e** telefono vivo V2458A/V2502A/V2156A → per la T800E **UDP** (default FFmpeg). Opzioni IJK in `IjkVideoView.createPlayer()`: `analyzeduration=1`, `analyzemaxduration=100`, `probesize=200`, `flush_packets=1`, `fast=1`, `packet-buffering=0`, `min-frames=2`, `max_cached_duration=3`, `infbuf=1`, `framedrop=5`, `reconnect=3`, `codec_low_delay=1`, `mediacodec-hevc` se il flusso è H.265 (`f0.p()`: "hevc" per `H265`). Nessun user-agent o timeout RTSP particolare.

### Cosa fa ora la 0.1.9
1. Niente elenco file dopo la connessione; Video rientra in album, uscendo da Video l'album viene chiuso (se non c'è un download in corso).
2. Entrando in Live: `setaccessalbum -enable=1`, `client.cgi register`, poi lettore.
3. Catena media3: UDP (process-bound, come IJK) → TCP → TCP + `setSocketFactory(network.socketFactory)`; `setTimeoutMs(8000)`, 12 s per tentativo, log con la catena completa delle cause (`ErrorChain`). Nota: in media3 il socketFactory vale solo per la connessione RTSP/TCP; l'RTP UDP usa DatagramSocket che segue `bindProcessToNetwork`.
4. Sonda RTSP (`CameraRtsp.liveProbe`): OPTIONS, DESCRIBE con SDP intero (fino a 8 kB, codec e `a=control`), SETUP+PLAY su TCP interleaved (byte e marcatori `$` in 2,5 s) e su UDP (pacchetti RTP ricevuti in 2,5 s), TEARDOWN. Dice se la camera manda davvero dati e con quale codec.

### LibVLC valutato e scartato
`org.videolan.android:libvlc-all:3.6.0`: `libvlc.so` arm64-v8a = 43,2 MB non compressa (~19,5 MB compressa); con AGP gli .so sono non compressi nell'APK → APK oltre 50 MB, anche compresso ~32 MB: sopra il limite di 25 MB. Si riconsidera solo se la sonda dimostra un formato che media3 non gestisce (media3 1.4.1 RTSP supporta H.264, H.265, AAC, ecc.).

### Da verificare sul campo
Che la causa sia davvero la modalità album; quale trasporto funziona; il codec nell'SDP.

## 0.1.10 — file di interno/retro, riproduzione in streaming, file già scaricati

### Elenco per ottica (jadx)
- `ui/presenter/impl/k3.j()`: `l()` = `supportMultiCam()` (default `DashCam` false; la Mai5400 non lo sovrascrive) → ramo `getfilelist.cgi`. Con `supportRearCamera && supportInsideCamera` (Mai5400 righe 249, 289):
  Tutti 10/15/11 · Normali 4/18/8 · Eventi 1/16/6 · Parcheggio 2/17/7 · Time-lapse 5/19/9 · Foto 3/21/14. Schede in `BrowserActivity.l3()`: 0 frontale, 1 interna, 2 posteriore → ordine fronte/interno/retro (sicuro per l'ordine delle schede; i numeri dei tipi vengono dal codice, non da una cattura).
- `interactor/hisicardvapi/r.H(type, start, count, plugin)` → `constants/c.z()` → `getfilelist.cgi?-start=&-end=&-type=`, pagine da 100, start iniziale 1 (`J()` → `H(str, 1, 1, null)`).
- `HisiFileNode`: `cabin`/`rear` = "1" se esistono. `constants/c.B2()`: path `Front`→`Cabin`, nome `F.MP4`→`C.MP4`. `c.x2(node, supportInsideCamera)`: `Front`→`Rear` e `F.MP4`→`R.MP4` se c'è la camera interna, altrimenti `Back`/`B.MP4`. Prefisso `http://<host>/` (`t2()`).
- La nostra libreria chiedeva `-type=0..3` (categorie generiche): la T800E risponde con i file frontali → si vedeva solo il fronte.

Implementazione: `net/T800EListing.kt` (tabella, derivazione, URL) e `net/T800EFileLister.kt` (paginazione, fallback start=0, log per tipo). `refreshFiles` unisce: tipi per ottica + derivati + tipi libreria + `client.listFiles`.

### Riproduzione
- Ufficiale: `constants/c.I2()` / `c.F2()` → `http://<host>/<path>/<name>` (a volte la copia ridotta `/.s_Front/`), riprodotto da IJK in HTTP. Album attivo durante la consultazione (`setaccessalbum -enable=0`), chiuso uscendo (`k3.onBackPressed` → `c0.j()`).
- 0.1.10: `PlaybackScreen` con media3 ExoPlayer + `DefaultHttpDataSource` (progressive, Range/seek). Prima prova i candidati URL con una GET Range 0-63 e sceglie il primo 200/206 non HTML. Se il file è già in MediaStore (`LocalMedia.find`, per nome, anche «nome (1)») riproduce quello locale.
- Album: Video lo attiva; uscendo da Video verso Home viene chiuso se non si sta scaricando; Live lo chiude (`prepareLive`). Dal Player si torna a Video, quindi l'album resta attivo.

### Non verificato senza la dashcam
Numeri dei tipi sulla T800E reale; formato dei nomi (suffisso F/C/R); streaming HTTP e seek; ricerca MediaStore dei file scaricati.

## 0.1.11 — navigazione indietro, selezione multipla e coda di download

- Causa «Indietro» di sistema: nessun `BackHandler`/`onBackPressedCallback`, quindi il sistema chiudeva l'activity. Ora `MainActivity` registra `BackHandler` → `MainViewModel.onSystemBack()`, con la tabella dei genitori in `ui/BackNavigation.kt` (ritorna null per le radici).
- Causa freccia della riproduzione: `PlaybackScreen` (e `LiveScreen`) usavano un'intestazione `Row` senza `statusBarsPadding()`; con targetSdk 35 l'edge-to-edge è obbligatorio e la freccia finiva sotto la barra di stato. Aggiunti `statusBarsPadding()`, `IconButton` 48 dp, titolo con `weight(1f)`, `maxLines = 1`, ellissi.
- Notifica: nessun `contentIntent`; aggiunto `PendingIntent` verso `MainActivity` (SINGLE_TOP | CLEAR_TOP) e `launchMode="singleTop"`.
- Coda: `DownloadService.startBatch` passa gli elenchi come extra; `downloadBatch` scarica in sequenza, stato `Running(…, queueIndex, queueTotal)`, risultato `BatchDone`; `batchDone` (nomi completati) fa ricalcolare «Scaricato» nella lista. Annullamento via `ACTION_CANCEL` (pulsante in app o azione della notifica).
- Selezione: logica pura in `download/SelectionLogic.kt`.
- Test: `BackNavigationTest` (3), `SelectionLogicTest` (3).
