# Galpu (Impact Connect)

Ask by voice, in English or Hindi. Galpu tells you which grants, fellowships and awards fit your NGO, and reads the best match out loud. Every result links to its official page.

- Material Design 3 look (Material Components), dark mode.
- Free, no account, no ads, no tracking.
- Voice runs on your phone (whisper.cpp). Nothing you say is uploaded.
- A small voice model is inside the app. A better one (about 57 MB) is an optional download, checked with SHA-256.
- The list is bundled, and refreshes from the free Impact Connect feed (India items only). Only the list is downloaded, never your voice.
- Share any result with your phone's share sheet.

Started by Santosh, Impact Connect. Licence: GPL-3.0.

## Build

    ./gradlew assembleDebug

Needs JDK 17, Android SDK 34, NDK 26.1 and CMake 3.22. whisper.cpp v1.7.5 (MIT) is vendored in `third_party/`. Models: ggml tiny and base q5_1 from https://huggingface.co/ggerganov/whisper.cpp (MIT).

Status: v0.3.0 test build (Material 3 hero UI, live waveform, dark mode).
