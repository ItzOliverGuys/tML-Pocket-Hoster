<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="112" height="112" alt="tML Pocket Hoster icon" />

<h1>tML Pocket Hoster</h1>

<p><strong>Host Terraria and tModLoader servers from your phone or PC.</strong><br/>
No root, nothing to set up by hand, Steam Workshop mods built in.</p>

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/iOS-15%2B%20(sideload)-000000?logo=apple&logoColor=white" alt="iOS 15+ (sideload)" />
  <img src="https://img.shields.io/badge/Windows-x64-0078D4?logo=windows&logoColor=white" alt="Windows x64" />
  <img src="https://img.shields.io/badge/Linux-x64-FCC624?logo=linux&logoColor=black" alt="Linux x64" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-e56b24" alt="License: GPL-3.0" /></a>
</p>

<p>
  <a href="https://github.com/ItzOliverGuys/tML-Pocket-Hoster/actions/workflows/android-build.yml"><img src="https://github.com/ItzOliverGuys/tML-Pocket-Hoster/actions/workflows/android-build.yml/badge.svg?branch=main" alt="Android build" /></a>
  <a href="https://github.com/ItzOliverGuys/tML-Pocket-Hoster/actions/workflows/desktop-build.yml"><img src="https://github.com/ItzOliverGuys/tML-Pocket-Hoster/actions/workflows/desktop-build.yml/badge.svg?branch=main" alt="PC build" /></a>
  <a href="https://github.com/ItzOliverGuys/tML-Pocket-Hoster/actions/workflows/ios-build.yml"><img src="https://github.com/ItzOliverGuys/tML-Pocket-Hoster/actions/workflows/ios-build.yml/badge.svg?branch=main" alt="iOS build" /></a>
</p>

<p>
  <a href="https://github.com/ItzOliverGuys/tML-Pocket-Hoster/stargazers"><img src="https://img.shields.io/github/stars/ItzOliverGuys/tML-Pocket-Hoster?style=flat&logo=github&color=f5c518" alt="GitHub stars" /></a>
  <a href="https://discord.gg/96U5MwkqQG"><img src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fdiscord.com%2Fapi%2Fv10%2Finvites%2F96U5MwkqQG%3Fwith_counts%3Dtrue&query=%24.approximate_member_count&label=Discord&suffix=%20members&logo=discord&logoColor=white&color=5865F2" alt="Discord members" /></a>
</p>

<p>
  <a href="#-features">Features</a> ·
  <a href="#-platforms">Platforms</a> ·
  <a href="#-getting-started">Getting started</a> ·
  <a href="#-play-with-friends">Play with friends</a> ·
  <a href="#-terra-awg--mod-world-studio">Terra AWG</a> ·
  <a href="#-building-from-source">Build</a> ·
  <a href="#-translations">Translations</a>
</p>

<img src="docs/Screenshot_20261226-140704.png" width="300" alt="tML Pocket Hoster home screen: an online Terraria server with its world cover, players, RAM, uptime and Public IP address" />

<sub>A companion to <a href="https://github.com/FireworkSky/tML-Pocket-Launcher">tML Pocket Launcher</a>: play on one device, host on another.</sub>

</div>

---

## ✨ Features

| | |
| --- | --- |
| 🌳 **Terraria and tModLoader** | Host vanilla Terraria or modded tModLoader dedicated servers. |
| 🪄 **Create wizard** | Step by step: world size, difficulty, seed, max players, port and RAM. |
| 📦 **One-tap setup** | The app downloads the runtime and the official server files it needs, with progress on the Installations screen. |
| 🧩 **Mods & Steam Workshop** | Browse and download Workshop mods, manage `.tmod` files and Mod Packs per server, and check missing dependencies before Start. |
| 🌐 **Public IP** | Friends join from anywhere through a free frp relay (freefrp.com). Same Wi-Fi works without it. |
| 🖥️ **Console** | Live server output, start / stop / restart and commands, one session per server. |
| 📁 **File manager** | Per-server files: import, export, ZIP, rename and edit. |
| 📊 **Live stats** | Players, RAM and uptime on every server card, plus live CPU usage in the Console. |
| 🗺️ **World picker** | Choose which world to load when a server has several. |
| ✅ **Verified on this device** | Once a server version starts on your device, the app marks it as verified there. |
| 🌍 **Terra AWG + Mod World Studio** | Generate custom worlds and bake mod WorldGen into them (Android and PC). |
| ☁️ **Cloud Sync** | Sign in with Discord to share worlds, ModConfigs and mods with friends across PC and mobile. |
| 🎨 **Pixel Worlds** | Every server gets an animated pixel-art world cover. |
| 🌙 **Background hosting** | Servers keep running while the app is in the background. |

