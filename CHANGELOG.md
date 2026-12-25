# Changelog

## 0.1.11

- **Indietro**: il gesto/tasto «Indietro» di sistema ora torna alla schermata precedente invece di chiudere l'app. Riproduzione → Video; Video, Live, Impostazioni → Home; Importazione → schermata da cui è stata aperta (Impostazioni o Connessione). Solo dalla Home (o dalla Connessione) «Indietro» esce dall'app.
- Riproduzione e Live: la freccia in alto a sinistra finiva sotto la barra di stato (edge-to-edge), quindi i tocchi non la raggiungevano. Ora l'intestazione rispetta la barra di stato, la freccia ha un'area di tocco di 48 dp e il nome del file è su una riga con puntini, senza sovrapporsi alla freccia. Anche Connessione e Importazione rispettano la barra di stato.
- Tornando indietro dalla riproduzione il lettore viene rilasciato; tornando da Video alla Home la modalità album viene chiusa, salvo download in corso.
- Notifica di download: ora riapre l'app esistente (singleTop) e ha un'azione «Annulla» / «Annulla coda».
- **Selezione multipla**: nella schermata Video (sia Cartelle sia Timeline) c'è «Seleziona». In modalità selezione compaiono le caselle; i file già scaricati sono disattivati e segnati «Scaricato». «Seleziona tutti» / «Deseleziona tutti» vale per la vista o cartella corrente ed esclude i file già scaricati. In basso «Annulla» e «Scarica (N)». «Indietro» di sistema e la ✕ in alto escono prima dalla selezione.
- **Coda di download**: i file selezionati vengono scaricati uno dopo l'altro. Avanzamento «Download 2/5: nome…» nell'app e nella notifica; «Annulla coda» ferma il file corrente e quelli rimasti. I file già scaricati vengono saltati, ogni file completato diventa subito «Scaricato» e la modalità album resta attiva finché la coda è in corso.
- Nuovi test JVM per la navigazione indietro e per selezione/coda.

## 0.1.10

- Video: ora compaiono anche le riprese di interno e retro. L'app ufficiale chiede alla T800E elenchi separati per ottica (`getfilelist.cgi -type=`): Normali 4/18/8, Eventi 1/16/6, Parcheggio 2/17/7, Time-lapse 5/19/9, Foto 3/21/14 (fronte/interno/retro). Prima si chiedevano solo i tipi 0–3, che restituiscono la frontale. In più, se una voce frontale indica `cabin`/`rear` = 1, vengono ricavati i file interno (`Cabin`, `C.MP4`) e retro (`Rear`, `R.MP4`) come fa l'app ufficiale. Tutti i risultati vengono uniti senza duplicati e ogni richiesta è registrata nella diagnostica.
- Nuovo «Riproduci»: riproduce in streaming dalla dashcam (HTTP progressivo, con avanzamento nella barra) senza scaricare. È separato da «Scarica».
- Se un video è già scaricato, «Riproduci» apre il file sul telefono e al posto di «Scarica» compare «Scaricato» (prima lo riscaricava).
- Ogni riga di una ripresa mostra Fronte / Interno / Retro con i pulsanti «Riproduci» e «Scarica».
- Test JVM per i tipi per ottica, i file derivati e il raggruppamento.

## 0.1.9

