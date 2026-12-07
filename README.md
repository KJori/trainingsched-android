# Health (trainingsched for Android)

The phone side of [trainingsched](https://github.com/KJori/trainingsched), a household health app you run yourself (as a Home Assistant app or in Docker).

- **A meal photo in one tap**, from the app, a home-screen shortcut (long-press the icon) or a Quick Settings tile.
- **Photos wait on the phone** until your server is in reach, and then go by themselves. That covers being away from home, no signal, or the server being restarted.
- **The next two weeks of your plan**, shown even without a connection.

<p>
<img src="https://raw.githubusercontent.com/KJori/trainingsched-android/screenshots/1-plan-light.png" width="200" alt="Today's plan">
<img src="https://raw.githubusercontent.com/KJori/trainingsched-android/screenshots/2-plan-dark.png" width="200" alt="The same in dark theme">
<img src="https://raw.githubusercontent.com/KJori/trainingsched-android/screenshots/3-away-waiting.png" width="200" alt="Away from home, photos waiting">
</p>

Package `local.health`, version 1.0. Android 8.0 or newer.

## Pairing

On the server's web page, open **Settings → Phone app**: fill in the address the phone uses, then press **Pair a phone**. Scan the QR code with the phone's camera to open the app, or copy the link and paste it in the app.

## Behaviour

- **Taking a photo:** the photo comes from the phone's own camera app; this app has no camera permission. It's shrunk to at most 1600 px, turned upright and saved without metadata (no location), then queued in the app's private storage.
- **Sending:** Android runs the send when there is a network, retries with growing pauses while photos wait, tries again as soon as Wi-Fi connects, and checks every three hours anyway. Each request tries the paired addresses in order, starting with the one that answered last time. A photo keeps its own id, so sending it again after a dropped connection doesn't duplicate it on the server.
- **Errors:** a photo the server refuses (not a JPEG, too large) is dropped with a message. If the server no longer knows the phone, photos keep waiting until it's paired again.
- **Addresses:** plain `http://` only works for private network addresses (home network, WireGuard, Tailscale); anything else needs https. The token never crosses the internet unencrypted.
- **Server API:** [docs/PHONE-API.md](https://github.com/KJori/trainingsched/blob/main/docs/PHONE-API.md) in the server's repository.

## Rebuild

Needs JDK 17 and an Android SDK with `build-tools;34.0.0` and `platforms;android-34`. `ANDROID_SDK_ROOT=/path/to/sdk ./build.sh` writes `Health.apk`. `signing/release.jks` is the signing key (kept out of the repository); a rebuilt APK only installs over the existing app if it is signed with the same key. `rtest/` holds the Robolectric tests (`rtest/ci.sh` after `./build.sh`).

GitHub Actions builds and tests every push and renders screenshots to the `screenshots` branch. The F-Droid APK is built in KJori/btoffwifiSSID once `local.health` is listed in its `fdroid/apps.txt`: its workflow clones this repository, builds it signed with the app key kept there, and takes the listing from `fdroid/local.health.yml` and the `screenshots` branch. It does that whenever `versionCode` in `app/AndroidManifest.xml` is new: bump it (and `versionName`) for a release.
