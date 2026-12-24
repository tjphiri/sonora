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
sleep timer, lock screen and headset controls.

Tried out so far: YouTube Music as a guest, and a Subsonic server. Sign-ins for YouTube Music
accounts, Spotify, Tidal, Deezer, SoundCloud, Jellyfin and Plex are built on the same core but
have not been tried with a real account.

Not there yet:

- Apple Music, which plays only through a player of Apple's
- files on the phone, which the published core has no provider for
- Sonora Sessions, scrobbling, new releases and playing on other devices, which the core offers
- translations, since the texts are English only

## Layout

```
app/src/main/kotlin/org/sonorahq/sonora/
  model/      the core, and its state as flows. NativeHost is named by the core's library
  playback/   the media service: notification, audio focus, wake locks
  web/        sign-in pages, and the hidden page that mints YouTube's tokens
  ui/         theme, navigation and every screen
scripts/icons.mjs   writes the desktop's SVG icons as vector drawables
```

## Moving to a newer core

Put the tag and the SHA-256 of `android.tar.gz` from the
[releases](https://github.com/sonorahq/sonora-core/releases) into `core.lock`. Pick the tag that
matches the `sonora-core` revision in the root `Cargo.toml`. To try a core of your own, set
`SONORA_CORE` to the folder its `scripts/mobile android` wrote.
