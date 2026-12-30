<p align="right"><a href="../guida.md">🇮🇹 Italiano</a> · <b>🇬🇧 English</b></p>

# TiVì guide

TiVì plays **your own** IPTV playlist on Google TV and Android TV. It contains no channels or subscriptions: you need an M3U link, or an Xtream Codes server, username and password.

Features marked **(beta)** are only in the [beta versions](#updates-and-betas). That includes the English interface: this guide uses its names.

- [Installing](#installing)
- [First launch](#first-launch)
- [Playlist and TV guide](#playlist-and-tv-guide)
- [Watching channels](#watching-channels)
- [TV guide and catchup](#tv-guide-and-catchup)
- [Films and series](#films-and-series)
- [Sorting and hiding](#sorting-and-hiding)
- [Recording](#recording)
- [Several TVs in sync](#several-tvs-in-sync)
- [VPN (beta)](#vpn-beta)
- [TiVì Launcher (beta)](#tivì-launcher-beta)
- [Screensaver and sleep](#screensaver-and-sleep)
- [Themes](#themes)
- [Language (beta)](#language-beta)
- [Updates and betas](#updates-and-betas)

## Installing

You need Android 7.1 or later. On the TV, turn on developer options and debugging (USB or wireless), then from a computer:

```bash
adb connect <TV-IP>:<PORT>
adb install -r TiVi-<version>.apk
```

The APK is on the [Releases](https://github.com/mantovanellimatteo/tivi/releases) page. From then on, updates install from within the app.

## First launch

A guided setup asks you, one step at a time, for:

1. The **name of the TV**, to tell it apart from the others.
2. **Network share** or **Google Drive (beta)**, optional. If another TV already uses one, playlist and settings arrive from there.
3. Your **playlist**.
4. **Posters and plots**, optional: a free [TMDB](https://www.themoviedb.org/settings/api) key for plots, cast and trailers. With an OMDb key you also get IMDb and Rotten Tomatoes ratings.
5. **Theme and weather**.
6. **Startup and sleep**.

You can change everything later in Settings. Wherever a **QR code** appears you can type addresses and passwords on your phone, connected to the same network.

## Playlist and TV guide

**Settings › Sources**
- You can have several sources; one is active at a time.
- If you paste an M3U link from an Xtream server, TiVì recognises it and loads series with episodes and catchup too.
- Playlist and guide update by themselves every 3, 6, 12 or 24 hours (12 unless you change it), or never.

**Settings › TV guide**
- The guide comes from the playlist or the server. If there isn't one, enter the URL of an XMLTV guide.
- Channels are matched by the playlist's `tvg-id` or, if missing, by channel name.

## Watching channels

| Key, during live TV | What it does |
|---|---|
| ▲ ▼ or CH+ CH− | Previous or next channel |
| Numbers | Go to that channel |
| ◀ | Channel list; ◀ again for groups |
| ▶ | Recent channels |
| OK twice | Options: favourites, record, audio and subtitles |

**Favourites**: in the channel list, hold OK on a channel. You'll find them in the “Favourites” group, always first. ◀ from the groups goes back to the top, to your favourites.

On opening, the last channel you watched resumes. Turn this off in **Settings › Startup and sleep**.

## TV guide and catchup

- The guide is a grid of channels and times. At the top right, a box shows the channel you stop on, live: if the TV slows down, turn it off in **Settings › TV guide**.
- Above the grid are the groups, with **Favourites** and **All channels** first. OK on either one hides it or shows it again; hold OK and ◀ ▶ swaps their places.
- Programmes with **↺** have already aired and can be watched again, if your provider offers catchup on that channel.
- **Hold OK** on a programme to record it or get a reminder when it starts. The reminder comes one minute before and only on that TV.

## Films and series

- **Continue watching** holds films and episodes you've started and, once an episode is finished, suggests the next one. A title counts as finished when you've watched 95% of it.
- To remove a title, move down below its poster and choose “Remove”.
- **Watchlist**: from the title's page, or by holding OK on the poster.
- During a series press ▼ twice for seasons and episodes.

## Sorting and hiding

**Settings › Channels and groups**: the eye hides, ↕ moves, the star picks favourites. It works for channels, films and series.

**Favourite groups and categories** (beta): the star on a channel group, or on a film or series category, moves it to the top of its section, marked with a ★. You can also do it by holding OK on a channel, film or series. For channel groups the star can also add all the channels to “Favourites” in one go.

Adult groups are hidden from the start, recognised by name (XXX, Adult, Porn, 18+). You can show them from the same page.

## Recording

You need the **network share**: recording isn't possible with Google Drive.

- **From live TV**: OK twice, then “Record”.
- **From the guide**: hold OK on a programme. You can record all episodes, or download a past programme from catchup.
- Videos (`.ts`) go into the share's `registrazioni` folder and every connected TV can see them.

Good to know:
- **The TV you scheduled it on does the recording.** It can be on standby, but needs power and network.
- **Your subscription's connections matter.** With only one you can't watch and record at the same time: when a recording is about to start TiVì asks what to do and, if you don't answer within 30 seconds, stops playback and records. Set the number in the Recordings section, under “Simultaneous streams”.
- Scheduled recordings start 2 minutes early and end 5 minutes late; you can change the margins there too.

## Several TVs in sync

**Settings › Sharing** (called **Share di rete** in the stable version). A TV uses either the share or Drive, not both.

| | Network share | Google Drive (beta) |
|---|---|---|
| What you need | An SMB folder on a NAS or computer | A Google account |
| Settings, favourites, watch progress | Yes | Yes |
| Recordings | Yes | No |
| Playlist and guide downloaded only once | Yes | No |

**Share**: enter the path, for example `smb://nas/shared/IPTV`, with username and password. **Use the same details on every TV**, path included: the key that encrypts the files is derived from them.

**Drive**: the TV shows a code to confirm on your phone. Connect the other TVs to the same account. TiVì can only see the files it created.

TVs sync when the app opens and then every 5 minutes; each also publishes when you close it. On the same page you name the TV and forget the ones you no longer use. TVs inactive for 60 days are forgotten automatically; you can change the interval there.

These stay on each TV: the connection to the share or Drive, name, language, VPN, buffer, guide preview, home screen row, reminders and beta channel.

The technical details are in [How sync works](sync.md).

## VPN (beta)

**Settings › VPN** starts the **NordVPN** app already installed on the TV, with your account. Channels and films wait until the VPN is on. The key at the top right shows its status.

- TiVì contains no VPN and never sees your NordVPN credentials.
- NordVPN covers the whole TV. To leave other apps out, use its “Split tunneling”.
- If the VPN is off, scheduled recordings and updates don't start.

## TiVì Launcher (beta)

[TiVì Launcher](https://github.com/mantovanellimatteo/tivi-launcher) is a home screen for your TV with your favourite channels. Install it from **Settings › About**; it takes theme and settings from TiVì. It needs Android 8 or later.

## Screensaver and sleep

**Settings › Startup and sleep**
- **Screensaver**: clock, weather and the latest additions. It only starts in the menus, never over a video.
- **Sleep timer**: to actually put the TV on standby it needs an Android permission, which TiVì uses only to lock the screen. **Remove it before uninstalling the app.**
- **Show on the TV's home screen**: last channel, and films and series you've started, in the system's “Continue watching” row.

## Themes

**Settings › Appearance**
- **Violet, Slate blue and Brick** are light, dark or automatic (beta). On automatic, TiVì is light by day and dark from sunset: the time comes from your weather location or, if there isn't one, from an estimate based on the time zone.
- **Liquid glass** and **Satellite blue** (beta) have a single look.
- The theme applies to all connected TVs. Video always stays on a black background.

## Language (beta)

A new installation follows the TV's language: Italian if the TV is in Italian, English otherwise. If you update from an older version, TiVì stays in Italian until you choose. Change it in **Settings › Appearance › Language** (in Italian: **Impostazioni › Aspetto › Lingua**). It applies to that TV only.

Channel, group and programme names stay as they are in your playlist and guide. Plots and genres from TMDB follow the language you choose.

## Updates and betas

TiVì looks for new versions at startup, at most twice a day. When there is one, an arrow appears at the top right: press it and choose “Download and install”. The first time, Android asks you to allow TiVì to install apps.

After an update the **What's new (beta)** button, at the top right, opens the release notes. It goes away once you've read them, or after 3 days; you'll find them again in **Settings › About**.

**Receive beta versions**, in **Settings › About**, brings features still being tested ahead of time. It applies to that TV only. If you turn it off, the beta stays installed until the next stable version.

> [!WARNING]
> **Don't uninstall TiVì to update it**: you would lose the TV's settings, unless they are on the share or on Drive.
