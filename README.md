# TiVì

App IPTV per Google TV / Android TV (Chromecast con Google TV e simili), interfaccia in italiano.

- Sorgenti **M3U** o **Xtream Codes**, con aggiornamento periodico
- **Live TV** con zapping, pannelli rapidi e **Guida TV** (XMLTV) a griglia
- **Catchup**: rivedi i programmi passati dalla guida o dalla sezione dedicata
- **Film** e **Serie TV** con schede da TMDB (trama, cast, voti, trailer) e ripresa della visione
- **Canali e gruppi**: nascondi, riordina, preferiti
- **Sincronizzazione fra TV** tramite una cartella condivisa (SMB) sul NAS: impostazioni e punti di visione
- Inserimento comodo dal telefono: la TV mostra un QR e una pagina web per scrivere URL e credenziali
- Contenuti per adulti nascosti di default (gruppi con XXX, Adult, Porn, 18+), riattivabili dalle impostazioni
- **Come accendere la TV**: all'apertura riparte l'ultimo canale visto
- **Salvaschermo** con le ultime aggiunte, orologio e meteo, e **timer di spegnimento** (con HDMI-CEC spegne anche il televisore)
- Funziona anche su **telefoni e tablet** Android, in orizzontale e con comandi a tocco

<p>
  <img src="docs/screenshots/per-te-2.jpg" width="49%" alt="Per te">
  <img src="docs/screenshots/live-tv.jpg" width="49%" alt="Live TV">
  <img src="docs/screenshots/film-2.jpg" width="49%" alt="Film">
  <img src="docs/screenshots/scheda-film-2.jpg" width="49%" alt="Scheda di un film">
  <img src="docs/screenshots/serie-tv-2.jpg" width="49%" alt="Serie TV">
  <img src="docs/screenshots/canali-e-gruppi.jpg" width="49%" alt="Impostazioni: canali e gruppi">
</p>

## Installazione

L'APK pronto è nella pagina [Releases](../../releases/latest). Serve una TV con le opzioni sviluppatore attive (Debug USB o Debug wireless):

```bash
adb connect <IP-TV>:<PORTA>
adb install -r TiVi-<versione>.apk
```

In alternativa, compilandola da sé:

```bash
./gradlew assembleRelease
adb connect <IP-TV>:<PORTA>
adb install -r app/build/outputs/apk/release/app-release.apk
```

Oppure `scripts/deploy.sh <IP-TV>:<PORTA>`, che installa e precompila l'app.

**Aggiornamenti**: dalla 0.2.3 l'app controlla da sola le nuove versioni su GitHub. Quando ce n'è una compare un avviso e una freccia in alto a destra; in **Impostazioni › Informazioni** si scarica e si installa (la prima volta Android chiede di consentire a TiVì l'installazione di app).

Requisiti di build: JDK 17 e Android SDK (percorso in `local.properties`, `sdk.dir=…`).

## Primo avvio

1. **Aggiungi playlist**: URL M3U oppure server, utente e password Xtream.
2. Facoltativo, in **Impostazioni › Copertine e trame**: una chiave API gratuita di [TMDB](https://www.themoviedb.org/settings/api) (e, se vuoi, di OMDb) per trame, cast e voti.
3. Facoltativo, in **Impostazioni › Share di rete**: una cartella sul NAS (`smb://nas/condivisa/cartella`) per allineare più TV.

Nessun dato personale è incluso nell'app: playlist, chiavi e share si inseriscono dalle impostazioni e restano sulla TV (o sulla tua share).

## Novità per versione

Le ultime due versioni; le precedenti sono raccolte più in basso. Gli APK sono nelle [Release](https://github.com/mantovanellimatteo/tivi/releases).

### 0.2.6
- **Si riparte dalla diretta**: all'apertura dell'app e al risveglio dallo standby si torna sull'ultimo canale visto, come accendendo la TV. Disattivabile in Impostazioni › Avvio e spegnimento.
- **Salvaschermo** nei menu dopo un tempo a scelta (mai sopra un video): ultime aggiunte di film e serie con voto, anno, durata e generi, dissolvenza sfocata, orologio e meteo della località scelta.
- **Timer di spegnimento** con avviso un minuto prima. Con il permesso di bloccare lo schermo mette la TV in standby e, con HDMI-CEC attivo sul televisore, spegne anche quello; senza permesso chiude l'app e ferma il video.

### 0.2.5
- **Lista canali nella diretta**: con la lista aperta (◀) ▲▼ scorrono i canali e OK apre quello scelto, invece di cambiare canale chiudendo la lista. ◀ passa ai gruppi, ▶ torna ai canali.
- **Pannello Opzioni** in film, serie e catchup: frecce e OK si muovono nel pannello invece di saltare o mettere in pausa.

<details>
<summary><b>Versioni precedenti</b> (0.2.0 – 0.2.4)</summary>

### 0.2.4
- **Telefoni e tablet Android**: TiVì funziona in orizzontale su smartphone e tablet, con l'interfaccia adattata allo schermo.
- **Comandi a tocco** nei lettori: banner, cambio canale scorrendo, barra di avanzamento da toccare o trascinare, doppio tocco ai lati per saltare, pulsanti per canali, audio e sottotitoli.
- **Guida TV a tocco**: si trascina negli orari e si tocca un programma per aprirlo.
- Sulla TV non cambia niente.

### 0.2.3
- **Aggiornamenti dall'app**: TiVì controlla le nuove versioni, mostra un avviso e una freccia in alto a destra, e si aggiorna da Impostazioni › Informazioni.
- Freccia e logo seguono i colori del tema.
- ⚠️ Da questa versione l'app è firmata con una chiave definitiva: chi arriva da una 0.2.x precedente deve disinstallarla una volta prima di installare.

### 0.2.2
- **Temi** in Impostazioni › Aspetto: Viola (predefinito), Chiaro e azzurro, Carta da zucchero, Nero e petrolio, Mattone. Sopra il video resta lo stile scuro.

### 0.2.1
- **Contenuti per adulti nascosti di default** in canali, film, serie, ricerca e guida; si riattivano in Impostazioni › Canali e gruppi.
- **In evidenza** e **Aggiunti di recente** non usano più i gruppi nascosti.

### 0.2.0
- Prima versione di prova per Google TV / Android TV.

</details>

## Per chi sviluppa

Chiavi di prova facoltative in `local.properties` (mai nel repository): `tmdb.key=…`, `omdb.key=…`.
Per un APK da distribuire usa `./gradlew assembleRelease -PpublicBuild`: esclude le chiavi e gli strumenti di sviluppo.
Le release sono firmate con una chiave dedicata indicata in `local.properties` (`release.storeFile`, `release.storePassword`, `release.keyAlias`, `release.keyPassword`); senza, si usa la chiave di sviluppo. `-PdevSigning` forza la chiave di sviluppo.
