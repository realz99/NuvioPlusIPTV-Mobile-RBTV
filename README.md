<div align="center">

# Nuvio + IPTV Mobile — RBTV+ Live Games

### Live TV, Sports, On Demand, Music and videos, all in one app for your phone

> ### 📡 RBTV+ live games integration + StevenBlack ad blocking
> This fork reads the RBTV+ live-match feed directly and plays its games as direct HLS in the Sports hub — no web page, no WebView, no ad pop-ups — and blocks ad/tracker domains with StevenBlack's hosts list. Full details: [RBTV-LIVE-GAMES.md](RBTV-LIVE-GAMES.md).

**Everything in Nuvio Mobile, plus everything IPTV.** A Live TV guide, a Sports hub that finds every game on your own channels, Multiview, catch-up, recordings, your provider's movies and series, NuTube for YouTube, a full Music player, downloads and a built-in VPN. For Android phones and tablets, sharing one setup with the [TV app](https://github.com/homelessbrian/NuvioPlusIPTV).

[![Latest release](https://img.shields.io/github/v/release/homelessbrian/NuvioPlusIPTV-Mobile?label=stable&style=for-the-badge)](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/homelessbrian/NuvioPlusIPTV-Mobile/total?style=for-the-badge)](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile/releases)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue?style=for-the-badge)](LICENSE)
[![Based on Nuvio Mobile](https://img.shields.io/badge/based%20on-NuvioMedia%2FNuvioMobile-8A2BE2?style=for-the-badge)](https://github.com/NuvioMedia/NuvioMobile)
[![Discord](https://img.shields.io/badge/chat-Discord-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/QjrhNt3pK5)
[![Support on Ko-fi](https://img.shields.io/badge/support-Ko--fi-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/homelessbrian)

[What's new](#-the-biggest-update-yet) · [NuTube](#-nutube) · [Music](#-music) · [Downloads](#-downloads) · [Sports](#-sports-hub) · [Multiview](#-multiview) · [Calendar](#-calendar) · [VPN](#-built-in-vpn) · [Sync](#-one-setup-every-screen) · [Features](#-features)

[Install](#-installation) · [Getting started](#-getting-started) · [Report a bug](#-bug-reports-feature-requests--league-requests) · [FAQ](#-faq) · [TV app](https://github.com/homelessbrian/NuvioPlusIPTV)

> ### 🙌 Big thanks to [ghbarker](https://github.com/ghbarker)
> The **built-in VPN**, **Multiview** and **Stalker / Ministra portals** are his work, and this app is built on his original phone port. Thank you!

</div>

---

## 📡 RBTV+ live games integration + ad blocking

This fork adds two features on top of upstream:

- **RBTV+ live games** — the live-match feed of the RBTV+ Android app (`com.rblive.app`, v3.0.324) is read directly and its games appear in the Sports hub. Every stream is a direct HLS playlist resolved through the feed's own API; nothing opens a web page, a WebView or an ad pop-up.
- **Hosts-file ad blocking** — [StevenBlack/hosts](https://github.com/StevenBlack/hosts) is fetched at start-up, refreshed daily, and enforced in the DNS lookup and OkHttp clients, so ad, tracker and pop-up domains are refused before a connection is made.

The RBtv++ APK was decompiled and audited first (REA-Prompts workflow) to recover the feed protocol and find where its pop-ups come from. Full details, the feed protocol and the audit are in [RBTV-LIVE-GAMES.md](RBTV-LIVE-GAMES.md).

---

## 🎉 The biggest update yet

- **📹 NuTube:** YouTube inside Nuvio, with your subscriptions, Shorts, a YouTube-style watch page and downloads.
- **🎵 Music:** a full music player with your library, mixes, lyrics, music videos, downloads and your own files.
- **📱 A new menu bar:** choose the pages in the bar, and find the rest under **More**.
- **📥 One Downloads page:** movies, shows, NuTube videos and songs in one place, with one settings page.
- **⚡ Faster and more stable:** quicker channel changes, and big guides use much less memory.
- **🏆 Sports:** team logos, new game cards, pinned scores and a score card in the player.
- **Built on Nuvio Mobile 1.1.0-beta.10.**

NuTube and Music start switched off. Turn them on in **Settings → Menu & Features**. The full list is in the [release notes](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile/releases).

---

## 📹 NuTube

YouTube inside Nuvio, made for touch. Off until you turn it on in **Settings → Menu & Features**.

- **Watch page like YouTube's:** Like, Share, Download, Save, comments, chapters and Up next. Swipe down to shrink the video to a bar and keep browsing.
- **Subscriptions:** your channels along the top with a dot for new videos, and Videos, Shorts, Live and Unwatched filters.
- **Shorts** in their own swipe-up player.
- **Search** with All, Videos, Shorts, Channels and Live filters.
- **Full screen** when you turn the phone sideways. Double-tap to skip 10 seconds.
- **SponsorBlock and DeArrow** support, both optional.
- **Downloads** in the quality you pick, several in a row.
- **Signing in is optional.** It opens in your browser.

---

## 🎵 Music

A full music player. Off until you turn it on in **Settings → Menu & Features**.

- **Home:** Jump back in, Quick picks, Made for you mixes and new releases, with rows in your own order.
- **Library:** playlists, albums and artists in one list, with Liked songs, Downloaded and History at the top. Sign in to bring your YouTube Music library.
- **Now Playing** with lyrics, Up next and music videos.
- **Music bar on every page:** swipe it sideways to skip, down to stop.
- **Local:** your downloads, the music on your phone, Navidrome and WebDAV.
- **Downloads** saved as normal music files other apps can see. Hold a song, album or playlist.

---

## 📥 Downloads

- **One page** for movies, shows, NuTube videos and songs, with a storage bar and everything still downloading in one list.
- **Settings → Downloads** sets where each kind is saved and in what quality.
- **Only on Wi-Fi** waits for Wi-Fi before carrying on.
- **Keep going with the app closed,** or have videos and songs wait until you come back.

---

## 🔲 Multiview

Watch several channels, or several games, at the same time.

- **Open it** from the player's **Multiview** button on any channel, or choose **Add to Multiview** in a channel's menu.
- **Layouts:** side by side or stacked, with more layouts on tablets (one big pane with the others beside it). **Expand** one pane, then show all of them again, still playing.
- **Pick channels** from your groups, or live games from the **Sports** tab, and choose a game's other streams.
- **Filter the games:** chips over the Sports games for My Sports, All Events, Live Now and each sport that's on.
- **Out of the way:** the top bar, pane names and edges fade after a few seconds; tap to bring them back.
- **The sound follows the pane you pick.**
- **Keeps itself going:** a pane that drops reconnects by itself, and one that won't play moves to a backup copy of the channel. A call or another app pausing it doesn't count.

---

## 📱 One setup, every screen

- **Setup Sync (Nuvio Account Sync):** sign in to Nuvio and your playlists, guides, favorites, Calendar follows, VPN profiles, behavior and options come back by themselves, on your phone, tablet and TV. Change something on one and it shows up on the others. You can **choose what to sync**.
- **Works with the TV app:** [Nuvio + IPTV](https://github.com/homelessbrian/NuvioPlusIPTV) for Google TV, Android TV and Fire TV uses the same setup. Set it up once, on whichever screen is easier.
- **On iPhone and iPad:** Corey's [iOS version](https://github.com/CoreyHayward/NuvioPlusIPTV-IOS/releases/latest) uses the same Nuvio account sync.
- **Profiles & Sync:** one page in Settings for profiles, sync and backups (Live TV's **Sync & backups** row opens it too). **Choices for each setting** lets you pick, setting by setting, what's shared between profiles and what syncs to your other devices.
- **Safe syncing:** a missing list never wipes your groups or favorites, the first sync on a new phone combines both sides, and a backup is made automatically before a risky sync.
- **Encrypted:** your saved setup (which includes your IPTV logins) is encrypted before it's stored.
- **A new phone in minutes:** sign in and your settings and seek previews come back. Choices that depend on the device (Include 4K, buffer and cache sizes, brightness) stay on each phone.
- **Seek preview** remembers the on/off switch, when to make previews and the storage limit across Android phones, tablets and TVs. **Include 4K** stays on each device. Setup Sync can restore preferences even before you add a playlist. Each device generates its own preview images.
- **Look and layout** carries mobile choices such as Channel Display to your other Android phones and tablets. TV layout has its own saved preferences.

---

## 🏆 Sports hub

Sports shows scores and schedules, and works out **which of your own channels are showing each game**.

- **My Sports:** Live & Upcoming first, then a row for every team, league and name you follow, in your teams' colours.
- **All Events:** every game in your region's leagues plus everything you follow, with **day tabs** from a week back to a week ahead.
- **Follow anything:** teams, countries, whole leagues, or a **name** (a player, driver or fighter). One search finds teams and leagues alike.
- **200+ leagues:** NFL, NBA, NHL, MLB, MLS, college sports, the Premier League and the rest of UK and European football, rugby, cricket, F1, NASCAR, IndyCar, golf, tennis, UFC and more. Your own TV guide fills the gaps.
- **Every channel showing the game,** best match first. HD, FHD and SD copies of a channel share one row, and **Channels from** shows one region's or language's channels first. Your own country's TV channels are added to each game, national channels first.
- **League Networks:** each league's own channel in one place (NFL Network, NBA TV, Golf Channel and more), with the option to pick one by hand.
- **Sports addons:** have a sports addon installed in Nuvio, like **HighFly** or **StremVerse**? Sports uses it too, with nothing to set up.
  - **Found automatically:** open a game and the app looks for it in your addons. While the page is open and nothing has shown up yet, it keeps checking, since streams usually appear close to the start.
  - **Live streams in the channel list:** a game that's on shows the addons' streams after your own channels.
  - **Replays & highlights:** a finished game gets its own list of replays, highlights and recaps, including official highlights and condensed games (ESPN, NHL, MLB) and YouTube highlights.
  - **Recording and picking a channel** work on your own playlist channels, not on an addon's streams.
- **Edit League List:** a row on All Events removes leagues you never want to see (and brings them back). Hold a league to move it.
- **Channel checks:** Sports can check a game's channels (**Settings → Live TV → Sports**). Working channels go first, each with a quality badge (4K, FHD, HD, SD, plus 50/60 fps), and **Recheck** tries again on the ones that failed. Channels are compact rows with the playlist name on each.
- **Live game panel:** while you watch a live game, the player's **Game** button opens the live table, events (goals, cards, injuries, tactical changes), stats and line-ups. An optional **goal pop-up** tells you when someone scores.
- **Overtime:** **Watch live channel** on a game marked Final tunes the broadcast if it's still going.
- **Your choice per league:** show scheduled events, TV guide listings or both, and hide guide titles you don't want (like a radio show). An event listed under different names shows as one card.
- **Pinned scores:** keep up to three games' scores in view, with a score card in the player.
- **Watch it again:** finished games play from catch-up or your own recording too.
- **Tables:** league tables with form, place changes and playoff lines, and your team marked.
- **Players:** team rosters and player profiles, and the top players of each game.
- **Game pages:** the score by period, scoring as it happens, team stats, line-ups, leaderboards and fight cards, with possession and batting icons.
- **A clock** in Sports, so you can keep an eye on the time while you browse.
- **Find Channels:** open a game and tap **Fix channel → Find Channels** to check your current guide and playlist for other channels showing that event.
- **Never miss it:** reminders, **Game Alerts** (offered when you first follow a team) with the live score while your team plays, a heads-up when a game starts and the **final score at full time**, even with the app closed, and **Record a game** with extra time for overtime.
- **Score alerts on any game:** turn them on from a game's page, even for teams you don't follow.
- **Spoiler-free:** **Hide Scores** keeps results off the screen until you're ready.

---

## 📅 Calendar

See what's coming for the things you care about: new episodes of the shows you follow, movies, and your teams' games.

- **Views:** **Agenda** or **Month**, with landscape and tablet layouts. This is Nuvio Mobile's own Calendar, with everything below built in.
- **Airing today, Recently aired and Following,** with a sheet to follow or hide shows.
- **Filters:** On my TV (episodes that are in your guide) and Sports.
- **Watch live, Record, Remind or Choose channel** for an episode found in your guide, and for your teams' games.
- **Follow a show** with the bell on its page or in Live TV. Choose its channel once with **Always use** and it's remembered.
- **On Home:** new-episode cards and an **Upcoming** row for what's coming this week.
- **Found in your guide:** Calendar finds your shows' airings in the guide, and movies can be followed with the bell too. Plan a recording or reminder before a show is listed, and it's set up once it is.
- **Your Country** sets Airing Today and the movie release dates you see.
- **The same as your TV:** followed and hidden shows are part of your synced setup.

---

## 🔐 Built-in VPN

Protect what you watch without installing a separate VPN app. **Settings → VPN** imports a **WireGuard** or **OpenVPN** profile from your VPN provider and uses it for your playback.

> **Thank you to [ghbarker](https://github.com/ghbarker),** who built the VPN and contributed it to Nuvio + IPTV. This feature exists because of him.

- **Choose how much it protects:** Off, HTTP streams only, HTTP + HTTPS streams, or the Full app (Android asks you to allow it).
- **Import your provider's file:** WireGuard configs and self-contained OpenVPN profiles (UDP or TCP). If the profile needs a username and password, the app asks for them.
- **One choice for every profile,** or a separate one for just the Nuvio profile you're using.
- **Allow LAN access:** a switch on each profile so local add-ons and devices on your home network still work.
- **Updates too:** playlist and guide updates go through the VPN as well.
- **Comes with your setup:** your VPN profiles are carried to your other devices by Setup Sync and encrypted on each one.
- The same VPN is in the [TV app](https://github.com/homelessbrian/NuvioPlusIPTV).

---

## ✨ Features

### 📺 Live TV, made for touch
- **Group cards:** each group shows its first channel logos and how many channels it has. Tap to open it, and its name stays pinned at the top while you scroll.
- **Guide:** channels down the side and a timeline across, with what's on now highlighted, a progress bar and a "now" line (which you can hide).
- **Playlist menu:** with more than one playlist, pick one in the group view, the guide and On Demand.
- **Channel Display:** show logos, names, numbers, or any mix. Logos only fills each tile with the logo.
- **Favorite groups:** hold a group to star it and it moves to the top. **Show on Profiles** picks which profiles see each playlist.
- **Favorites** and **Recently watched**, plus a star on the logo of your favorite channels. **Pick favorites** puts a star on each group: open it and star many channels at once, with Select all, Clear and one Save.
- **Change logo:** in a channel's long-press menu, pick a logo from your playlists and guides, tv-logos, iptv-org or TMDB, or paste a link.
- **Group duplicate channels:** the same channel from several playlists shows as one row, and the other copies become its backups.
- **Channel filters:** the guide's filter button filters by language or hides channels with no listings. A small tag shows while a filter is on, and it syncs with your TVs.
- **Your guide, your way:** quality badges, compact or detailed rows, two-line names, program times and group icons.
- **Fix match:** pick the right movie or show from a guide listing when it's wrong.
- **Guide search** finds channels and has a **Shows in the guide** list with every airing of a show.
- **Rename a playlist** by long-pressing its heading in the guide.

### 🎬 While watching
- **Channel panel:** a Channels button in the player opens your groups and a mini guide beside the video (below it when your phone is upright, along the bottom on a tablet). Switch channels without leaving the player.
- **Swipe to change channel:** swipe up or down in the middle of the picture.
- **Pause and rewind** (Settings → Live TV → Watching, Off by default): pause a channel and pick up where you left off, rewind to when you tuned in, and keep catch-up on the phone while it plays.
- **Audio sync per channel** from the player's Audio › Audio delay, and **Live TV subtitles** with their own size and position.
- **Keeps going:** a channel that keeps freezing reloads, then moves to a backup copy of the same channel. The opt-in **Adaptive Live TV Buffer** builds up more video ahead.
- **Best quality auto-play:** set your own **Quality rules** and put the best quality first (Settings → Playback → Stream Auto-play).
- **Seek thumbnails:** preview pictures above the seek bar. Change them under **Settings → Playback → Video**.
- **Catch-up:** watch past shows with a seek bar, or restart what's on now. The app remembers which kind of replay link your provider answers and tries it first.
- **Backups:** the Backups button lists other channels showing the same game, your sports add-ons' streams and copies of the channel, under headings by playlist, add-on or quality, in the order you set in **Channel Order** (Settings → Live TV → Watching), with preferred groups. Sports uses the same order.
- **Check alternatives** in the guide tests a channel's other copies to see which ones work.
- **Find in Nuvio:** tap a movie or show in the guide or the channel panel to open its page in Nuvio.
- **Reminders** for upcoming shows, with a notification.

### 📡 Your sources, your way
- **Multiple M3U playlists** and **multiple XMLTV guides,** merged into one guide.
- **Xtream logins,** with separate switches for TV channels and for movies & series.
- **Backup servers** for Xtream logins, used when the main address is down.
- **Channel lineup:** use a tidier channel list from an M3U link while still playing through Xtream.
- **Stalker / Ministra portals** for Live TV and On Demand.
- **Channels from add-ons:** **Add channels from an add-on** brings in an add-on's channel list (like Pengu Play or CNCVerse Bridge) as a playlist. Add-ons that have their own guide bring it with them.
- **Guide files:** add a guide from a file on your phone (.xml or .xml.gz).
- **Catch-up format** for each playlist: Automatic, Always HLS or Always TS.
- **Smart guide matching** (fine-tune any channel with **Assign EPG**), plus guide and catch-up time shifts (up to 24 hours) for providers that are off.
- **Past shows stay put:** shows that already aired stay in the guide when a guide update stops listing them (up to your **Past Shows Kept** setting).

### ⏺️ Recordings
- **Record a show, or a whole series,** from the guide, or a game from Sports, and watch it later in **Recordings**, in Recorded, Scheduled and Series tabs. Series recordings skip repeats and episodes you cancelled.
- **Network folder (NAS or computer):** the TVs' recordings on a shared folder show in your phone's Recordings and play from there. Set **Storage** to the network folder and the phone's own recordings are copied there when they finish, so your TVs can watch them too. Set the folder up on the phone or let it come over with Setup Sync; each device keeps its own address for it (a Tailscale address on the phone, say), and you can add an **Away address** for when you're not home.
- **Episode descriptions** in a recording's details, from TMDB when the guide had none.
- **Save anywhere:** this phone, external storage, a folder you choose, or the network folder. **Move** recordings between places, **Delete recordings after** a number of days, and **Keep forever** the ones you want.
- **Save for offline:** download a recording from the network folder to the phone.
- **Skip commercials (BETA):** the phone finds the ad breaks in recordings made on it while it's charging and idle. A **Skip commercial** button shows during a break, or turn on **Skip commercials automatically**. The original video is always kept.
- **Backup Channels:** when catch-up fails for a series episode, it's saved from the same channel in another playlist instead. Copies are found automatically, and **Backup Channels** in the series menu lets you untick any or turn it off.
- **Pick up where you left off:** your place in a recording, its watched tick and the minutes left follow you to your other phones and TVs.
- **Keyword recording:** record every upcoming show on a channel whose title contains a word or phrase, like "college football" on ESPN.
- **Rename** a finished recording, and recordings of the same show go into one folder.
- **Recording optimization** (Off by default): shrinks finished recordings to HEVC to save space.
- **Recordings row on Home** for your finished recordings.
- **Fix Match:** long-press a recording or an On Demand title to search for the right show or movie. The pick syncs with your TVs.

### 🗂️ Channel management
- **Hide, reorder and rename** channels and groups. **Hide all groups** at once, or **Hide all / Show all** inside a group.
- **New groups** you add to a playlist show up next to their neighbours, and hiding a playlist group never empties your own groups.

### 🎞️ On Demand
- **Movies and series from your Xtream provider,** Stalker portals and M3U playlists, with categories, search and sorting (Shuffle too).
- **Tidy View:** one switch in On Demand Options turns On Demand into a Nuvio-style page:
  - **Trending, Popular and Top Rated** rows, made from your provider's own titles
  - **Genres:** every title sorted into a genre
  - **Directors,** opening that director's movies
  - long-press a genre or director to hide it
  - adult titles stay in a PIN-locked **Adult** folder at the end of Genres
- **📥 Downloads:** save a movie or episode to the phone or a folder you choose and watch it offline. Download from the ⋯ menu next to Play, from a poster on Home, or by long-pressing a source (debrid sources too). You see the file size first, and you can add a **Downloaded** row to Home.
- **On Demand Options:** play straight from your provider or choose from all sources, choose where On Demand search looks, and pick artwork from TMDB, your addons or your provider.
- **Tidier group names:** optionally clean On Demand group names with your Channel Name Cleanup words.
- **📡 On Demand in the source list:** your provider's copy shows up next to your addons' sources on a title's page, in the player's source list and in the Up next window, best quality first, with quality tags. Choose where its tab goes, and whether auto-play may pick it.
- **Adult titles** never appear in Continue watching.

### 🔒 Parental controls
- **PIN locks** for any group or category. Adult content locks automatically.
- **Lock Playlist Logins** asks for your PIN before anyone edits playlists, guides or the network folder.

### 📊 Watch Stats
- **Settings → Account → Watch Stats** (off by default): what you've watched today, this week and in total, for each profile, with your top channels and genres.

### 🔎 Part of Nuvio, not bolted on
- **Menu & Features:** put each page in the menu bar (up to 5), under **More**, or turn it off, and drag to reorder.
- Everything you get in Nuvio Mobile is still here: your addons, library with statuses like Watching, Completed and Dropped, Continue Watching, Trakt, Simkl and MDBList, subtitles and the player.
- Live TV, Sports, Calendar, On Demand and Recordings sit inside the app, with their settings in Nuvio's own Settings.
- **Search** finds Live TV channels and On Demand movies and series along with everything else.
- **Search Settings** finds Live TV settings too and jumps straight to them.

---

## 📥 Installation

1. Open the **[latest release](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile/releases/latest)**.
2. Download the APK for your device:

   | Device | APK |
   |---|---|
   | Almost every phone and tablet from the last several years | `arm64-v8a` |
   | Older or budget phones | `armeabi-v7a` |
   | Chromebooks and emulators | `x86_64` |

   Not sure? Pick `arm64-v8a`. If it won't install, try `armeabi-v7a`.

3. Open the downloaded file and tap **Install**, allowing installs from unknown sources when asked.

Requires **Android 7.0 or newer**. It installs **alongside** the official Nuvio app and other Nuvio IPTV apps.

**On iPhone or iPad?** Corey has brought the app to iOS. Get it from his **[latest release](https://github.com/CoreyHayward/NuvioPlusIPTV-IOS/releases/latest)** (it's installed by sideloading).

**Updates** appear inside the app. **Stable** is the default. To try frequent test builds, open **Settings → About → Update channel**, select **Beta** and confirm the warning. Test builds can be unstable. Switching back checks for a newer Stable release first. If you’re ahead, it offers the last Stable version when a compatible build is available for your Beta. Otherwise you’ll receive the next Stable release.

---

## 🚀 Getting started

1. **Sign in to Nuvio.** If you already use Nuvio + IPTV on your TV with the same account, your Live TV setup comes over by itself, and you can skip to step 4.
2. Open **Settings → Live TV** and choose **Add M3U playlist** or **Add Xtream login**. Turn on **Import movies & series** if you want your provider's movies and series too.
3. Optionally **Add EPG source** for an extra TV guide.
4. Open **Live TV**, **Sports** or **On Demand**. The first load can take a minute with big providers.
5. In **Sports**, follow your teams and leagues. Set your region, reminders and Game Alerts in Sports settings.
6. Open **Calendar** and follow the shows you watch.
7. Want YouTube or music? Turn on **NuTube** and **Music** in **Settings → Menu & Features**.
8. Optional: import a WireGuard or OpenVPN profile under **Settings → VPN** to protect your playback.

---

## 🐞 Bug Reports, Feature Requests & League Requests

**All bug reports, feature requests, league requests and questions go on our [Discord](https://discord.gg/QjrhNt3pK5), in the #support channel.** Have a quick look there first, in case someone has already asked.

When you report a problem, please include:
- **What happened,** and what you expected instead
- **Your phone or tablet,** its Android version, and the app version
- **If something doesn't load** (a playlist, the guide or catch-up): open **Settings → Live TV → Help → Start-Up Report** and share it as a text file. Usernames and passwords are hidden in it
- **If something in Sports or the Calendar is wrong:** which game or show, and which channel you expected
- **For a league request:** the league's name and country, and a channel in your guide that shows its games

Problems with Nuvio's movies, shows, addons or accounts that also happen in the official app belong with [Nuvio](https://github.com/NuvioMedia/NuvioMobile/issues).

---

## ❓ FAQ

<details>
<summary><b>Does this include any channels or movies?</b></summary>

No. It only plays what you add yourself: your own playlists, guides, Xtream logins, addons and debrid services.
</details>

<details>
<summary><b>Do I need the TV app?</b></summary>

No. The phone app works on its own. If you have both, sign in to the same Nuvio account and they share one Live TV setup.
</details>

<details>
<summary><b>My TV setup didn't show up on my phone.</b></summary>

Make sure both are signed in to the same Nuvio account and that **Setup Sync** is on in **Settings → Account → Profiles & Sync** on the TV (and in **Profiles & Sync** on the phone). Then open Live TV on the phone, or tap **Sync Now**.
</details>

<details>
<summary><b>Where are NuTube and Music?</b></summary>

They're off until you turn them on. Open **Settings → Menu & Features** and switch on **NuTube**, **Music** or both. They then show in the menu bar or under **More**, and each gets its own page in Settings.
</details>

<details>
<summary><b>Do I need a YouTube account?</b></summary>

No. You can search and play without one. Sign in if you want your subscriptions, playlists and YouTube Music library. NuTube and Music use unofficial access, so something may stop working when YouTube changes things.
</details>

<details>
<summary><b>I don't see On Demand.</b></summary>

Turn on **Import movies & series** for your playlist in **Settings → Live TV**. On Demand appears once the first import finishes.
</details>

<details>
<summary><b>Sports shows the wrong channel for a game, or none at all.</b></summary>

Open the game and pick the right channel. It's remembered from then on. If your team or league is missing, search for it when following: search covers every league, not just your region's.
</details>

<details>
<summary><b>Some channels show "Programming" or the wrong listings.</b></summary>

Choose **Assign EPG** in the channel's menu. If every channel is off by the same amount, use the guide time shift in **Settings → Live TV**.
</details>

<details>
<summary><b>Where do the scores come from?</b></summary>

Scores, schedules, tables, team logos and colours come from ESPN's free public feed, plus HockeyTech, MLB's stats service and TheSportsDB for leagues ESPN doesn't cover. Sports they don't cover are found in your own TV guide.
</details>

<details>
<summary><b>How do I use the VPN?</b></summary>

Open **Settings → VPN**, import the WireGuard config or OpenVPN profile your provider gives you, and pick how much to protect: HTTP streams only, HTTP + HTTPS, or the full app. If the profile asks for a username and password, enter them when prompted.
</details>

<details>
<summary><b>Which VPN files work?</b></summary>

WireGuard configs and OpenVPN profiles that contain everything in one file (the certificates inside it, not separate files). Profiles that need extra files, scripts or interactive login aren't supported yet.
</details>

<details>
<summary><b>What does Nuvio Account Sync store, and where?</b></summary>

Your Live TV setup, encrypted, linked to your Nuvio account. Nothing is written to Nuvio's own servers. See the [privacy policy](https://homelessbrian.github.io/privacy.html).
</details>

---

## ☕ Support the project

Nuvio + IPTV is free. If it's made your phone or TV better and you'd like to say thanks, you can buy me a coffee on **[Ko-fi](https://ko-fi.com/homelessbrian)**. It's completely optional, and every bit helps keep updates coming.

[![Support me on Ko-fi](https://img.shields.io/badge/Buy%20me%20a%20coffee-Ko--fi-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/homelessbrian)

---

## 🙏 Credits

- **[Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile)** by the NuvioMedia team: this app is built on their work.
- **[Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One) and [Nuvio One M](https://github.com/zoga2o3-ops/Nuvio-One-M)** by zoga2o3-ops and contributors provided the foundation for Music and NuTube on Android. The touch screens and playback controls come from Nuvio One M. Thanks also to [BitChord](https://github.com/kushagrasinghx/BitChord) for the original Music work. See the [media credits](mobile-media/MEDIA_CREDITS.md) for source revisions and licenses.
- **[Erik Kaashoek and the Comskip contributors](https://github.com/erikkaashoek/Comskip)** develop the detector used for finding commercials in recordings. The detector uses [Argtable3](https://github.com/argtable/argtable3) and the [FFmpeg](https://ffmpeg.org/) libraries shipped with Nuvio's player.
- **🙌 [ghbarker](https://github.com/ghbarker): a huge thank you.** He built the **built-in VPN** (WireGuard and OpenVPN playback protection), **Multiview** and **Stalker / Ministra portals**, and contributed them to this project. His [port of Nuvio Mobile with IPTV](https://github.com/ghbarker/NuvioMobile-IPTV) is also what this app is built on, with his permission.
- **[Nuvio Arc](https://github.com/Ysosrs123)** by Ysosrs123: thanks for the ideas behind best-quality source sorting and auto-play and fast seek thumbnails.
- **[CoreyHayward](https://github.com/CoreyHayward)** (Corey) brought this app to **[iPhone and iPad](https://github.com/CoreyHayward/NuvioPlusIPTV-IOS)** and keeps it up to date.
- Live TV and Sports come from **[Nuvio + IPTV](https://github.com/homelessbrian/NuvioPlusIPTV)** for TV.
- Sports data from **ESPN**'s public feed, **[TheSportsDB](https://www.thesportsdb.com)**, **HockeyTech** and **MLB**'s stats service. Pictures and logos from **[TMDB](https://www.themoviedb.org)**. Nuvio + IPTV isn't affiliated with any of them, and team and league names and logos belong to their owners.
- Built with Kotlin Multiplatform and Compose Multiplatform.

Nuvio + IPTV Mobile is unofficial and is **not affiliated with or endorsed by NuvioMedia**. Please report issues on our [Discord](https://discord.gg/QjrhNt3pK5), not to the Nuvio team.

## ⚖️ Legal

This app is a client-side player. It does not host, store or distribute any media, and it ships with no channels, playlists or content sources. Only use sources you own or are authorized to access.

Licensed under the **GNU General Public License v3.0**, like upstream Nuvio. See [LICENSE](LICENSE).
