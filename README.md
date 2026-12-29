<img src="assets/icon.svg" width="72" height="72" alt="">

# Subdroid

A Subsonic music player for Android with a Material 3 Expressive design. It works
with servers that speak the Subsonic API over HTTPS, such as [Navidrome](https://www.navidrome.org/).

- Shuffle the whole library or one genre, browse albums and artists, and search everything.
- Background playback with lock screen, headset and Bluetooth controls, and a queue you can reorder.
- Endless play: when the queue ends, songs of the same genre go on. Without a connection, your downloads do.
- Optionally stops the music when you swipe the app away from recent apps.
- Original files on Wi-Fi and MP3 on mobile data by default. Up to 1 GB of played music is cached.
- Download songs, albums, playlists or your likes to hear them without a connection, and see which albums and playlists are complete.
- Updates itself from the releases on GitHub, after asking you.
- A fine volume slider of its own in every song's menu, which can also make quiet music louder, and optional even volume between songs.
- Likes, playlists, saved albums, listening history and the queue stay on the phone. The app never
  writes to the server, so it also suits a login that several people share.

## Build

Needs JDK 21 and the Android SDK. Android 8.0 or newer runs the app.

```sh
./gradlew assembleRelease        # app/build/outputs/apk/release
./gradlew testDebugUnitTest
./gradlew :smoke:connectedReleaseAndroidTest   # plays music from demo.navidrome.org on a connected device; clears the app's data
```

Without `SUBDROID_KEYSTORE` and `SUBDROID_KEYSTORE_PASSWORD`, the APK is signed with the local debug key.

To publish the version in `app/build.gradle.kts`, run the Release workflow on `main`. It signs the APK with the
`SUBDROID_KEYSTORE_BASE64` and `SUBDROID_KEYSTORE_PASSWORD` repository secrets.

The font is [Google Sans Flex](licenses/GoogleSansFlex-OFL.txt) (OFL). Icons are Material Symbols (Apache 2.0).
