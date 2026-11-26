# Changelog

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