## 📱 Platforms

| Platform | Architectures | Package | How servers run | Status |
| --- | --- | --- | --- | --- |
| **Android 8.0+** (API 26) | ARM64 (`arm64-v8a`), ARMv7 (`armeabi-v7a`) | APK | Debian 13 in PRoot: tModLoader on .NET 8, Terraria on Mono | Main platform |
| **Windows** | x64 | `.exe` installer | Native .NET 8 and the official server | Desktop port |
| **Linux** | x64 | `.deb` package | Native .NET 8 and the official server | Desktop port |
| **iOS 15+** | ARM64 | Unsigned IPA (sideload) | In-app Mono runtime, interpreter only | Experimental |

<details>
<summary><b>Compatibility and limits</b></summary>

- **Terraria** servers run the official dedicated server from terraria.org. Server files are downloaded on your device and never bundled with the app.
- **tModLoader** mod compatibility and performance depend on your device and how much RAM you give the server.
- **ARMv7** phones may not have enough memory for large modpacks.
- **iOS** can't be distributed through the App Store, so it's installed by sideloading. iOS has no JIT, so everything runs interpreted; tModLoader can start once per app session (restart the app for another run). Public IP needs a build that includes the in-app frp library.
- **Terra AWG** is available on Android and PC, not on iOS.
- Android may stop background apps to save battery. Allow the app to run in the background for long sessions.

</details>

## 🚀 Getting started

<p align="center">
  <a href="https://github.com/ItzOliverGuys/tML-Pocket-Hoster/releases/latest"><img alt="Download latest release" src="https://img.shields.io/github/v/release/ItzOliverGuys/tML-Pocket-Hoster?label=Download&style=for-the-badge&color=84cc16"></a>
</p>

