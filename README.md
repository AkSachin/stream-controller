<p align="center">
  <img src="tv/src/main/res/drawable-xxxhdpi/stream_banner.png" width="520" alt="Stream Controller">
</p>

# <img src="desktop/StreamLogo.png" width="36" alt=""> Stream Controller

Send a video link from your Android phone or Windows PC to VLC on an Android TV or Google TV. The TV plays the video directly. You can put your phone down or close the PC app while it plays.

[Install on TV](#1-install-on-your-tv) · [Get the controller](#2-install-a-controller) · [Pair](#3-pair-your-controller) · [Play a test video](#4-play-your-first-video) · [Troubleshooting](#troubleshooting)

## What you need

| Device | Install |
| --- | --- |
| Android TV or Google TV | [VLC for Android](https://play.google.com/store/apps/details?id=org.videolan.vlc) **and** [Stream Controller Receiver](https://github.com/AkSachin/stream-controller/releases/latest/download/StreamController-tv.apk) |
| Android phone | [Download the phone APK](https://github.com/AkSachin/stream-controller/releases/download/v1.6.2/StreamController-phone-1.6.apk) |
| Windows 10 or 11 | [Download Windows Setup](https://github.com/AkSachin/stream-controller/releases/download/v1.6.2/StreamController-Windows-Setup-1.6.exe) |

You need the TV and **one** controller. Both Android apps require Android 8.0 or later. Only the TV needs VLC. You can add more later. Connect them to the same trusted home network. A TV connected by Ethernet also works if the controller is on the same network.

**[Release v1.6.2](https://github.com/AkSachin/stream-controller/releases/tag/v1.6.2)** updates the TV receiver only. Already using v1.6 on your phone or PC? Keep it and update the TV using the same Downloader code. Install over the existing receiver to keep your pairings. If you’re upgrading from v1.5 or earlier, update each controller to v1.6 as well and pair it with the TV.

## 1. Install on your TV

Use your physical TV remote for these steps.

1. Open the TV’s **Google Play Store**. Search for **VLC for Android** by VideoLAN. Install it, open it once and finish its setup. Press **Home**.
2. Install and open [Downloader by AFTVnews](https://play.google.com/store/apps/details?id=com.esaba.downloader) from the Play Store.
3. In Downloader’s **Home** tab, enter **`8232187`** in the address box and select **Go**. Wait for the countdown. The download should come from the **AkSachin/stream-controller** GitHub release and be named **StreamController-tv.apk**.
4. If Android blocks installation, select **Settings** and allow **Install unknown apps** for **Downloader**. Press **Back** and choose **Install**. If the prompt disappeared, open **Files** in Downloader and select the downloaded APK. You can turn the installation permission off again afterward.
5. Select **Open**. If you already closed the installer, open **Stream Controller Receiver** from the TV’s Apps list.
6. Select **Enable Play from Home**. Under **Display over other apps**, find **Stream Controller Receiver** and allow it. Press **Back** to return to the receiver, then select **Continue**. This lets it open VLC while you’re on the TV home screen.
7. Look for the green **Receiver running** indicator. If the receiver is stopped, select **Start receiver**. Keep the app open for pairing. In v1.6.2 you’ll also see **Pair device** beside **Stop receiver**. It starts automatically when the TV boots.

| First launch | Receiver running (v1.6 shown) |
| :---: | :---: |
| ![TV setup showing Enable Play from Home](docs/screenshots/tv-setup.png) | ![Running receiver with an example TV name and IP address](docs/screenshots/tv.png) |

<details>
<summary>Can’t find Downloader on the TV?</summary>

Download the [TV APK](https://github.com/AkSachin/stream-controller/releases/latest/download/StreamController-tv.apk) on a computer. Copy it to a USB drive, connect it to the TV and open the APK with a TV file manager. If prompted, allow installations from that file manager. Continue at step 5. You can use the same direct link or Downloader code for future TV updates.

</details>

## 2. Install a controller

### Android phone

1. Open this page on your phone and tap [Download the phone APK](https://github.com/AkSachin/stream-controller/releases/download/v1.6.2/StreamController-phone-1.6.apk). The Downloader code above is for the TV only.
2. Open the download from your notifications or **Files → Downloads**. An APK is an Android app installer.
3. If prompted, tap **Settings → Allow from this source** for the browser or file manager you used. Return to the installer and tap **Install → Open**. You can turn this permission off after installation.

### Windows PC

1. Close any previous copy of Stream Controller. Download and run [Windows Setup](https://github.com/AkSachin/stream-controller/releases/download/v1.6.2/StreamController-Windows-Setup-1.6.exe).
2. Confirm the installation for your Windows account. Open **Start**, search for **Stream Controller** and launch it.

The Windows packages are unsigned. If Windows reports an unknown publisher, check the download source and compare its SHA-256 hash with [SHA256SUMS.txt](https://github.com/AkSachin/stream-controller/releases/download/v1.6.2/SHA256SUMS.txt) before proceeding. The Windows controller requires .NET Framework 4.8.

Prefer another package? Choose the [Portable EXE](https://github.com/AkSachin/stream-controller/releases/download/v1.6.2/StreamController-Windows-Portable-1.6.exe) to run without installing, or use the [MSI](https://github.com/AkSachin/stream-controller/releases/download/v1.6.2/StreamController-Windows-1.6.msi) for Windows Installer.

## 3. Pair your controller

| What you see | Where it goes |
| --- | --- |
| **8232187** | Enter in Downloader to get the TV app. |
| Eight-character identity check | Compare it on the two screens. No typing required. |
| Six-digit streaming code | Enter it in Stream Controller on your phone or PC. |
| Optional six-character remote code | Enter it only when setting up the [TV remote](#use-the-tv-remote). |

1. Leave **Stream Controller Receiver** visible on the TV. On your phone tap **Find TV**, or click **Find TVs** on Windows. Select the name shown on your TV. On Windows you can also type the TV’s IP address under **Connect by IP address** and click **Add**.
2. On **TV receiver v1.6.2 or later**, first choose **Pair device** on the TV with its remote. Within two minutes, select **Pair device** on the controller. On earlier v1.6 receivers, start this step on the controller.
3. Compare the **eight-character check** on both screens. If they match and you recognize the device, type the **six digits shown on your TV** into the controller and choose **Confirm**. The code expires after two minutes. Cancel unexpected requests.
4. When you see **Video URL**, you’re paired. Repeat for each additional controller. You can now leave the TV app.

| Pairing on Android | Ready to play | Optional TV remote |
| :---: | :---: | :---: |
| ![Enter the one-time code shown on the TV](docs/screenshots/phone-pair.png) | ![Phone controller with a selected TV, video link and VLC playback timeline](docs/screenshots/android.png) | ![Android TV remote with D-pad and media controls](docs/screenshots/dpad.png) |

**Windows controller with the optional remote open**

[![Windows controller with TV list, playback timeline, history and remote](docs/screenshots/windows.png)](docs/screenshots/windows.png)

[View Windows in light mode](docs/screenshots/windows.light.png) · Screenshots use sample devices and playback data. Use the code and IP address from your own TV.

**Remove access** from **Settings → Paired devices** on the TV. Select a device and confirm **Remove**, even when it’s offline. Streaming approvals have no expiry. Clearing app data or reinstalling can require a new code. Android TV manages its own remote pairing separately. Keep the receiver on your trusted home network and never forward its ports to the internet.

### Local network access

Receiver v1.6.2 binds playback (TCP 8765) and optional PC mouse control (TCP 8766) to the TV’s private IPv4 address on Wi-Fi or Ethernet. Connect controllers to the same subnet. Guest Wi-Fi, separate VLANs, VPNs and IPv6-only networks may prevent connections. Never forward these ports or expose the TV through a public proxy. Turn off wireless debugging when you finish development.

Nearby devices can still discover the TV name and receiver ID. Playback information and commands require a valid pairing. Only share the code with your own controller. If a device is lost, revoke it from **Settings → Paired devices** and remove its Android TV remote pairing in the TV’s system settings.

## 4. Play your first video

Copy this short [MDN sample video](https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4) link.

```text
https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4
```

Paste it into **Video URL** and select **Play on TV**. VLC should open on your TV and play a flower clip. For your own videos, use a direct HTTP or HTTPS media link that the TV can access without a browser sign-in.

- The **clipboard** icon pastes and plays in one action.
- Use **Play**, **Pause**, and **Stop** to control playback. Sending a new link replaces the stream on the selected TV. Switching TVs by itself does not interrupt playback.
- For subtitles, select a UTF-8 SRT file up to 2 MB before playing, or choose **Add SRT to current stream**. VLC reopens the stream and attempts to resume. Live and non-seekable streams may restart.
- **Play again** requests VLC's saved position when available. History stores up to 100 links per TV on each controller independently. Use **Remove** for one link or **Clear history** for the selected TV. Subtitle files are not stored in history.

Both controllers default to dark mode. Use the switch in the header to change themes.

### Seek and resume across links

On your TV, open Stream Controller Receiver and select **Settings → VLC progress & resume → Open TV settings**. Grant notification access to **Stream Controller VLC progress**. Android grants broad access. The receiver uses it to query VLC media sessions and does not process notifications. Paired controllers can see VLC playback status and control playback.

For videos with a known duration, the timeline above **Play**, **Pause**, and **Stop** shows elapsed time on the left and time remaining on the right. Click or drag to seek when VLC supports it. Live streams may have no timeline. The TV pauses progress estimates when it detects buffering. For videos without an active audio track, this depends on VLC reporting the stall.

The TV remembers positions across phone and Windows controllers. Paste a fresh URL ending in the same filename and extension to resume. Matching uses the decoded, case-sensitive filename and ignores the host, folders and query string. Unrelated files with identical names can share a position. Only positions recorded by the updated receiver are available for this feature.

## Use the TV remote

Select a TV and tap the round remote icon beside the theme switch. On Android it opens a dedicated screen. On Windows the remote opens beside the player. The filled icon indicates that the remote is open. Tap it again to close it.

On first use, enter the six-character code shown on your TV. Pair each phone or PC separately. The remote uses Android TV Remote Service. Regular streaming works without this pairing step.

| Control | How to use it |
| --- | --- |
| Navigation | Use the D-pad arrows and **OK**. Windows also has a [Mouse mode](#windows-mouse-mode) for pointing at controls on the TV. |
| Playback | Use **Play/Pause**, **Stop**, **Previous**, **Next**, **Rewind** and **Fast forward**. The TV app determines the seek interval and which commands work. |
| Keyboard | Focus a text field on the TV. Open the keyboard icon on Android or **Keys** on Windows, type your text and send it. Use **Enter** to submit the search on the TV. |
| Captions and audio | **CC** toggles captions in supported apps. For audio tracks, choose **More → Audio**. To load an external SRT in VLC, use the main controller. |
| More | Open the number pad, change channels, search or switch TV input. Hold a direction, volume or channel button to repeat it. |
| Windows shortcuts | With the remote focused, use arrows to move, Enter to select, Backspace to go back and Space to play or pause. |

Available commands depend on the TV and the active app. A sleeping TV may disconnect from Wi-Fi. **Assist** invokes the TV assistant without sending microphone audio from your controller.

### Windows mouse mode

Mouse mode requires the updated Windows app and TV receiver. Phone navigation uses the D-pad.

1. Open the TV receiver and select **Settings → PC mouse → Mouse accessibility**. Enable **Stream Controller PC mouse** and return to the receiver. This grants cross-app gesture access and access to active window controls. Only enable it for a PC you trust.
2. On Windows, select that TV, open its paired remote and click **Mouse**. When prompted, compare the codes on both screens. Approve the PC on the TV only if the codes match. Mouse approval is separate from normal remote pairing and uses mutual TLS on TCP 8766.
3. Move the mouse to point. Left-click to tap, right-click for Back, or drag and release to send a swipe. The wheel moves TV focus up or down. Hold **Shift** while scrolling to move left or right across a row. The pointer hides after eight seconds without movement.
4. Press **Esc**, click the middle button or switch away from the Windows app to release the PC mouse. The D-pad remains available.

If taps do not work, turn on **Settings → PC mouse → Click & scroll compatibility** in the TV receiver. This uses control bounds and actions locally without collecting screen text. Some TV apps ignore touch or expose no actionable controls. Use the D-pad in those apps.

Choose **Settings → PC mouse → Forget approved mouse PCs** on the receiver to revoke mouse trust. Turn off the accessibility service in TV settings to remove access entirely. Keep both receiver ports on your trusted network.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Downloader code doesn’t work | Enter **8232187** in Downloader on the TV. Try the direct TV APK link above if the redirect fails. |
| Pairing code expired or missing | Open the receiver, cancel any pending request and choose **Pair device** on the TV if available. Then choose **New code** or **Pair device** on your controller. |
| No playback timeline | Enable **Settings → VLC progress & resume** in the receiver. Live streams can have no duration. |
| Remote fails to reconnect | Update the controller, wake the TV and select **Retry**. If authentication fails, choose **Pair again** and enter the new code on that controller. |
| TV missing from the list | Confirm the receiver is running. Avoid guest Wi-Fi or client isolation. Discovery uses mDNS (`_streamctl._tcp`, UDP 5353). On Windows you can enter the TV's IPv4 address manually. |
| Playback works only while the receiver is open | Check **Display over other apps** on the TV. Some TV firmware restricts background launches. |
| VLC opens but nothing plays | Test the link in VLC on the TV and check that it has not expired. |
| Subtitles do not appear | Check the SRT timestamps, encoding and VLC's file access on the TV. |
| Android says an update is incompatible | The installed APK may use a different signing key. Use a matching signed update. Uninstalling the old app clears local settings and history. |

## Build from source

### Android

Install Android SDK 35 and use the bundled Gradle wrapper. The project specifies the Gradle daemon JVM in `gradle/gradle-daemon-jvm.properties`. Open the repository in Android Studio, or configure your local Android SDK and run the following from the project root.

```powershell
.\gradlew.bat :phone:assembleDebug :tv:assembleDebug
```

On macOS or Linux, run `./gradlew :phone:assembleDebug :tv:assembleDebug`. APKs are written to `phone/build/outputs/apk/debug/` and `tv/build/outputs/apk/debug/`.

For distribution, use **Build → Generate Signed App Bundle or APK → APK** in Android Studio and sign each module with your own private key. Keep signing keys outside the repository. The v1.6.2 release uses the original development certificate for compatibility with existing installations.

### Windows desktop

On 64-bit Windows with .NET Framework 4.8 and Windows PowerShell, run from the project root.

```powershell
.\desktop\build.cmd
```

Run `desktop\StreamController.exe`. To build the per-user installer, run `.\desktop\Package.ps1` in Windows PowerShell. The script uses Windows Installer and MakeCab and writes the Windows packages to `Releases/1.6/`.
