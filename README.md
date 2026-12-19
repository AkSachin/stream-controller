<p align="center">
  <img src="tv/src/main/res/drawable-xxxhdpi/stream_banner.png" width="520" alt="Stream Controller">
</p>

# <img src="desktop/StreamLogo.png" width="36" alt=""> Stream Controller

[**Download v1.3.1**](https://github.com/AkSachin/stream-controller/releases/tag/v1.3.1) · [Installation](#what-to-install) · [TV remote](#use-the-tv-remote) · [Troubleshooting](#troubleshooting)

Control VLC on an Android TV or Google TV from an Android phone or a Windows PC. The TV streams the video directly from the link. The controller sends the link, optional subtitles, and playback commands over your local network.

**New in v1.3.1** — Each phone and Windows profile gets a unique remote name for new pairings. This helps the TV distinguish controllers when several people use the same TV. The v1.3 TV receiver is unchanged.

## Screenshots

| Android phone | Windows PC |
| :---: | :---: |
| [<img src="docs/screenshots/android.png" alt="Android controller with video, subtitles and playback controls" width="240">](docs/screenshots/android.png) | [<img src="docs/screenshots/windows.png" alt="Windows controller with the TV remote open beside the video controls" width="650">](docs/screenshots/windows.png) |

[View Windows in light mode](docs/screenshots/windows.light.png) · [View the TV receiver](docs/screenshots/tv.png)

The phone controller and TV receiver previews use an emulator. The Windows previews use sample TVs and playback history.

## What to install

Open **[Releases](https://github.com/AkSachin/stream-controller/releases/latest)** and expand **Assets**. Download the files for your devices. The source code archives are for developers.

| Device | Install | Purpose |
| --- | --- | --- |
| Android TV or Google TV | **[VLC for Android](https://play.google.com/store/apps/details?id=org.videolan.vlc)** and [StreamController-tv-1.3.apk](https://github.com/AkSachin/stream-controller/releases/download/v1.3.1/StreamController-tv-1.3.apk) | Both are required. The receiver accepts commands and VLC plays the video. |
| Android phone | [StreamController-phone-1.3.1.apk](https://github.com/AkSachin/stream-controller/releases/download/v1.3.1/StreamController-phone-1.3.1.apk) | Phone remote |
| Windows 10 or 11 PC | [StreamController-Windows-Setup-1.3.1.exe](https://github.com/AkSachin/stream-controller/releases/download/v1.3.1/StreamController-Windows-Setup-1.3.1.exe) | Installs the desktop remote and Start menu shortcut |

Use either remote or both. The Android apps require Android 8.0 or later. You do not need VLC on the phone or PC, a USB cable, ADB, or Android Studio to use the apps.

## Set up the TV first

1. On your TV, open **Google Play Store**, search for **VLC for Android** by VideoLAN, and install it. Open VLC once to complete setup. Allow media access if you plan to use external subtitles.
2. Transfer the **TV APK** to the TV using a USB drive or a file transfer app. Open the APK in a file manager and choose **Install**. If Android asks, allow that file manager to install unknown apps. You can turn this permission off after installation.
3. Open **Stream Controller Receiver**. Look for the green **Receiver running** indicator. If it is red, choose **Start receiver**.
4. To launch videos while the TV is on the Home screen, select **Enable playback from Home**. In **Display over other apps**, choose **Stream Controller Receiver** and allow access. Return to the receiver to check the setting. If this option is unavailable, keep the receiver visible when starting playback.
5. Optional — enable **Start receiver when TV boots**. Repeat setup on each TV you want to control.

**Use only on a trusted private network.** The receiver accepts commands without pairing over unencrypted HTTP on TCP port 8765. Other devices on that network can control playback. Do not expose the port to the internet. Treat stream URLs as sensitive if they contain access tokens.

## Set up a remote

### Android phone

Open the **phone APK** on the phone and install it. If prompted, allow installation from the browser or file manager you used. Launch **Stream Controller** and choose your TV by name and IP address. Use **Find TV** to refresh the list.

### Windows

Close any previous copy of Stream Controller, run the **Setup EXE**, and open **Stream Controller** from Start. The installer is per user. Windows may show an unknown publisher warning because the Windows binaries are unsigned. Verify the download against [SHA256SUMS.txt](https://github.com/AkSachin/stream-controller/releases/download/v1.3.1/SHA256SUMS.txt).

Alternatively, run the [portable EXE](https://github.com/AkSachin/stream-controller/releases/download/v1.3.1/StreamController-Windows-Portable-1.3.1.exe) without installing, or use the [MSI](https://github.com/AkSachin/stream-controller/releases/download/v1.3.1/StreamController-Windows-1.3.1.msi) instead of Setup. Choose only one Windows package. The app requires .NET Framework 4.8.

## Use the TV remote

Select a TV and tap the round remote icon beside the theme switch. On Android it opens a dedicated screen. On Windows the remote opens beside the player. The filled icon indicates that the remote is open. Tap it again to close it.

On first use, enter the six-character code shown on your TV. Pair each phone or PC separately. The remote uses Android TV Remote Service. Regular streaming works without this pairing step.

**Upgrading multiple controllers from v1.3 or earlier?** Existing pairings keep their old names. If one remote disconnects when another connects, update each affected controller and select **Pair again** on the remote screen, one device at a time. Enter the new code shown on the TV for each device. Repeat for each affected TV. You can keep your playback history and the existing TV receiver. Simultaneous control depends on the TV's remote service.

| D-pad | Touchpad |
| :---: | :---: |
| [<img src="docs/screenshots/dpad.png" width="220" alt="Android TV remote with directional pad, media keys and keyboard">](docs/screenshots/dpad.png) | [<img src="docs/screenshots/touchpad.png" width="220" alt="Android remote with a swipe and tap area">](docs/screenshots/touchpad.png) |

| Control | How to use it |
| --- | --- |
| Navigation | Use the arrows and **OK**, or select **Touchpad** to swipe or drag and tap or click to select. Choose **D-pad** to switch back. |
| Playback | Use **Play/Pause**, **Stop**, **Previous**, **Next**, **Rewind** and **Fast forward**. The TV app determines the seek interval and which commands work. |
| Keyboard | Focus a text field on the TV. Open the keyboard icon on Android or **Keys** on Windows, type your text and send it. Use **Enter** to submit the search on the TV. |
| Captions and audio | **CC** toggles captions in supported apps. For audio tracks, choose **More → Audio**. To load an external SRT in VLC, use the main controller. |
| More | Open the number pad, change channels, search or switch TV input. Hold a direction, volume or channel button to repeat it. |
| Windows shortcuts | With the remote focused, use arrows to move, Enter to select, Backspace to go back and Space to play or pause. |

Available commands depend on the TV and the active app. A sleeping TV may disconnect from Wi-Fi. **Assist** invokes the TV assistant without sending microphone audio from your controller.

## Play a video

1. Connect the TV and remote to the same local network. Select the TV.
2. Paste a direct HTTP or HTTPS video URL and select **Play on TV**. The clipboard icon pastes and plays in one action. A webpage requiring a browser sign-in is not a direct stream.
3. Use **Play**, **Pause**, and **Stop** to control playback. Sending a new link replaces the stream on the selected TV. Switching TVs by itself does not interrupt playback.
4. For subtitles, select a UTF-8 SRT file up to 2 MB before playing, or choose **Add SRT to current stream**. VLC reopens the stream and attempts to resume. Live and non-seekable streams may restart.
5. **Play again** requests VLC's saved position when available. History stores up to 100 links per TV on each controller independently. Use **Remove** for one link or **Clear history** for the selected TV. Subtitle files are not stored in history.

Both controllers default to dark mode. Use the switch in the header to change themes.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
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

For distribution, use **Build → Generate Signed App Bundle or APK → APK** in Android Studio and sign each module with your own private key. Keep signing keys outside the repository. The v1.3.1 release uses the original development certificate for compatibility with existing installations.

### Windows desktop

On 64-bit Windows with .NET Framework 4.8 and Windows PowerShell, run from the project root.

```powershell
.\desktop\build.cmd
```

Run `desktop\StreamController.exe`. To build the per-user installer, run `.\desktop\Package.ps1` in Windows PowerShell. The script uses Windows Installer and MakeCab and writes the Windows packages to `Releases/1.3.1/`.
