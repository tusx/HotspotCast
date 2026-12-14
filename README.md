# HotspotCast

Play videos from one Android device on another over a personal hotspot or local Wi-Fi. Both devices use the same APK. Android 8.0 or newer is required. Use vehicle displays only while parked.

[Download the development APK](https://github.com/tusx/HotspotCast/releases/download/v0.1.0-dev.1/HotspotCast-0.1.0-dev.1.apk) · [Releases](https://github.com/tusx/HotspotCast/releases)

For Obtainium, add `https://github.com/tusx/HotspotCast` as a GitHub source and include prereleases.

## First session

1. Install on both devices. Connect the receiving device to the phone’s hotspot or put both on the same trusted Wi-Fi.
2. On the phone, choose **Send videos** and select a local video. Start with a short H.264/AAC MP4. To queue several files, long-press the first item in the system picker and select more.
3. On the second device, tap **Receive**. Check the suggested address against the phone. On a hotspot this is usually the gateway. On home Wi-Fi, replace it with the phone’s Wi-Fi address. Tap **Connect**.
4. Compare the codes on both screens. Approve on the phone only if they match. Reject unexpected requests. The pairing window lasts 45 seconds per request.
5. Use the receiver’s playback controls to seek, pause or switch tracks. You can now lock the phone. Tap **End** on the receiver or **Stop sharing** on the sender to disconnect.

**Send videos** reads the selected files on demand, including after seeks. It keeps the original codecs and bitrate. Playback depends on the receiver’s decoder support, source file and network. Try MP4 if a particular MKV, audio track or subtitle format fails. No full copy needs to be saved on the receiver.

## Live mirror

Choose **Mirror screen** and approve Android’s screen capture prompt. Connect and compare the codes as above. Open the content on the phone. Use landscape for the largest picture. Video targets 1280 × 720 H.264 at 4 Mbps and up to 30 fps. Playback capture uses AAC stereo at 128 kbps on Android 10 and newer.

- Keep the sender unlocked. Android may stop projection when the phone locks. For screen-off playback choose **Send videos**.
- Recording permission is for Android playback capture. The app does not route microphone input. Apps may block capture, show a black frame or exclude their audio. Phone speakers may remain active.
- Screen sharing can expose notifications and other sensitive content. Share a single app where supported. Stop when finished.
- The live player buffers briefly. For playback controls use the source app. If a live connection is interrupted, start a fresh session.

## Network and privacy

The sender listens on TCP 43872. Allow nearby or local network access if prompted. A VPN or Wi-Fi client isolation may block local traffic. No account, hosted relay, browser, root or developer mode is required. The app uses ephemeral mutual TLS with manual code comparison and pins the paired identities for media requests. This is an experimental build and has not had a security audit. Use a trusted network. Sessions expire after six hours or after three minutes without pairing.

## Build and test

Use a JDK 17 installation and the Android SDK with platform 35 and build tools 35.0.0. Set `ANDROID_HOME` and run:

```sh
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is in `app/build/outputs/apk/debug/`. Release signing keys are kept outside the repository. A debug build cannot update a signed release in place.

Unit tests cover address validation, pairing-code inputs, transport packet continuity and table checksums. For a two-device smoke test, send an MP4, lock the phone, seek to a point outside the buffered range and check the picture and sound. End that session and try a live mirror. Leave the screen still, switch apps, play a video and check sync. In reports include the Android versions, mode and error text. Omit addresses, pairing codes and private media.

Built with AndroidX Media3 and OkHttp TLS. Development assistance by Codex.
