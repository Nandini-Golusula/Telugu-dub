# Telugu Lecture Dubber

Android MVP that listens to Hindi or English speech through the phone microphone, translates recognized phrases to Telugu using the MyMemory translation endpoint, and reads Telugu aloud using the phone's installed Text-to-Speech voice.

## Download the APK

1. Open the [latest Android build](https://github.com/Nandini-Golusula/Telugu-dub/actions/workflows/build-apk.yml).
2. Open the latest successful run.
3. Scroll to **Artifacts** and tap **Telugu-Lecture-Dubber-debug** to download the ZIP.
4. Open the ZIP in Files and extract `app-debug.apk`.
5. Tap the APK to install. If Android asks, allow your browser or Files app to install unknown apps.

## First use

- Connect to the internet.
- In Android Settings, make sure Google speech recognition is enabled.
- Make sure a Telugu voice is installed under Text-to-speech output.
- Open the app, select Hindi or English, tap **Start live Telugu dubbing**, and grant microphone permission.
- Play the lecture aloud on a speaker close to the phone.

## Important current limitations

This is an early microphone-based MVP, not yet the requested system-wide internal-audio dubber. The original lecture must remain audible for the microphone to hear it. If you mute the lecture, this version cannot hear or translate it. It does not yet capture audio directly from Exam Delvoy or mix a separate Telugu voice over the app's audio. Speech recognition and translation happen in short phrases, so it is not seamless studio-quality dubbing. Translation uses a public third-party endpoint; avoid sending confidential audio.

The GitHub Actions workflow builds a debug APK automatically whenever code is pushed to `main`.
