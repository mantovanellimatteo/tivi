<p align="right"><a href="../problemi.md">🇮🇹 Italiano</a> · <b>🇬🇧 English</b></p>

# Troubleshooting

First of all, look at **Settings › About › Status**: it tells you when playlist and guide were last updated and whether sharing works.

## A channel doesn't play

1. Try another channel. If none work, the problem is almost always the connection, the subscription or the provider's server.
2. **Is another device using the subscription?** Many allow only one connection at a time, and a recording in progress takes it up too.
3. Update the playlist from **Settings › Sources › Update now**: the addresses may have changed.
4. With the VPN **(beta)**: if the key at the top says it's off, channels are held on purpose.

## The video stalls or starts slowly

In **Settings › Playback** press “Test the connection”: in about ten seconds it gives a grade from A to F. If it's D or worse choose the **Large** buffer, or leave **Automatic**, which does it for you.

## A channel or group has disappeared

Check in **Settings › Channels and groups** that it isn't hidden. A group with “Adult” or “18+” in its name is hidden by the adult filter; one starting with a dash may be hidden by its own option.

## The guide is empty

- **On every channel**: in **Settings › TV guide** check that there is a URL and press “Update guide”.
- **Only on some**: the guide doesn't recognise them. The playlist's `tvg-id`, or the channel name, must match the guide's.

## TVs don't sync

1. **Update TiVì on every TV.** Several fixes only work if they're on all of them.
2. In **Settings › Sharing** (**Share di rete** in the stable version) press “Sync now” on both and read the message.
3. **“Can't read the settings of …”**: the two TVs have different details for the share. Path, username and password must be the same. **`smb://nas/…` and `smb://192.168.x.x/…` count as different too**, even if they are the same NAS.
4. With Google Drive **(beta)** the TVs must use the same account.
5. Check that date and time are right on both: when two TVs have different values, the most recent wins.

**A series started on one TV doesn't appear on the other**: both need at least 0.7.6 or 0.8.1b7, and the playlist must be loaded on the second one too.

**A TV appears twice**: on the same page, forget the one seen least recently. If you get it wrong nothing is lost: a TV still in use comes back by itself.

## A recording didn't start

The **Recordings** section shows the reason next to each one.

| Message | What it means |
|---|---|
| The TV was off or offline | Standby is fine, no power or no network isn't |
| Waiting for a free connection | The subscription is already in use |
| Skipped: you were watching TV | When asked, you chose to keep watching |
| Encrypted stream, HLS format not supported | That channel can't be recorded |

## I can't update

- **Android blocks the installation**: allow TiVì to install apps, then go back to **Settings › About**.
- **“Signed with a different key”**: this happens if you installed a version you built yourself. It's the only case where you need to uninstall.

## I can't uninstall TiVì

You granted the permission to turn off the TV. Remove it from **Settings › Startup and sleep › Remove the sleep permission**.

## Asking for help

**From the TV (beta)**: open **Settings › About › Diagnostics**, press “Send report” and choose what isn't working. The report is emailed to TiVì's developer, and the TV shows a 4-character code to give to whoever is helping you.

- It's only sent if you confirm.
- It also contains recently watched titles, including those from the other connected TVs. Passwords, keys and the addresses of playlist and NAS are removed: see the [privacy notice](https://www.mantovanelli.org/tivi/en/privacy.html#diagnostica).
- “Open on your phone” shows the report without sending it.

**On GitHub**: open an [issue](https://github.com/mantovanellimatteo/tivi/issues), in Italian or English, with your TiVì version, TV model and what you were doing. **Issues are public: don't paste playlist links, passwords or the diagnostics report.** The 4-character code is fine.
