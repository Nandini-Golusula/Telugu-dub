# Telugu Dub Copilot v4

Android floating live dubbing prototype for eligible playback audio from another app.

## What it does
- Captures system playback audio using Android MediaProjection + AudioPlaybackCapture (not microphone input).
- Sends short audio segments to OpenAI Whisper for speech transcription and automatic source-language recognition.
- Detects English or Hindi text and translates it to Telugu using on-device Google ML Kit translation.
- Speaks Telugu using the Telugu voice installed in Android Text-to-speech.
- Displays draggable floating captions over other apps.
- Includes pause/resume, minimize, copy Telugu text, and voice-speed controls.
- Prefers an installed Telugu voice whose engine name appears female-coded when one is available; otherwise Android's default Telugu voice is used.

## Important Android limitation
Android only allows playback capture when the source app's audio usage and capture policy permit it. The source app can block capture, and protected/DRM playback may not be capturable. If the video player itself mutes its audio track and sends silence, there is no speech signal to transcribe. This app cannot bypass another app's capture restrictions or reconstruct audio that the source has muted.

The app does not open the microphone. Android nevertheless requires the RECORD_AUDIO runtime permission for the system playback-capture API. The app reads from an AudioRecord configured with AudioPlaybackCaptureConfiguration.

## API key and privacy
- An OpenAI API key is required for Whisper transcription.
- The key is stored in this app's private SharedPreferences on the phone; it is not committed to this repository.
- Captured audio segments are sent to OpenAI's transcription endpoint. Check provider pricing and privacy terms before use.
- English/Hindi-to-Telugu text translation runs on-device through ML Kit after its language packs are downloaded.

## Install from GitHub Actions (phone only)
1. Open the repository's Actions tab.
2. Open the latest Build Telugu Dub Copilot APK run.
3. Download the Telugu-Dub-Copilot-v4 artifact.
4. Extract the ZIP and tap app-debug.apk to install. Allow your browser or file manager to install unknown apps if Android asks.

## First use
1. Open the app and paste your own OpenAI API key.
2. Allow the floating-window permission.
3. Tap Start system-audio dubbing and approve Android's screen/audio capture prompt.
4. Switch to Exam Delvoy or another lecture app and play a video.
5. Watch the floating status. System audio detected means the capture API is receiving audio. If it reports no capturable audio, the source app may block capture or be muted.
6. Try the video player's mute control only as a test. If the player sends silence, translation cannot continue.
7. Use Pause, Minimize, Copy Telugu, or Close from the floating panel. Use Stop dubbing on the main screen to end the foreground service.

## Build details
- Min Android: 10 (API 29), required for Android playback capture.
- Target SDK: 34; compile SDK: 35.
- Android Gradle Plugin: 8.7.3; Kotlin: 2.0.21; JDK: 17.
- Debug APK for testing, not a signed Play Store release.
