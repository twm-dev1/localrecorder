# LocalRecorder

An open-source, **zero-`INTERNET`** voice recorder for GrapheneOS styled after **Google Pixel Recorder**, powered by **LocalCore** for live offline transcription and on-device AI summarization.

## Features

- **Zero `INTERNET` Permission:** Recordings, transcripts, and summaries can never leave your device over the network.
- **Pixel Recorder UI:** Dark Material You palette, iconic coral-red record FAB, live symmetrical scrolling waveform, Audio / Transcript / Summary pill tabs, interactive waveform scrubber, and instant full-text search across titles, transcripts, and summaries.
- **Live Offline Transcription:** Streams microphone audio over AIDL Binder IPC to **LocalCore** (`sherpa-onnx` Moonshine / NVIDIA Parakeet TDT + Silero VAD) for real-time transcription and timestamped tap-to-seek playback segments.
- **On-Device AI Summaries & Auto-Titles:** One-tap **Summarize** (`3 Bullets`, `Action Items`, `Paragraph`, `One-Liner`) and **Auto-Title** powered by LocalCore's KleidiAI ARMv9 LLM engine.
- **Auto-Trusted Suite Signature:** Signed with the shared `localcore-suite` release key so it binds to LocalCore automatically with zero setup prompts.

## Install with Obtainium

1. Install **LocalCore** (`https://github.com/twm-dev1/localcore`) and download a Speech-to-Text model (e.g. Moonshine or Parakeet TDT) + a Text LLM (e.g. Gemma 3 4B or Gemma 3n E2B).
2. Add this repository as a GitHub source in Obtainium:

https://github.com/twm-dev1/localrecorder

## AppVerifier

```
com.localcore.recorder
1A:62:61:8F:6D:68:32:87:C3:CB:F8:41:E8:DE:C8:E5:61:E0:89:66:5D:FE:67:08:73:EF:E8:EB:6A:2D:25:38
```

## Build

```bash
./gradlew :sdk:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease
```
