# FotoLAN

[![Build](https://github.com/thejohnd0e/fotolan/actions/workflows/android-ci.yml/badge.svg?branch=master)](https://github.com/thejohnd0e/fotolan/actions/workflows/android-ci.yml)
[![Latest release](https://img.shields.io/github/v/release/thejohnd0e/fotolan?sort=semver&label=release)](https://github.com/thejohnd0e/fotolan/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/thejohnd0e/fotolan/total?label=downloads&logo=github)](https://github.com/thejohnd0e/fotolan/releases)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20%2F%20TV-3DDC84?logo=android&logoColor=white)](#requirements)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

**Your photos, straight from the computer or NAS at home.** FotoLAN is a free Android app that shows photos from shared folders (SMB) on your home network: browse them on a phone or tablet, play a slideshow on the TV, and cull a shoot by deleting the misses right on the share. Nothing is copied to the device and nothing leaves your network.

[Download](https://github.com/thejohnd0e/fotolan/releases/latest) · [Report an issue](https://github.com/thejohnd0e/fotolan/issues)

## Features

- **Finds your servers.** "Add server" looks for computers and NAS boxes on the home network, also with a VPN on, then lists their shared folders. Add a whole share or any folder inside it, or type an address by hand.
- **Phones, tablets and TVs in one APK.** Touch screens get a touch interface; Android TV gets one made for the remote, with every screen reachable by the arrows and OK alone.
- **Browsing.** Folder covers and photo thumbnails, a viewer that pages through a folder, pinch and double-tap zoom, EXIF orientation. Favourite folders sit at the top of the home screen.
- **New photos first.** Folders are sorted by when a file appeared on the share, or by name, in the folder and in the viewer alike. Pull down (on a TV, press Refresh) and what was just copied shows up at the top.
- **Slideshows.** Any folder, shuffled or in order, 3 to 60 seconds per photo. Opening a photo never starts one, and the slideshow on start is off unless you turn it on.
- **Culling.** Delete a photo in the viewer and the next one opens at once, with Undo. Pick several photos, or delete a whole folder. RAW and XMP files go with their JPEG (a setting).
- **A trash, not erasing.** "Deleted" photos move into the hidden `.fotolan-trash` folder of their share. Restore them any time, or empty the trash after a confirmation that names the count and size.
- **Updates from GitHub.** The app checks this repository's releases, downloads the new APK, verifies its SHA-256 and signature, and asks before installing. It can be turned off in About.

## Requirements

- Android 8.0 or newer: phone, tablet, or Android TV / Google TV.
- A computer or NAS sharing folders over SMB 2 or 3: Windows, macOS, Samba on Linux, Synology, QNAP and similar.
- A user name and password for the share, or a share open to guests. Guest access is used only when you choose it.
- Deleting needs write access to the share; read-only shares can still be browsed.

## Install

Download `FotoLAN-<version>.apk` from the [latest release](https://github.com/thejohnd0e/fotolan/releases/latest) and open it on the device; Android asks once to allow installing from that app. On a TV, use a file manager or `adb install`. Later versions install from inside the app.

## Privacy

FotoLAN talks to the servers you add and to GitHub, to check for updates. Passwords are encrypted with the Android Keystore. Thumbnails are cached on the device (at most 100 MB) and removed with their server. There are no ads, accounts, analytics or trackers.

## Build

Requirements: JDK 17 and the Android SDK (AGP downloads the missing platform). Put `sdk.dir` in `local.properties`.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
# Instrumented tests on a connected device or emulator
./gradlew :app:connectedDebugAndroidTest
```

Live SMB tests are skipped unless configured: create `~/.fotolan/smb-test.properties` (or point `FOTOLAN_SMB_TEST` at a file) with `host`, `authShare`, `guestShare`, `username` and `password`; on an emulator pass `-Pandroid.testInstrumentationRunnerArguments.fotolanSmbHost=<host>` and `...fotolanSmbGuestShare=<share>`. Use test shares with a few photos.

### Release builds

`assembleRelease` is signed only from the environment variables `FOTOLAN_KEYSTORE_FILE`, `FOTOLAN_KEYSTORE_PASSWORD`, `FOTOLAN_KEY_ALIAS` and `FOTOLAN_KEY_PASSWORD`; without them it stops instead of falling back to a debug key. Pushing a tag `v<versionName>` runs [`release.yml`](.github/workflows/release.yml), which signs with repository secrets and publishes the APK with `SHA256SUMS.txt`; a tag with a hyphen (`v0.7.0-beta1`) becomes a pre-release. Raise `versionCode` for every release.

## Built with

Kotlin, Jetpack Compose and Compose for TV, [SMBJ](https://github.com/hierynomus/smbj), DataStore and ExifInterface.

## License

[MIT](LICENSE)
