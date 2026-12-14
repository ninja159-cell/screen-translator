# स्क्रीन अनुवादक (Screen Translator) — Android, version 5.0

Floating circle that reads the text on screen, translates it into the chosen language
and speaks it aloud.

- Screen text: Android Accessibility service (reads text from apps such as WhatsApp, Gmail
  and Messages; text inside pictures is not read).
- Translation, offline: English → Hindi runs on the phone with Mozilla's Bergamot engine
  (WebAssembly, in a hidden WebView that only loads the app's own files) and Mozilla's
  en-hi model (Firefox Translations). Everything is inside the APK; no download, no internet.
- Translation, online (optional, off by default): other languages via the Google Translate
  web endpoint, with MyMemory as fallback. Only used when the user switches on
  "इंटरनेट से मदद".
- Voice: the app's own offline voice (eSpeak NG, male or female), packed in the APK as
  lib/<abi>/libespeak.so with its voice data in assets/espeak-ng-data. The phone's
  Text-to-speech can be chosen instead, and is used automatically if the app voice can't run.
- Floating circle menu: बोलो (speak), रोको/जारी (pause/resume), फिर से (replay), भाषा (language), बंद (close).

## What's new in 3.0: natural voice
- The app's natural-sounding voice is the Kokoro-82M neural voice model (Apache-2.0), packed in the APK
  (assets/kokoro, 92 MB, stored uncompressed and memory-mapped) and run on the phone with ONNX Runtime 1.32
  (lib/<abi>/libonnxruntime*.so). No internet and no download.
- Voices: Hindi female hf_alpha / male hm_omega; English af_heart / am_michael; Spanish ef_dora / em_alex;
  French ff_siwis. Other languages use the light eSpeak voice.
- Phonemes come from the bundled eSpeak NG (`--ipa --tie=^`), mapped like misaki (KokoroCore.fixPhonemes).
- The next line is made while the current one plays. If the model can't load or run, the app says so once and
  uses the light eSpeak voice; if that fails too, the phone's Text-to-speech.
- Voice setting: natural female (default) / natural male / light male / light female / phone voice.
- ONNX Runtime's Java sources are in third_party/onnxruntime-java (lambdas rewritten by tools/patch_ort.py so
  the old dx dexer can build them; the telemetry classes are left out and telemetry is switched off).
- Not run here: the neural voice was not run on this build computer or on a phone.

## What's new in 5.0

- **History of translations**: the last 30 readings are kept on the phone only (app-private file). Open "पिछले अनुवाद" on the home screen to listen again, copy, share or clear them.
- **Speech speed**: slow / normal / fast / very fast, for the app voice, the natural voice and the phone voice.
- **New voice commands**: time, date, battery, volume up/down, slower/faster, read again, copy, share, screenshot (Android 9+), lock screen (Android 9+), help.
- **Learns app names**: when the assistant asks "did you mean …?" and you say yes, that spoken name opens the same app next time (stored on the phone).
- **Smoother motion**: shared fast-out-slow-in curves, GPU layers during animations, gentle breathing ring, smoothed mic level, card slide-in.
- **Cooler phone, less RAM**: the natural voice model loads only when you ask for reading and is freed after 90 seconds idle, when the phone is low on memory, or when the home screen is hidden; ONNX Runtime uses at most 2 threads with no busy-spinning and no memory arena; short assistant replies never load the big model; no background loops; the mic is used only while the assistant card is open.
- No new permissions. Nothing new is sent off the phone.

## What's new in 4.0: voice assistant
- Long-press the circle, or tap "असिस्टेंट: बोलकर कहें" in its menu, and speak (Hindi or English).
  A small listening card (VoiceActivity) uses Android's SpeechRecognizer with hi-IN, en-IN as an extra
  language and "prefer offline". Order: the phone's on-device recogniser (Android 12+), then the default
  recognition service, then Google's. Offline needs the phone's Hindi offline speech pack
  (Google app › Settings › Voice › Offline speech recognition › हिंदी); the app's
  "ऑफलाइन हिंदी पहचान" button asks the phone to download it on Android 13+.
- Opening apps: with QUERY_ALL_PACKAGES the app lists every launcher app (AppCatalog) and matches the
  spoken name against app labels, package names and a Hindi/English alias table, with a
  Devanagari→Latin phonetic match (Phonetic, AppMatcher). "यूट्यूब खोलो", "WhatsApp ओपन करो".
  A weak match asks "क्या आपका मतलब …?".
- Control (through the Accessibility service, ScreenActions): scroll up/down, back, home, recent apps,
  notifications, torch, tap any visible item by its text ("सर्च दबाओ", "राहुल की चैट खोलो",
  "व्हाट्सएप में राहुल खोलो", "दूसरा मैसेज खोलकर पढ़ो"), type dictated text into the focused box
  ("लिखो कल मिलते हैं"), read the screen ("इसे पढ़ो").
- Safety: a button whose text means send / delete / pay / buy / call / post / submit / confirm etc. is never
  pressed straight away. The assistant asks and presses only after a clear "हाँ भेजो" / "हाँ पक्का" or the
  red "हाँ, दबाओ" button. Typing never sends.
- Tests: tools/desktop-test/AssistantCheck.java runs the parser and matcher on the computer
  (50 app names, commands, on-screen matching). The Android parts were compiled but not run on a phone.

## Two builds
- `FLAVOR=full ./build.sh` (default): with the natural voice, about 143 MB.
- `FLAVOR=lite ./build.sh`: without the natural voice and ONNX Runtime, about 20 MB. Same features otherwise.
  Both have the same package name and signature, so install only one.

## If Android says "App not installed"
The 4.0 APKs were checked: targetSdk 34, minSdk 24, v2+v3 signatures verify, zipalign -p 4 passes,
resources.arsc stored, no testOnly/debuggable, arm64-v8a and armeabi-v7a libs. Usual causes on the phone:
an incomplete download (compare the size and SHA-256), too little free space (keep ~500 MB free for the full
build), Play Protect or Samsung Auto Blocker. Install the lite build first if the big one fails.

## Build
Run `./build.sh` (needs JDK 17+, aapt2, dx, zipalign, apksigner and an API-34 android.jar;
set ANDROID_JAR / DX_JAR if they live elsewhere). Output: build/ScreenTranslator.apk.
`native/build-espeak.sh` shows how the voice program was built.

## Third-party parts and licences (see licenses/)
- Mozilla English→Hindi translation model (Firefox Translations, via npm @langle/mt-en-hi): MPL-2.0.
- bergamot-translator WebAssembly engine (npm @browsermt/bergamot-translator 0.4.9): MPL-2.0.
- eSpeak NG 1.51 program and voice data (Ubuntu 24.04 packages): GPL-3.0-or-later.
- Kokoro-82M model and voices: Apache-2.0 (licenses/kokoro-NOTICE.txt, licenses/Apache-2.0.txt).
- ONNX Runtime 1.32.0: MIT (licenses/onnxruntime-LICENSE.txt).