**[⬇️ Download the latest release](https://github.com/ItzOliverGuys/tML-Pocket-Hoster/releases/latest)**: Android APK (ARM64 / ARMv7), Windows `.exe`, Linux `.deb` and the unsigned iOS `.ipa`. You can also [build the app yourself](#-building-from-source).

<details>
<summary><b>🤖 Android</b></summary>

1. Install the APK for your phone (ARM64 for most modern phones, ARMv7 for older ones).
2. Open the app and let it install the required components: a Debian 13 environment, plus .NET 8 for tModLoader or Mono for Terraria.
3. Tap **Create (+)**, pick Terraria or tModLoader and go through the wizard.
4. Add mods in **Files** or **Mods & Workshop** if you want, then press **Start**. The world is generated on first start.

Every Android build is signed with the same key, so new versions install over old ones.

</details>

<details>
<summary><b>🪟 Windows / 🐧 Linux</b></summary>

1. Install the `.exe` (Windows x64) or the `.deb` (Linux x64, e.g. `sudo apt install ./tML-Pocket-Hoster-*.deb`).
2. Open the app. It uses a .NET 8 runtime already on your PATH, or downloads one into its own folder.
3. Create a server and press **Start**. The official server files are downloaded on demand.

</details>

<details>
<summary><b>🍎 iOS (sideload)</b></summary>

1. Sideload the unsigned IPA with a tool that re-signs it, such as AltStore, Sideloadly or TrollStore.
2. Server files live in **Files → On My iPhone → Pocket Hoster → tML Pocket Hoster**.
3. Install the server from the app, or drop a `tModLoader.zip` you downloaded yourself into that folder, then create a server and press **Start**.

iOS support is experimental. Keep the app open or in the background while hosting.

</details>

## 🤝 Play with friends

| Where are your friends? | What to use |
| --- | --- |
| 🏠 **Same Wi-Fi** | Nothing to set up. The server card shows your local address and port; friends join it directly. |
| 🌍 **Anywhere else** | Turn on **Public IP** when creating the server, or later in **Server settings → Network**. The app starts an frp tunnel through the free freefrp.com relay and shows the public address to share. It works behind CGNAT, no port forwarding needed. |

If the tunnel can't connect, the app says so, and players on the same Wi-Fi can still join on the server's port.

**Cloud Sync** (Discord sign-in) lets friends take turns hosting the same world: create a group, share its invite code, and push or pull the world and mods across PC and mobile. Auto-sync can run on Start and Stop.

## 🌍 Terra AWG + Mod World Studio

Build a world before the server ever starts, on **Android and PC**:

- 🧭 **Step-by-step wizard**: pick the target server, name the world, then set size (Small, Medium, Large or custom), difficulty, evil biome, spawn, biome layout and more, and review before generating.
- 🎛️ **Presets** such as Balanced AWG, Shattered Isles, Sunken World, Hardmode Start, Double Trouble and Pure Sanctuary.
- 🧬 **Two generator versions**: one for Terraria 1.4.4.9 and tModLoader, one for Terraria 1.4.5.
- 🧩 **Mod WorldGen injection**: runs headless tModLoader with the bundled `PocketHosterAwgBridge` mod on top of the generated world, so selected content mods add their biomes, ores and chests. The bridge removes itself afterwards.
- 🗺️ **Map preview**: an optional full-world map PNG (hidden behind a spoiler guard), with a Base / Modded toggle.

The finished world is imported straight into the server.

## 🔨 Building from source

<details>
<summary><b>Prerequisites</b></summary>

- JDK 17
- Android SDK Platform 36 and the Android NDK
- .NET SDK 8 (Workshop bridge, AWG bridge, runtime check)
- Rust with the `aarch64-linux-android` and `armv7-linux-androideabi` targets (UI renderer)
- macOS with Xcode and XcodeGen, for iOS

The native parts (PRoot, `hide_android.so`, the Rust renderer, Terra AWG, the .NET helpers and the iOS runtime) are built by the CI workflows in [`.github/workflows`](.github/workflows). Follow their steps to build them locally.

</details>

<details>
<summary><b>Gradle and Xcode commands</b></summary>

```bash
git clone https://github.com/ItzOliverGuys/tML-Pocket-Hoster.git
cd tML-Pocket-Hoster

# Android
./gradlew testDebugUnitTest                          # unit tests
./gradlew assembleDebug                              # debug APK (arm64-v8a, armeabi-v7a, x86_64)
./gradlew assembleDebug -PtargetAbi=arm64-v8a        # one ABI only (or armeabi-v7a / x86_64)

# Windows / Linux
./gradlew :shared:desktopTest :desktopApp:test       # tests
./gradlew :desktopApp:run                            # run the PC app
./gradlew :desktopApp:packageExe                     # Windows .exe installer (on Windows)
./gradlew :desktopApp:packageDeb                     # Linux .deb (on Linux)

# iOS (macOS)
./gradlew :shared:downloadMonoRuntimeIosArm64 :shared:downloadMonoRuntimeIosSimulatorArm64
cd iosApp && xcodegen generate && cd ..
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Release \
  -sdk iphoneos -destination 'generic/platform=iOS' \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build
```

More on the iOS port: [`docs/ios-port.md`](docs/ios-port.md). Developer notes: [`docs/DEVELOPER_NOTES.md`](docs/DEVELOPER_NOTES.md).

</details>

<details>
<summary><b>Project structure</b></summary>

| Directory | Responsibility |
| --- | --- |
| `app/` | Android app: server host service, installer, file provider |
| `shared/` | Kotlin Multiplatform core shared by every platform, including the iOS engine |
| `sharedUi/` | Compose Multiplatform screens, theme and translations |
| `composeApp/` | Compose UI framework for iOS |
| `iosApp/` | Xcode app (XcodeGen spec) and its embedded .NET runtime |
| `desktopApp/` | Windows and Linux app |
| `awg-bridge/` | `PocketHosterAwgBridge` tModLoader mod for Mod WorldGen injection |
| `workshop-bridge/` | .NET Steam Workshop helper built on SteamKit2 |
| `native/` | PRoot, the Android shim, the Rust renderer, Terra AWG, iOS frpc and other native helpers |
| `docs/` | Developer notes, release notes and screenshots |

</details>

## 🌐 Translations

The app is available in **English, Russian, Spanish and Simplified Chinese**. Pick a language in **Settings → Language**.

<details>
<summary><b>Add a new language</b></summary>

1. Copy `sharedUi/src/commonMain/composeResources/values/strings.xml` to `values-xx/strings.xml` (for example `values-de`) and translate it. The language appears in Settings automatically; no code change needed.
2. Add the language code to `CFBundleLocalizations` in `iosApp/iosApp/Info.plist`, for example `<string>de</string>`.
3. Open a pull request.

</details>

## 💬 Community and contributing

[Discord](https://discord.gg/96U5MwkqQG) · [QQ group](https://qm.qq.com/q/260HNI4rsU) · [Issues](https://github.com/ItzOliverGuys/tML-Pocket-Hoster/issues)

Bug reports, translations and pull requests are welcome. When reporting an issue, include your device, OS version, app version, server type and version, steps to reproduce, and the console output.

Support the tML Pocket project: [Patreon](https://www.patreon.com/cw/tMLPocketLauncher) · [Afdian (爱发电)](https://ifdian.net/a/FireworkSky)

## 🙏 Credits

- **[ItzOliverGuy](https://github.com/ItzOliverGuy)** / **[ItzOliverGuys](https://github.com/ItzOliverGuys)**: creator and maintainer
- **[KinglessCrown](https://github.com/KinglessCrown)**: Windows and Linux port, Terra AWG + Mod World Studio, Android mod WorldGen injection, Workshop and mods, Public IP relay work
- **[Khuraie](https://github.com/Khuraie)**: Discord sign-in, Cloud Sync and Shared Servers, Pixel Worlds across the app
- **SonicRus**: Russian translation
- The **tModLoader team** and everyone who contributes to the mod loader, its APIs and its documentation ([tModLoader on GitHub](https://github.com/tModLoader/tModLoader))
- **FireworkSky** and the [tML Pocket Launcher](https://github.com/FireworkSky/tML-Pocket-Launcher) contributors
- [Termux PRoot](https://github.com/termux/proot), [SteamKit](https://github.com/SteamRE/SteamKit) and [frp](https://github.com/fatedier/frp)

## 📄 License

tML Pocket Hoster is licensed under the [GNU General Public License v3.0](LICENSE), the same license as tML Pocket Launcher. See also the [third-party notices](THIRD_PARTY_NOTICES.md).

<details>
<summary><b>Third-party components and licenses</b></summary>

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

### Downloaded on your device (not included in the app)

| Component | License | Source |
| --- | --- | --- |
| Debian 13 and apt packages (Mono, ICU…) | Per package | [Debian](https://www.debian.org/) |
| .NET 8 Runtime | MIT | [Microsoft](https://dotnet.microsoft.com/) |
| tModLoader | MIT | [tModLoader/tModLoader](https://github.com/tModLoader/tModLoader) |
| Terraria Dedicated Server | Proprietary, © Re-Logic | [terraria.org](https://terraria.org/) |
| frp client | Apache-2.0 | [fatedier/frp](https://github.com/fatedier/frp) |

</details>

## ⚠️ Disclaimer

tML Pocket Hoster is an unofficial, fan-made app. It is **not affiliated with, endorsed or sponsored by Re-Logic, the tModLoader team, or Valve**.

**Terraria is not included.** The app downloads the official dedicated server files from their original sources (terraria.org and tModLoader's GitHub releases) on your device. To play, you and your friends need your own legal copy of Terraria.

Terraria is a trademark of Re-Logic. Steam and the Steam Workshop are trademarks of Valve Corporation.
