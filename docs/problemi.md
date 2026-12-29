<p align="right"><b>🇮🇹 Italiano</b> · <a href="en/troubleshooting.md">🇬🇧 English</a></p>

# Problemi frequenti

Prima di tutto guarda **Impostazioni › Informazioni › Stato**: dice quando si sono aggiornate playlist e guida e se la condivisione funziona.

## Un canale non si vede

1. Prova un altro canale. Se non se ne vede nessuno, il problema è quasi sempre la connessione, l'abbonamento o il server del fornitore.
2. **Un altro apparecchio sta usando l'abbonamento?** Molti permettono una sola connessione alla volta, e anche una registrazione in corso la occupa.
3. Aggiorna la playlist da **Impostazioni › Sorgenti › Aggiorna ora**: gli indirizzi possono essere cambiati.
4. Con la VPN **(beta)**: se la chiave in alto segnala che è spenta, i canali restano fermi apposta.

## Il video si blocca o parte lentamente

In **Impostazioni › Riproduzione** premi «Misura la connessione»: in una decina di secondi dà un voto da A a F. Se è D o peggio scegli il buffer **Ampio**, o lascia **Automatico**, che lo fa da sé.

## Un canale o un gruppo è sparito

Controlla in **Impostazioni › Canali e gruppi** che non sia nascosto. Un gruppo con «Adult» o «18+» nel nome è nascosto dal filtro per adulti; uno che inizia con un trattino può esserlo dall'opzione dedicata.

## La guida è vuota

- **Su tutti i canali**: in **Impostazioni › Guida TV** controlla che ci sia un indirizzo e premi «Aggiorna guida».
- **Solo su alcuni**: la guida non li riconosce. Serve che il `tvg-id` della playlist, o il nome del canale, corrisponda a quello della guida.

## Le TV non si allineano

1. **Aggiorna TiVì su tutte le TV.** Diverse correzioni funzionano solo se sono su ognuna.
2. In **Impostazioni › Condivisione** (**Share di rete** nella stabile) premi «Sincronizza ora» su entrambe e leggi il messaggio.
3. **«Impostazioni di … non leggibili»**: le due TV hanno dati diversi per la share. Percorso, utente e password devono essere uguali. **Anche `smb://nas/…` e `smb://192.168.x.x/…` contano come diversi**, pur essendo lo stesso NAS.
4. Con Google Drive **(beta)** le TV devono usare lo stesso account.
5. Controlla che data e ora siano giuste su entrambe: quando due TV hanno valori diversi vince il più recente.

**Una serie iniziata su una TV non compare sull'altra**: serve almeno la 0.7.6 o la 0.8.1b7 su tutte e due, e la playlist deve essere caricata anche sulla seconda.

**Una TV compare due volte**: nella stessa pagina dimentica quella vista meno di recente. Se sbagli non perdi nulla: una TV ancora in uso ricompare da sola.

## Una registrazione non è partita

La sezione **Registrazioni** mostra il motivo accanto a ognuna.

| Messaggio | Cosa significa |
|---|---|
| La TV era spenta o senza rete | Lo standby va bene, senza corrente o senza rete no |
| In attesa di una connessione libera | L'abbonamento è già occupato |
| Saltata: stavi guardando la TV | Alla richiesta hai scelto di continuare a guardare |
| Flusso cifrato, Formato HLS non supportato | Quel canale non si può registrare |

## Non riesco ad aggiornare

- **Android blocca l'installazione**: consenti a TiVì di installare app, poi torna in **Impostazioni › Informazioni**.
- **«Firmata con una chiave diversa»**: succede se hai installato una versione compilata in proprio. È l'unico caso in cui bisogna disinstallare.

## Non riesco a disinstallare TiVì

Hai concesso il permesso di spegnere la TV. Toglilo da **Impostazioni › Avvio e spegnimento › Togli il permesso di spegnimento**.

## Chiedere aiuto

**Dalla TV (beta)**: apri **Impostazioni › Informazioni › Diagnostica**, premi «Invia rapporto» e scegli che cosa non funziona. Il rapporto arriva per email a chi sviluppa TiVì, e sulla TV compare un codice di 4 caratteri da comunicare a chi ti aiuta.

- Parte solo se lo confermi.
- Contiene anche i titoli visti di recente, pure sulle altre TV collegate. Password, chiavi e indirizzi di playlist e NAS vengono tolti: vedi l'[informativa](https://www.mantovanelli.org/tivi/privacy.html#diagnostica).
- «Apri dal telefono» mostra il rapporto senza inviarlo.

**Su GitHub**: apri una [segnalazione](https://github.com/mantovanellimatteo/tivi/issues) con versione di TiVì, modello della TV e cosa stavi facendo. **Le segnalazioni sono pubbliche: non incollare link della playlist, password o il rapporto di diagnostica.** Il codice di 4 caratteri invece va bene.
