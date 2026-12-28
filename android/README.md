# Sonora for Android

A community Android app for [Sonora](https://github.com/sonorahq/sonora), written in Kotlin with
Jetpack Compose. It is not an official build.

The app draws the interface. Services, playback, lyrics, downloads and the rules of the queue come
from [sonora-core](https://github.com/sonorahq/sonora-core), the Rust library every Sonora app
shares. Gradle downloads the published build named in `core.lock` and checks its checksum, so
neither Rust nor the NDK is needed.

## Building

You need JDK 21 and the Android SDK with platform 36.

```sh
./gradlew installDebug                    # build and install on a connected phone
./gradlew testDebugUnitTest lintDebug     # the checks CI runs
./gradlew assembleRelease                 # a minified, unsigned APK
```

The app runs on Android 9 and later, on 64-bit ARM. An x86_64 emulator with a Google APIs image of
Android 11 or later runs it through its ARM translation.

## What works and what is missing

The app has home, search, library, playlists, queue, radio, synced lyrics, downloads, equalizer,
sleep timer, lock screen and headset controls. It plays streaming services, music servers, the music
files on the phone and podcasts, all of them side by side.

Tried out so far: YouTube Music, a Subsonic server, files on the phone and podcasts. Sign-ins for Spotify,
Tidal, Deezer, SoundCloud, Jellyfin and Plex are built on the same core but have not been tried with
a real account.

Not there yet:

- podcasts that only Spotify or YouTube has, since the core leaves podcasts out of every service
- going on with an episode where it was left, once something else was played
- telling that a song on two services is the same one
- Apple Music, which plays only through a player of Apple's
- Sonora Sessions, scrobbling, new releases and playing on other devices, which the core offers
- translations, since the texts are English only

## Layout

```
app/src/main/kotlin/org/sonorahq/sonora/
  model/      the core, and its state as flows. NativeHost is named by the core's library
  playback/   the media service: notification, audio focus, wake locks
  files/      the music on the phone and podcasts, each served to the core as a Subsonic server
  web/        sign-in pages, what keeps the app going behind the browser, and the hidden page that
              mints YouTube's tokens
  ui/         theme, navigation and every screen
scripts/icons.mjs   writes the desktop's SVG icons as vector drawables
```

## All sources at once

The desktop app shows one streaming account at a time. This app shows every account together, names
the source on every row and card, and has a row of chips to narrow the pages down to one. The core
answers for one account at a time, so the pages ask each and put the answers together
(`model/Collate.kt`). It is never told that an account is on show, since going from one to another
stops the music. A queue across sources starts with the songs of the first and takes in the rest
behind them, 200 at most.

A search asks the sources one after the other, because the core stops a search when the next begins.
Hearts and playlists stay with the service they belong to.

## Podcasts

No service plays podcasts through the core, so the app reads the public RSS feeds they are published
in and serves them the way it serves the files on the phone, on a port of its own. A podcast is an
album to the core and an episode a song. Searches go to Apple's podcast directory, which needs no
account, and the address of a feed can be searched for too. Followed podcasts are kept in the folder
`podcasts` and read again when they are older than an hour and the app comes to the front.

## Music on the phone

The published core plays only what a service hands it and has no provider for files. So the app is
that service: `files/` reads the songs Android has indexed and answers the core over the OpenSubsonic
protocol on `127.0.0.1`. Nothing outside the phone reaches it, and every request has to be signed
with a password made on the phone. Hearts, playlists and plays are kept in `files.json`, and no file
is ever changed. All music Android knows of is used at first, and the settings choose among its folders
(`files/Folders.kt`). A folder marked with `.nomedia` is hidden from every app and cannot be chosen. Lyrics inside a file are not read, they are looked up online like any others.

## Moving to a newer core

sonora-core publishes its builds as the package
[ghcr.io/sonorahq/sonora-core](https://github.com/sonorahq/sonora-core/pkgs/container/sonora-core),
each under the commit it was built from. Not every commit has one. Put the newest that is not past
the `sonora-core` revision in the root `Cargo.toml` into `core.lock`, with the SHA-256 of its
`android.tar.gz`, which the package's manifest lists as the digest of that file. To try a core of your own, set
`SONORA_CORE` to the folder its `scripts/mobile android` wrote.
