# Telugu Dub Copilot — Offline v5

Android live Telugu dubbing prototype for eligible playback audio from another app.

## Offline pipeline
- Captures eligible system playback using Android MediaProjection + AudioPlaybackCapture (not microphone input).
- Passes captured PCM to Android's on-device SpeechRecognizer through Android 13+ external-audio ParcelFileDescriptor input.
- Requests offline recognition and, on Android 14+, automatic language switching between English (India) and Hindi (India).
- Translates English/Hindi text to Telugu with on-device Google ML Kit translation models.
- Speaks Telugu with Android Text-to-speech and prefers a female-coded Telugu voice if the installed engine exposes one.
- Floating captions support pause/resume, minimize, copy, close, and voice-speed settings.

## No OpenAI key or API credits
This version removes the OpenAI transcription endpoint, API-key field, and cloud TTS dependency. ML Kit translation models and Android TTS language data may need a one-time Wi-Fi download. Android speech recognition is requested in offline mode and uses the on-device recognizer.

## Device/provider requirements
- Android 13 (API 33) or newer for the ParcelFileDescriptor audio-source interface.
- Android 12+ on-device speech recognition service with English and Hindi offline models installed; Android 14+ language switching is requested.
- The speech recognition provider must support external audio injection. Android documents this as optional/provider-dependent; if unsupported, this app cannot guarantee offline speech recognition on that device.
- A Telugu Android TTS voice must be installed. Female voice selection is best-effort.
- Connect to Wi-Fi once and download the English/Hindi speech packs, ML Kit translation models, and Telugu TTS data before testing offline.

## Android capture limitations
Android permits playback capture only when the source app's audio usage and capture policy allow it. Protected/DRM playback or apps that block capture cannot be bypassed. If the source app outputs silence, there is no audio signal to transcribe.

## Install
1. Open the repository Actions tab.
2. Download the latest `Telugu-Dub-Copilot-v5-offline` artifact after a successful build.
3. Extract the ZIP and install `app-debug.apk`.
4. Grant notification, audio capture, and floating-window permissions.
5. Download offline English/Hindi speech recognition and Telugu translation/voice packs in Android settings / first app use.
6. Start dubbing, approve Android's system audio capture prompt, then switch to a supported lecture app and play speech.

## Build
- Min Android: 10 for playback capture; offline injected recognition requires Android 13+.
- Target SDK: 34; compile SDK: 35; JDK 17; Gradle 8.9.
- Debug APK for testing, not a signed Play Store release.
