<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" height="96" alt="tML Pocket Hoster icon" />

<h1>tML Pocket Hoster</h1>

**Host Terraria and tModLoader servers from your phone or PC. No root, no setup by hand, Steam Workshop mods built in.**

![Android 8+](https://img.shields.io/badge/Android-8%2B-278557?logo=android&logoColor=white)
![iOS 15+](https://img.shields.io/badge/iOS-15%2B-000000?logo=apple&logoColor=white)
![Windows · Linux](https://img.shields.io/badge/PC-Windows%20%7C%20Linux-0078D4?logo=windows&logoColor=white)
[![GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-e56b24)](LICENSE)
[![Discord members](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fdiscord.com%2Fapi%2Fv10%2Finvites%2F96U5MwkqQG%3Fwith_counts%3Dtrue&query=%24.approximate_member_count&label=Discord&suffix=%20members&logo=discord&logoColor=white&color=5865F2)](https://discord.gg/96U5MwkqQG)

A companion to [tML Pocket Launcher](https://github.com/FireworkSky/tML-Pocket-Launcher): play on one device, host on another.

<img src="docs/Screenshot_20261226-140704.png" width="300" alt="tML Pocket Hoster home screen: an online Terraria server with its world cover, players, RAM, uptime and Public IP address" />

</div>

## Features

- **Pixel Worlds** — Every server gets an animated pixel-art world cover, with live players, RAM and uptime at a glance.
- **Terraria and tModLoader** — Host vanilla or modded dedicated servers. A five-step Create wizard sets world size, difficulty, seed, players and port.
- **Steam Workshop mods** — Browse and download mods, enable them per server, and fetch missing dependencies.
- **Public IP** — Friends join from anywhere through a free frp relay. The tunnel client installs itself; without it, the app shows your local address for players on the same network.
- **Console** — Live server output with start, stop, restart and commands.
- **Files** — A file manager for each server: import, export, ZIP, rename and edit.
- **Performance** — Per-server RAM allocation and hosting that keeps running in the background.
- **One-tap setup** — The app downloads the runtime and server files it needs. Nothing to configure by hand.

## Platforms

| Platform | How servers run | Status |
| --- | --- | --- |
| **Android 8+** (ARM64, ARM32) | Debian 13 in PRoot: tModLoader on .NET 8, Terraria on Mono | Main platform |
| **iOS 15+** | In-app Mono runtime, tModLoader patched to run without JIT | Sideload only, experimental |
| **Windows and Linux** | Native .NET 8 and Mono | Desktop port |

## Getting it

Download the latest APK (Android), IPA (iOS, sideload) or installer (Windows / Linux) from [Releases](https://github.com/ItzOliverGuys/tML-Pocket-Hoster/releases/latest). Every Android build is signed with the same key, so new versions install over old ones. You can also build the app yourself (see [Build](#build)).

<details>
<summary>Compatibility and limits</summary>

- **Terraria** servers run the official dedicated server from terraria.org. Server files are downloaded on your device and never bundled with the app.
- **tModLoader** mod compatibility and performance depend on your device and how much RAM you give the server.
- **ARM32** phones may not have enough memory for large modpacks.
- **iOS** can't be distributed through the App Store; it's installed by sideloading.
- Android may stop background apps to save battery. Allow the app to run in the background for long sessions.

</details>

## Community and contact

[Discord](https://discord.gg/96U5MwkqQG) · [QQ group](https://qm.qq.com/q/260HNI4rsU) · [Issues](https://github.com/ItzOliverGuys/tML-Pocket-Hoster/issues)

When reporting an issue, include your device, OS version, app version, server type and version, steps to reproduce, and the console output.

## Support us

[Patreon](https://www.patreon.com/cw/tMLPocketLauncher) · [Afdian (爱发电)](https://ifdian.net/a/FireworkSky)

## Thanks

Thank you to the **tModLoader team** and everyone who contributes to the mod loader, its APIs and its documentation, and to **FireworkSky** and the [tML Pocket Launcher](https://github.com/FireworkSky/tML-Pocket-Launcher) contributors. Thanks also to the [Termux PRoot](https://github.com/termux/proot) and [SteamKit](https://github.com/SteamRE/SteamKit) projects. [tModLoader on GitHub](https://github.com/tModLoader/tModLoader)

## Build

<details>
<summary>Build instructions and repository layout</summary>

### Prerequisites

- JDK 17
- Android SDK Platform 36 and the Android NDK
- .NET SDK 8 (Workshop bridge and runtime check)
- Rust with the `aarch64-linux-android` and `armv7-linux-androideabi` targets (UI renderer)
- Xcode on macOS, for iOS

The native parts (PRoot, `hide_android.so`, the Rust renderer, the .NET helpers and the iOS runtime) are built by the CI workflows in [`.github/workflows`](.github/workflows). Follow their steps to build them locally.

### Gradle

```bash
git clone https://github.com/ItzOliverGuys/tML-Pocket-Hoster.git
cd tML-Pocket-Hoster

./gradlew assembleDebug                              # Android, universal debug APK
./gradlew assembleDebug -PtargetAbi=arm64-v8a        # Android, one ABI only
./gradlew testDebugUnitTest                          # Android unit tests
./gradlew :desktopApp:run                            # Windows / Linux
```

iOS is built from `iosApp/` with Xcode; see [`docs/ios-port.md`](docs/ios-port.md).

### Layout

| Directory | Responsibility |
| --- | --- |
| `app/` | Android app, server host service, installer, file provider |
| `shared/` | Kotlin Multiplatform domain code shared by every platform |
| `sharedUi/` | Compose Multiplatform screens and theme |
| `composeApp/`, `iosApp/` | iOS app and its embedded runtime |
| `desktopApp/` | Windows and Linux app |
| `native/` | PRoot, the Android shim, the Rust renderer and native helpers |
| `workshop-bridge/` | .NET Steam Workshop helper built on SteamKit2 |
| `docs/` | Developer notes and screenshots |

</details>

## License

tML Pocket Hoster is licensed under the GNU General Public License v3.0, the same license as tML Pocket Launcher. [Full license](LICENSE)

Terraria, tModLoader and Steam marks belong to their respective owners. [Third-party notices](THIRD_PARTY_NOTICES.md)

<details>
<summary>Third-party components and licenses</summary>

### Included in the app

| Library | Copyright / attribution | License | Official link |
| --- | --- | --- | --- |
| PRoot 5.1.107.105 | PRoot and Termux contributors | GPL-2.0-or-later | [termux/proot](https://github.com/termux/proot) |
| libtalloc 2.5.0 | Samba Team | LGPL-3.0-or-later | [samba.org](https://www.samba.org/ftp/talloc/) |
| SteamKit2 3.5.0 | Ryan Stecker & SteamRE Team | LGPL-2.1 | [SteamRE/SteamKit](https://github.com/SteamRE/SteamKit) |
| protobuf-net 3.4.30 | Marc Gravell | Apache-2.0 | [protobuf-net](https://github.com/protobuf-net/protobuf-net) |
| ZstdSharp.Port 0.8.8 | Oleg Stepanischev | MIT | [oleg-st/ZstdSharp](https://github.com/oleg-st/ZstdSharp) |
| System.IO.Hashing 10.0.12 | .NET Foundation | MIT | [dotnet/runtime](https://github.com/dotnet/runtime) |
| Apache Commons Compress 1.28.0 | The Apache Software Foundation | Apache-2.0 | [Apache Commons](https://commons.apache.org/proper/commons-compress/) |
| Jetpack Compose & AndroidX | Google / Android Open Source Project | Apache-2.0 | [AndroidX](https://developer.android.com/jetpack/androidx) |
| Kotlin & kotlinx.coroutines | JetBrains | Apache-2.0 | [JetBrains/kotlin](https://github.com/JetBrains/kotlin) |

### Downloaded on your phone (not included in the app)

| Component | License | Source |
| --- | --- | --- |
| Debian 13 and apt packages (Mono, ICU…) | Per package | [Debian](https://www.debian.org/) |
| .NET 8 Runtime | MIT | [Microsoft](https://dotnet.microsoft.com/) |
| tModLoader | MIT | [tModLoader/tModLoader](https://github.com/tModLoader/tModLoader) |
| Terraria Dedicated Server | Proprietary, © Re-Logic | [terraria.org](https://terraria.org/) |
| frp client | Apache-2.0 | [fatedier/frp](https://github.com/fatedier/frp) |

</details>

## Disclaimer

tML Pocket Hoster is an unofficial, fan-made app. It is not affiliated with, endorsed or sponsored by Re-Logic, the tModLoader team, or Valve. Terraria is a trademark of Re-Logic. Steam and the Steam Workshop are trademarks of Valve Corporation.
