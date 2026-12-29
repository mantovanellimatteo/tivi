<p align="right"><b>🇮🇹 Italiano</b> · <a href="en/sync.md">🇬🇧 English</a></p>

# Come funziona la sincronizzazione

Le TV non si parlano mai direttamente e non c'è un server di TiVì: si scambiano file in una cartella comune, su una share SMB o su Google Drive **(beta)**. Il codice è in [`data/sync`](../app/src/main/java/com/iptvapp/tv/data/sync).

## L'idea

**Ogni TV scrive solo i propri file e legge quelli di tutte.** Due TV non si sovrascrivono mai, quindi non servono blocchi. L'unione si fa in lettura.

```mermaid
flowchart LR
    A[Salotto] -->|scrive i suoi file| C[(Cartella comune)]
    B[Camera] -->|scrive i suoi file| C
    C -->|legge quelli delle altre| A
    C -->|legge quelli delle altre| B
```

## I file

Sulla share, dentro la cartella scelta dall'utente:

| Percorso | Contenuto | Cifrato |
|---|---|---|
| `sync/secure-<id>.json` | Impostazioni della TV, con playlist, chiavi e preferiti | Sì |
| `sync/progress-<id>.json` | Ultimi 3000 punti di visione | **No** (su Drive sì) |
| `cache/<impronta>/meta.json` | Indice dell'ultima copia di playlist o guida | Sì |
| `cache/<impronta>/<data>/*.bin` | Playlist e guida, compresse | Sì |
| `registrazioni/*.ts` e `*.json` | Video registrati e loro scheda | No |

Su Drive ci sono solo i primi due, nella cartella «TiVì», ed entrambi cifrati.

- **Nei file cifrati restano in chiaro** codice e nome della TV e data di scrittura: servono a mostrare l'elenco delle TV anche quando il resto non si legge.
- **Sulla share chi può aprire la cartella può leggere i titoli visti e le registrazioni.** Playlist, password e chiavi no.
- `settings-<id>.json` è il vecchio formato in chiaro: si legge ancora, e ogni TV cancella il proprio appena scrive quello nuovo.

`<id>` è un'impronta SHA-256 dell'identificativo che Android dà alla TV per quest'app. Resta uguale reinstallando TiVì, così la TV non compare due volte.

## Chi vince

**Impostazioni: campo per campo.** Ogni campo ha l'ora della sua ultima modifica (`AppSettings.stamps`). Fra due versioni vince la più recente, separatamente per ogni campo: se una TV cambia il tema e un'altra i gruppi nascosti, restano entrambe le modifiche. Una lista, come i preferiti, è un campo solo: vince tutta la lista più recente, non si uniscono le voci.

**Punti di visione: titolo per titolo.** Vince il più recente.

Le ore sono quelle degli orologi delle TV: un orologio sbagliato può far vincere il valore sbagliato.

I campi sincronizzati sono in `SyncManager.FIELDS`. Un campo nuovo in `AppSettings` **resta locale finché non lo si aggiunge lì**.

## Quando

| Evento | Cosa succede |
|---|---|
| App aperta, poi ogni 5 minuti | Lettura delle altre TV, poi scrittura |
| Impostazione cambiata | Scrittura dopo 2 secondi |
| Durante la visione | Scrittura al massimo ogni 30 secondi |
| App in secondo piano | Scrittura immediata |

**La prima volta si legge prima di scrivere.** Una TV reinstallata altrimenti coprirebbe i propri file con impostazioni vuote; così invece ritrova anche il suo nome.

Se la lettura fallisce l'errore resta visibile, anche se la scrittura dopo riesce: pubblicare i propri dati non vuol dire aver ricevuto quelli degli altri.

## La cifratura

AES-256-GCM, in [`ShareCrypto`](../app/src/main/java/com/iptvapp/tv/data/sync/ShareCrypto.kt). Cambia da dove viene la chiave.

**Share**: si ricava con PBKDF2-HMAC-SHA256 (120.000 iterazioni, sale casuale) da host, porta, share, cartella, utente e password.
- Non c'è un'altra password da scegliere: le TV collegate conoscono già quei dati.
- Le TV devono scriverli allo stesso modo. Nome e indirizzo IP dello stesso NAS danno chiavi diverse.
- Chi conosce quei dati può decifrare. **Con una share aperta agli ospiti, senza password, la cifratura protegge poco**: il resto non è segreto.

**Drive**: la chiave è casuale e sta nelle proprietà private della cartella (`appProperties`), che Google mostra solo a TiVì. La trovano le TV collegate allo stesso account. L'accesso usa il solo permesso `drive.file`: l'app vede unicamente i file che ha creato.

**File grandi**: playlist e guida si cifrano a blocchi di 256 KB, senza tenerle in memoria. Il numero del blocco fa parte del nonce e l'ultimo è autenticato come tale: blocchi scambiati o file troncati non si aprono.

## Scritture sicure

- Sulla share ogni file si scrive con un nome temporaneo e poi si rinomina: chi legge non ne vede mai uno a metà.
- Ogni copia di playlist o guida va in una cartella nuova; si aggiorna l'indice e solo dopo si cancella la vecchia.

## Playlist e guida condivise

La TV che scarica dal fornitore lascia una copia sulla share; le altre la usano se è recente quanto l'intervallo di aggiornamento, o al massimo di mezz'ora se si preme «Aggiorna ora». Se manca, è vecchia o non si apre, si scarica dal fornitore.

## TV dimenticate

Dimenticare una TV cancella i suoi file. Se è ancora in uso li riscrive alla sincronizzazione successiva, senza perdite. Succede in automatico dopo 60 giorni senza scritture (intervallo modificabile).

## Limiti noti

- **Playlist reinserita a mano su un'altra TV**: riceve un codice interno diverso. I punti di visione si riabbinano per titolo e codice del fornitore; **preferiti, «Da guardare», canali nascosti e ordine dei canali no**. Conviene lasciar arrivare la playlist dalla condivisione.
- Le registrazioni programmate restano sulla TV che le ha create.