- Live: probabile causa del fallimento trovata. Dopo la connessione l'app leggeva subito l'elenco dei file, e la libreria chiama `setaccessalbum.cgi` (modalità album) prima di ogni elenco: in quella modalità la dashcam ferma diretta e registrazione. Ora i file si leggono solo entrando in «Video»; uscendo da Video la modalità album viene chiusa; entrando in «Live» l'app manda `setaccessalbum -enable=1` (come l'app ufficiale uscendo dall'album) e registra di nuovo il telefono prima di avviare il lettore.
- Lettore: catena di tentativi UDP (trasporto predefinito dell'app ufficiale) → RTP su TCP → RTP su TCP con socketFactory della camera, 12 s ciascuno; ogni errore viene registrato con tutte le cause.
- Live: pulsante «Dettagli» con il log completo, «Sonda RTSP» e «Copia diagnostica».
- Impostazioni: nuova «Diagnostica diretta» con sonda RTSP completa (OPTIONS, DESCRIBE con SDP intero, SETUP+PLAY via TCP con conteggio dei byte e via UDP con conteggio dei pacchetti RTP); il «Copia» della diagnostica include anche il log della diretta.
- Nuovi test JVM: lettura SDP (codec e URL di controllo) e catena dei tentativi/cause d'errore.

## 0.1.8

- **Corretto**: «Riprova a collegarti» non faceva nulla. Causa: nella 0.1.7 il collegamento automatico e il pulsante si fermavano in silenzio se sul telefono c'era già una chiave di sessione salvata (sempre vero dopo aver usato la 0.1.6). Ora ogni tentativo rifà SecretKeyConfirm, a prescindere dal vecchio token.
- La Home si apre solo dopo una connessione riuscita (SecretKeyConfirm ok). «Indietro» dall'importazione non porta più a una Home scollegata.
- Dopo «Salva abbinamento» parte subito la connessione.
- Schermata di connessione con avanzamento passo-passo (1/4 Wi-Fi, 2/4 dashcam sulla rete, 3/4 scambio chiavi, 4/4 registrazione), errore chiaro in italiano, diagnostica visibile e pulsante «Copia diagnostica». Timeout complessivo di 75 s: un tentativo non resta mai appeso.
- Se il permesso «Dispositivi nelle vicinanze» è negato, lo dice esplicitamente invece di andare in timeout.
- Al ritorno in primo piano, se l'ultimo tentativo era fallito, riprova da solo.
- Live: socket RTSP aperti esplicitamente sulla rete Wi-Fi della camera (socketFactory) con RTP su TCP; se la diretta non parte entro 15 s compare un messaggio con «Riprova». Errori del lettore mostrati a schermo.

## 0.1.7

- UI ridisegnata. All'avvio l'app prova a collegarsi da sola se c'è un abbinamento importato: schermata «Connessione alla dashcam…» pulita, richiesta anticipata del permesso «Dispositivi nelle vicinanze» (rete locale) con una riga di spiegazione, e in caso di errore messaggi chiari in italiano con un pulsante «Riprova». Senza abbinamento porta direttamente a «Importa abbinamento».
- Nuova Home con due grandi sezioni: «Live» e «Video». L'ingranaggio in alto a destra apre «Impostazioni».
- «Live»: lettore RTSP reale (androidx media3 ExoPlayer + media3-exoplayer-rtsp, Apache-2.0, AndroidX, nessun servizio Google) su `rtsp://192.168.0.1:554/livestream/12`, con selettore ottica Fronte / Interno / Retro. Il cambio invia `setwifistream.cgi -sensor=<0|2|1>` (firmato con la chiave di sessione) e ricarica il flusso. Il traffico passa dal Wi-Fi della dashcam (il processo è vincolato a quella rete). Mappatura sensore 1=retro / 2=interno «da verificare» sul campo (vedi note); 0=fronte è certo.
- «Video»: due modalità.
  - «Cartelle»: le categorie (Normali / Eventi / Parcheggio / Foto) con **una scheda per ripresa**; ogni scheda mostra le ottiche disponibili come chip Fronte / Interno / Retro, ciascuno scaricabile singolarmente.
  - «Timeline»: tutte le riprese di tutte le cartelle unite e ordinate nel tempo, raggruppate per giorno (le più recenti in alto), con gli eventi evidenziati (badge «Eventi» sul giorno e scheda colorata), le ottiche disponibili per ogni ripresa e il download toccando il chip.
- I video scaricati vanno ora in `Movies/70mai Libera` (le foto/altro in `Download/70mai Libera`) tramite MediaStore. Logica di download invariata (servizio in foreground, un file alla volta).
- Diagnostica, importazione abbinamento e reset/scollega spostati nella schermata «Impostazioni».
- Nuovi test JVM: raggruppamento dei file per ottica (suffisso F/C/R/B del nome e token Front/Cabin/Rear/Back del percorso; tre ottiche in un'unica ripresa) e costruzione della Timeline (unione, ordinamento, raggruppamento per giorno, evidenza eventi, deduplica). Nessun segreto reale nei test o nel repository.

## 0.1.6

- Nuova schermata «Importa abbinamento»: si incollano i dati dell'abbinamento già fatto con l'app ufficiale (USER_ID, WIFI_PUBLIC_KEY, SSID, password dell'hotspot e, opzionali, BT_AES_KEY e BT_MAC). Si può anche incollare una sola riga `USER_ID|WIFI_PUBLIC_KEY|SSID|PASSWORD` prodotta da una query su `DashCam_db`. I dati vengono validati (USER_ID solo cifre, chiave RSA X.509 leggibile) e salvati cifrati con una chiave AES-GCM del Keystore Android, nelle preferenze private dell'app. Nessuna libreria Google/Tink.
- Riconnessione della T800E via Wi-Fi senza BindByBanya né cloud: nuovo pulsante «Collega (chiave importata)». L'app esegue `SecretKeyConfirm.cgi` come l'app ufficiale (chiave AES casuale a ogni connessione, cifrata con la WIFI_PUBLIC_KEY RSA a blocchi, `user=<USER_ID>,source=wifi,aeskey=…,ts=…`), ricava la chiave di sessione (connectKey) dal Token (AES/CBC, IV 00..0F) e la usa per firmare i comandi successivi.
- Firma dei comandi allineata all'app ufficiale: `-source=wifi` viene inserito prima di `-timestamp` nella stringa firmata e nell'URL (`md5(cgi?…&-source=wifi&-timestamp=…<connectKey>)`).
- L'USER_ID usato è quello importato (niente più identificativo casuale di 7 cifre per questo percorso).
- Messaggi di errore chiari in italiano con il ResultCode grezzo della dashcam (es. USER_ID non combaciante, chiave non più valida), per la diagnostica.
- Selettore fotocamera in diretta (T800E a 3 ottiche): Frontale / Interna / Posteriore. Il cambio invia `setwifistream.cgi?&-sensor=<0|1|2>` (firmata con la connectKey) e poi prova la diretta su `rtsp://<host>:554/livestream/12`, l'unico URL RTSP della T800E (il sensore attivo si sceglie con quella cgi, non con un URL diverso). Mappatura 1=posteriore / 2=interna marcata «DA VERIFICARE» nell'app e nelle note, perché i comandi dell'anteprima non erano nei logcat.
- Test JVM aggiunti: cifratura RSA a blocchi (round-trip con coppia di chiavi generata nel test), decifratura AES del Token, generazione della stringa di firma, validazione e parsing dell'import. Nessun segreto reale nei test o nel repository.

## 0.1.5

- Diagnostica: nuovo pulsante «Prova video (RTSP)» e prova automatica dopo un'associazione fallita. L'app parla RTSP in chiaro (senza librerie) con la dashcam su porta 554: manda OPTIONS e poi DESCRIBE su più percorsi noti (tra cui /livestream/12 e /livestream/13 usati dall'app ufficiale) e registra riga di stato, intestazioni (Server, Public, WWW-Authenticate, Content-Base) e un estratto dell'SDP.
- Serve a capire se il video in diretta è raggiungibile senza associazione, dato che la porta 554 della T800E risulta aperta.

## 0.1.4

- Diagnostica: durante la ricerca prova anche le porte 554 (RTSP) e 23 (telnet) della dashcam (solo connessione, nessun dato), per capire se c'è una via ai file quando l'associazione via Wi-Fi è bloccata.
- Nessun cambiamento all'associazione: su T800E resta bloccata finché non si risolve il passaggio Bluetooth (vedi note).

## 0.1.3

- Associazione riscritta seguendo il protocollo documentato: una sola richiesta `BindByBanya` con la firma corretta (verificata sugli esempi pubblici), poi attesa della conferma con `UserconfirmByBanya` ogni secondo, con conto alla rovescia di 30 secondi. Niente più cinque varianti sparate in un decimo di secondo.
- Il Token viene letto anche quando la camera lo mette dentro `Result` (formato reale documentato).
- Richieste con le stesse intestazioni dell'app ufficiale (`_os_`, `_ver_`, `_product_`, `User-Agent: volley/0`) e identificativo utente fisso di 7 cifre.
- Diagnostica: corpo di ogni risposta (anche «corpo vuoto») con Content-Length, Content-Type, Server e Connection; significato dei ResultCode in italiano (-6674, -6677); righe «APP» con le decisioni dell'app e il messaggio mostrato.
- Messaggi di errore corretti: se la dashcam ha risposto, l'app non dice più «Non raggiungo la dashcam» né parla dei dati mobili. Lo stato dei dati mobili si aggiorna dal vivo.

## 0.1.2

- Ricerca della dashcam corretta: prima un collegamento TCP sulla porta 80 (3 secondi per indirizzo), poi richieste HTTP brevi. Prima l'app poteva restare minuti in attesa di una risposta a `GET /` che la camera non dà.
- Timeout brevi per le chiamate CGI (8 s connessione, 15 s risposta); i download mantengono 5 minuti.
- La diagnostica si aggiorna dal vivo e registra ogni tentativo: ora, metodo, URL, rete usata, risultato (codice HTTP o eccezione) e durata. Distingue gli indirizzi candidati da quelli davvero contattati e mostra la fase in corso.
- Tornare nell'app (ad esempio dalle impostazioni o dalla chat) non cancella più i tentativi dell'ultima associazione.
- Su Android 17 la diagnostica mostra il permesso «rete locale»; se manca, l'app lo chiede prima di associare.

## 0.1.1

- L'app associa il traffico al Wi-Fi della dashcam (anche se è senza internet e i dati mobili sono accesi), così le richieste non passano dal 4G.
- Rileva automaticamente il gateway della rete; l'indirizzo 192.168.0.1 resta il valore predefinito, con un campo Avanzate per impostarlo a mano.
- Aggiunta la sezione Diagnostica, con pulsante Copia, per vedere rete, indirizzi provati e errori precisi.
- Messaggi di errore più chiari (Wi-Fi assente, permesso rete bloccato, timeout, associazione rifiutata).

## 0.1.0

- Prima versione: associazione alla 70mai T800E, elenco file per categoria, download in Filmato/70mai o Download/70mai, eliminazione con conferma.
- Interfaccia in italiano, senza servizi Google né tracker.
