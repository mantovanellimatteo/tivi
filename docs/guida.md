<p align="right"><b>🇮🇹 Italiano</b> · <a href="en/guide.md">🇬🇧 English</a></p>

# Guida a TiVì

TiVì riproduce la **tua** playlist IPTV su Google TV e Android TV. Non contiene canali né abbonamenti: servono un link M3U oppure server, utente e password Xtream Codes.

Le funzioni segnate con **(beta)** ci sono solo nelle [versioni beta](#aggiornamenti-e-beta).

- [Installare](#installare)
- [Primo avvio](#primo-avvio)
- [Playlist e guida TV](#playlist-e-guida-tv)
- [Guardare i canali](#guardare-i-canali)
- [Guida TV e catchup](#guida-tv-e-catchup)
- [Film e serie](#film-e-serie)
- [Ordinare e nascondere](#ordinare-e-nascondere)
- [Registrare](#registrare)
- [Più TV allineate](#più-tv-allineate)
- [VPN (beta)](#vpn-beta)
- [TiVì Launcher (beta)](#tivì-launcher-beta)
- [Salvaschermo e spegnimento](#salvaschermo-e-spegnimento)
- [Temi](#temi)
- [Lingua (beta)](#lingua-beta)
- [Aggiornamenti e beta](#aggiornamenti-e-beta)

## Installare

Serve Android 7.1 o successivo. Sulla TV attiva le opzioni sviluppatore e il debug (USB o wireless), poi da un computer:

```bash
adb connect <IP-TV>:<PORTA>
adb install -r TiVi-<versione>.apk
```

L'APK è nella pagina [Releases](https://github.com/mantovanellimatteo/tivi/releases/latest). Da lì in poi gli aggiornamenti si installano dall'app.

## Primo avvio

Una procedura guidata chiede, un passo alla volta:

1. **Nome della TV**, per riconoscerla fra le altre.
2. **Share di rete** o **Google Drive (beta)**, facoltativi. Se li usa già un'altra TV, playlist e impostazioni arrivano da lì.
3. **Playlist**.
4. **Copertine e trame**, facoltativo: una chiave gratuita di [TMDB](https://www.themoviedb.org/settings/api) per trame, cast e trailer. Con una chiave OMDb arrivano anche i voti IMDb e Rotten Tomatoes.
5. **Tema e meteo**.
6. **Avvio e spegnimento**.

Tutto si cambia poi dalle Impostazioni. Dove compare un **codice QR** puoi scrivere indirizzi e password dal telefono, collegato alla stessa rete.

## Playlist e guida TV

**Impostazioni › Sorgenti**
- Puoi avere più sorgenti; ne è attiva una alla volta.
- Se incolli un link M3U di un server Xtream, TiVì lo riconosce e carica anche serie con episodi e catchup.
- Playlist e guida si aggiornano da sole ogni 3, 6, 12 o 24 ore (12 se non cambi nulla), oppure mai.

**Impostazioni › Guida TV**
- La guida arriva dalla playlist o dal server. Se manca, indica l'indirizzo di una guida XMLTV.
- L'abbinamento usa il `tvg-id` della playlist o, se manca, il nome del canale.

## Guardare i canali

| Tasto, in diretta | Cosa fa |
|---|---|
| ▲ ▼ oppure CH+ CH− | Canale successivo o precedente |
| Numeri | Vai al canale |
| ◀ | Elenco dei canali; ancora ◀ per i gruppi |
| ▶ | Canali recenti |
| OK due volte | Opzioni: preferiti, registra, audio e sottotitoli |

**Preferiti**: nell'elenco tieni premuto OK su un canale. Li ritrovi nel gruppo «Preferiti», sempre per primo. ◀ dai gruppi torna in cima, ai preferiti.

All'apertura riparte l'ultimo canale visto. Si spegne in **Impostazioni › Avvio e spegnimento**.

## Guida TV e catchup

- La guida è una griglia di canali e orari. In alto a destra un riquadro mostra in diretta il canale su cui ti fermi: se la TV rallenta, spegnilo in **Impostazioni › Guida TV**.
- Sopra la griglia ci sono i gruppi, con **Preferiti** e **Tutti i canali** in testa. OK su una delle due la nasconde o la mostra di nuovo; tenendo premuto OK, ◀ ▶ le scambiano di posto.
- I programmi con **↺** sono già andati in onda e si possono rivedere, se il fornitore offre il catchup su quel canale.
- **Tieni premuto OK** su un programma per registrarlo o farti avvisare quando inizia. L'avviso arriva un minuto prima e vale solo su quella TV.

## Film e serie

- **Continua a guardare** contiene film ed episodi iniziati e, finito un episodio, propone il successivo. Un titolo si considera finito quando ne hai visto il 95%.
- Per togliere un titolo scendi sotto la sua copertina e scegli «Rimuovi».
- **Da guardare**: dalla scheda, oppure tenendo premuto OK sulla copertina.
- Durante una serie premi ▼ due volte per stagioni ed episodi.

## Ordinare e nascondere

**Impostazioni › Canali e gruppi**: l'occhio nasconde, ↕ sposta, la stella sceglie i preferiti. Vale per canali, film e serie.

**Gruppi e categorie preferiti** (beta): la stella su un gruppo di canali o su una categoria di film o serie la porta in testa alla sua sezione, con una ★. Si fa anche tenendo premuto OK su un canale, un film o una serie. Per i gruppi di canali la stella può anche aggiungere tutti i canali a «Preferiti» in un colpo solo.

I gruppi per adulti sono nascosti dall'inizio, riconosciuti dal nome (XXX, Adult, Porn, 18+). Si mostrano dalla stessa pagina.

## Registrare

Serve la **share di rete**: con Google Drive non si registra.

- **Dalla diretta**: OK due volte, poi «Registra».
- **Dalla guida**: tieni premuto OK su un programma. Puoi registrare tutti gli episodi, oppure scaricare un programma passato dal catchup.
- I video (`.ts`) vanno nella cartella `registrazioni` della share e li vedono tutte le TV collegate.

Da sapere:
- **Registra la TV su cui l'hai programmata.** Può essere in standby, ma deve avere corrente e rete.
- **Le connessioni dell'abbonamento contano.** Con una sola non si guarda e si registra insieme: quando sta per partire una registrazione TiVì ti chiede cosa fare e, se non rispondi entro 30 secondi, interrompe la visione e registra. Il numero si imposta nella sezione Registrazioni, alla voce «Flussi contemporanei».
- Le registrazioni programmate iniziano 2 minuti prima e finiscono 5 minuti dopo; anche i margini si cambiano lì.

## Più TV allineate

**Impostazioni › Condivisione** (nella versione stabile si chiama **Share di rete**). Una TV usa la share oppure Drive, non entrambi.

| | Share di rete | Google Drive (beta) |
|---|---|---|
| Cosa serve | Una cartella SMB su un NAS o un computer | Un account Google |
| Impostazioni, preferiti, punti di visione | Sì | Sì |
| Registrazioni | Sì | No |
| Playlist e guida scaricate una volta sola | Sì | No |

**Share**: scrivi il percorso, per esempio `smb://nas/condivisa/IPTV`, con utente e password. **Usa gli stessi dati su tutte le TV**, percorso compreso: da lì nasce la chiave che cifra i file.

**Drive**: la TV mostra un codice da confermare dal telefono. Collega le altre TV allo stesso account. TiVì vede solo i file che ha creato.

Le TV si allineano all'apertura dell'app e poi ogni 5 minuti; ognuna pubblica anche quando la chiudi. Nella stessa pagina dai un nome alla TV e dimentichi quelle che non usi più. Le TV ferme da 60 giorni si dimenticano da sole; l'intervallo si cambia lì.

Restano su ogni TV: collegamento alla share o a Drive, nome, lingua, VPN, buffer, anteprima nella guida, riga nella Home, avvisi e canale beta.

I dettagli tecnici sono in [Come funziona la sincronizzazione](sincronizzazione.md).

## VPN (beta)

**Impostazioni › VPN** avvia l'app **NordVPN** già installata sulla TV, con il tuo account. Canali e film aspettano che la VPN sia attiva. La chiave in alto a destra mostra lo stato.

- TiVì non contiene una VPN e non vede le tue credenziali NordVPN.
- NordVPN vale per tutta la TV. Per lasciare fuori altre app usa il suo «Split tunneling».
- Se la VPN è spenta, registrazioni e aggiornamenti programmati non partono.

## TiVì Launcher (beta)

[TiVì Launcher](https://github.com/mantovanellimatteo/tivi-launcher) è una schermata Home per la TV con i tuoi canali preferiti. Si installa da **Impostazioni › Informazioni** e prende tema e impostazioni da TiVì. Serve Android 8 o successivo.

## Salvaschermo e spegnimento

**Impostazioni › Avvio e spegnimento**
- **Salvaschermo**: orologio, meteo e ultime aggiunte. Parte solo nei menu, mai sopra un video.
- **Timer di spegnimento**: per mandare davvero la TV in standby serve un permesso di Android, che TiVì usa solo per bloccare lo schermo. **Prima di disinstallare l'app va tolto.**
- **Mostra nella Home della TV**: ultimo canale, film e serie iniziati nella riga «Continua a guardare» del sistema.

## Temi

**Impostazioni › Aspetto**
- **Viola, Carta da zucchero e Mattone** sono chiari, scuri o automatici (beta). In automatico TiVì è chiara di giorno e scura dal tramonto: l'ora viene dalla località del meteo o, se manca, da una stima sul fuso orario.
- **Vetro liquido** e **Blu satellite** (beta) hanno un aspetto solo.
- Il tema vale per tutte le TV collegate. Il video resta sempre su fondo nero.

## Lingua (beta)

TiVì è in italiano e in inglese. Una nuova installazione segue la lingua della TV: italiano se la TV è in italiano, altrimenti inglese. Chi aggiorna da una versione precedente la ritrova in italiano. Si cambia in **Impostazioni › Aspetto › Lingua** e vale solo per quella TV.

Nomi di canali, gruppi e programmi restano quelli della playlist e della guida. Trame e generi di TMDB seguono la lingua scelta.

## Aggiornamenti e beta

TiVì cerca nuove versioni all'avvio, al massimo due volte al giorno. Quando ce n'è una compare una freccia in alto a destra: premila e scegli «Scarica e installa». La prima volta Android chiede di consentire a TiVì l'installazione di app.

Dopo un aggiornamento la pillola **Novità (beta)**, in alto a destra, apre le note della versione. Sparisce dopo averle lette, o dopo 3 giorni; le ritrovi in **Impostazioni › Informazioni**.

**Ricevi le versioni beta**, in **Impostazioni › Informazioni**, porta in anticipo le funzioni ancora in prova. Vale solo per quella TV. Se lo spegni, la beta resta installata fino alla prossima versione stabile.

> [!WARNING]
> **Non disinstallare TiVì per aggiornarla**: perderesti le impostazioni della TV, a meno che non siano sulla share o su Drive.
