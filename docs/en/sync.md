<p align="right"><a href="../sincronizzazione.md">🇮🇹 Italiano</a> · <b>🇬🇧 English</b></p>

# How sync works

TVs never talk to each other directly and there is no TiVì server: they exchange files in a common folder, on an SMB share or on Google Drive **(beta)**. The code is in [`data/sync`](../../app/src/main/java/com/iptvapp/tv/data/sync).

## The idea

**Each TV writes only its own files and reads everyone's.** Two TVs never overwrite each other, so no locks are needed. Merging happens on read.

```mermaid
flowchart LR
    A[Living room] -->|writes its files| C[(Common folder)]
    B[Bedroom] -->|writes its files| C
    C -->|reads the others'| A
    C -->|reads the others'| B
```

## The files

On the share, inside the folder chosen by the user:

| Path | Content | Encrypted |
|---|---|---|
| `sync/secure-<id>.json` | The TV's settings, with playlists, keys and favourites | Yes |
| `sync/progress-<id>.json` | Last 3000 watch positions | **No** (yes on Drive) |
| `cache/<hash>/meta.json` | Index of the latest copy of playlist or guide | Yes |
| `cache/<hash>/<date>/*.bin` | Playlist and guide, compressed | Yes |
| `registrazioni/*.ts` and `*.json` | Recorded videos and their details | No |

On Drive there are only the first two, in the “TiVì” folder, and both are encrypted.

- **Encrypted files still show in clear** the TV's code and name and the time of writing: they're needed to list the TVs even when the rest can't be read.
- **On the share, anyone who can open the folder can read the watched titles and the recordings.** Playlists, passwords and keys, no.
- `settings-<id>.json` is the old unencrypted format: it is still read, and each TV deletes its own as soon as it writes the new one.

`<id>` is a SHA-256 hash of the identifier Android gives the TV for this app. It stays the same when TiVì is reinstalled, so the TV doesn't appear twice.

## Who wins

**Settings: field by field.** Each field has the time of its last change (`AppSettings.stamps`). Between two versions the most recent wins, separately for each field: if one TV changes the theme and another the hidden groups, both changes stay. A list, such as favourites, is a single field: the most recent list wins as a whole, entries aren't merged.

**Watch progress: title by title.** The most recent wins.

Times come from the TVs' clocks: a wrong clock can make the wrong value win.

The synced fields are in `SyncManager.FIELDS`. A new field in `AppSettings` **stays local until it's added there**.

## When

| Event | What happens |
|---|---|
| App open, then every 5 minutes | Reads the other TVs, then writes |
| Setting changed | Writes after 2 seconds |
| While watching | Writes at most every 30 seconds |
| App in the background | Writes immediately |

**The first time, it reads before writing.** Otherwise a reinstalled TV would cover its own files with empty settings; this way it also finds its name again.

If reading fails the error stays visible, even if the write that follows succeeds: publishing your own data doesn't mean you received the others'.

## Encryption

AES-256-GCM, in [`ShareCrypto`](../../app/src/main/java/com/iptvapp/tv/data/sync/ShareCrypto.kt). What changes is where the key comes from.

**Share**: derived with PBKDF2-HMAC-SHA256 (120,000 iterations, random salt) from host, port, share, folder, username and password.
- There's no extra password to choose: connected TVs already know those details.
- TVs must write them the same way. The name and IP address of the same NAS give different keys.
- Anyone who knows those details can decrypt. **With a share open to guests, without a password, encryption protects little**: the rest isn't secret.

**Drive**: the key is random and lives in the folder's private properties (`appProperties`), which Google shows only to TiVì. TVs connected to the same account find it. Access uses only the `drive.file` permission: the app can see only the files it created.

**Large files**: playlist and guide are encrypted in 256 KB blocks, without keeping them in memory. The block number is part of the nonce and the last one is authenticated as such: swapped blocks or truncated files won't open.

## Safe writes

- On the share every file is written with a temporary name and then renamed: readers never see a half-written one.
- Each copy of playlist or guide goes into a new folder; the index is updated and only then is the old one deleted.

## Shared playlist and guide

The TV that downloads from the provider leaves a copy on the share; the others use it if it's as recent as the update interval, or at most half an hour old when “Update now” is pressed. If it's missing, old or won't open, they download from the provider.

## Forgotten TVs

Forgetting a TV deletes its files. If it's still in use it writes them again at the next sync, with nothing lost. It happens automatically after 60 days without writes (the interval can be changed).

## Known limits

- **Playlist entered again by hand on another TV**: it gets a different internal code. Watch progress is matched again by title and provider code; **favourites, Watchlist, hidden channels and channel order aren't**. It's better to let the playlist arrive through sharing.
- Scheduled recordings stay on the TV that created them.
