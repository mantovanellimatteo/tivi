<p align="right"><b>🇮🇹 Italiano</b> · <a href="en/building.md">🇬🇧 English</a></p>

# Compilare e pubblicare

## Requisiti

- JDK 17
- Android SDK, con il percorso in `local.properties`:

```properties
sdk.dir=/percorso/android-sdk
```

`local.properties` è escluso da git: **chiavi e password vanno solo lì**.

## Compilare

```bash
./gradlew assembleRelease
```

L'APK è in `app/build/outputs/apk/release/`. Senza una chiave di firma usa quella di sviluppo: va bene per provare, ma non aggiorna una versione ufficiale già installata.

`scripts/deploy.sh <IP-TV>:<PORTA>` compila, installa e precompila l'app sulla TV. I percorsi di JDK e `adb` nello script sono quelli di Homebrew su Mac: altrove vanno cambiati.

> [!TIP]
> Giudica la fluidità solo su una build release precompilata: le build di debug vanno a scatti su qualsiasi TV.

## Chiavi facoltative

| In `local.properties` | A cosa serve | Nelle build pubbliche |
|---|---|---|
| `tmdb.key`, `omdb.key` | Copertine e voti senza inserirli dall'app | Escluse |
| `google.clientId`, `google.clientSecret` **(beta)** | Google Drive | Incluse: identificano l'app, non una persona |
| `release.storeFile`, `release.storePassword`, `release.keyAlias`, `release.keyPassword` | Firma delle release | Usate solo per firmare |

Per Google Drive in una build propria crea un client OAuth di tipo «TV e dispositivi con input limitato» nella console di Google Cloud. Senza, l'app funziona ma Drive non è disponibile.

## Opzioni di Gradle

| Opzione | Effetto |
|---|---|
| `-PpublicBuild` | Per distribuire: toglie le chiavi personali e gli strumenti di sviluppo |
| `-PdevSigning` | Firma con la chiave di sviluppo anche se c'è quella dedicata |
| `-PforceTouch` | Interfaccia da telefono anche sulla TV |
| `-PupdateApi=URL` | Cerca gli aggiornamenti altrove, per provarli |
| `-PversionNameOverride=…`, `-PversionCodeOverride=…` | Cambiano la versione, per provare gli aggiornamenti |

## Lingue (beta)

I testi nel codice sono in italiano e fanno da chiave: `tr("Passo {0} di {1}", passo, totale)`. Le altre lingue sono in `app/src/main/assets/i18n/<codice>.json`, come italiano → traduzione; una frase che manca resta in italiano. Un test controlla che ogni frase sia tradotta, con gli stessi segnaposto.

**Mai `tr` su ciò che si salva o si confronta** (gruppi, id, nomi dei file sulla share): cambierebbe con la lingua.

Per aggiungere una lingua servono il suo file e la sua voce in [`Lang`](https://github.com/mantovanellimatteo/tivi/blob/beta/app/src/main/java/com/iptvapp/tv/i18n/Lang.kt).

## Test

```bash
./gradlew testDebugUnitTest
```

Sono test locali, senza TV. Fuoco del telecomando, riproduzione e fluidità vanno provati su un dispositivo vero.

## Pubblicare

Ci sono due rami: `main` per la stabile, `beta` per le funzioni in prova. `versionCode` deve crescere a ogni release ed è unico fra i due rami, altrimenti Android rifiuta il passaggio da una all'altra.

1. Aggiorna `versionCode` e `versionName` in `app/build.gradle.kts`, `CHANGELOG.md` e le novità nel README.
2. Esegui i test e compila la build pubblica:

   ```bash
   ./gradlew testDebugUnitTest assembleRelease -PpublicBuild
   ```

3. Copia l'APK come `dist/TiVi-<versione>.apk` e controlla che non contenga chiavi personali.
4. Crea il profilo di compilazione:

   ```bash
   scripts/make-dm.sh dist/TiVi-<versione>.apk
   ```

5. Pubblica una release `v<versione>` con **APK e `.dm`**. Le beta vanno segnate come *pre-release*, altrimenti arrivano a tutti.

Il `.dm` fa installare l'app già precompilata (Android 12 e successivi): senza, i primi avvii dopo l'aggiornamento sono lenti.

Le note della release sono prima in italiano, fino alla riga che inizia con `**Installazione**`, poi in inglese sotto un titolo che contiene `English`. La TV mostra solo la parte nella sua lingua.

Prima di installare, l'app confronta l'impronta SHA-256 pubblicata da GitHub e la firma con quella della versione installata. **La chiave di firma va conservata con cura**: persa quella, chi ha TiVì deve disinstallarla per aggiornare.
