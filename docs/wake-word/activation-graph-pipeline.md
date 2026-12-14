# How the wake phrase activates AlamosAgent

## 1. Android services and process boundaries

Android binds the selected assistant.
AlamosAgent runs Kotlin and C++ in one app process.
Binder carries session requests between processes.
JNI calls the native wake cascade on the Kotlin capture thread.
The cascade is the wake model, then a verifier that confirms each of its triggers.

```mermaid
flowchart TB
    subgraph Android["Android framework and audio services"]
        Manager["VoiceInteractionManagerService"]
        Mic["Microphone and Android audio stack"]
    end
    subgraph App["AlamosAgent app process"]
        subgraph Main["Main thread · Kotlin"]
            Service["AlamosVoiceInteractionService"]
            Session["AlamosSession · visual feedback"]
        end
        subgraph Capture["Capture thread"]
            Listener["WakeListener + AudioRecord"]
            Bridge["WakeEngine · Kotlin"]
            Native["libalamos_wake_jni · C++"]
            Model["Wake model · microWakeWord + TensorFlow Lite Micro"]
            Verifier["Verifier · ONNX Runtime"]
        end
    end
    Manager -->|"bind assistant · onReady"| Service
    Service -->|"load both models and manifests, start listener"| Listener
    Mic -->|"16 kHz mono, signed 16-bit PCM"| Listener
    Listener -->|"direct buffer + sample count"| Bridge
    Bridge -->|"JNI · nativeFeed"| Native
    Native -->|"feed samples"| Model
    Model -->|"trigger"| Native
    Native -->|"2 s of audio that end at the trigger"| Verifier
    Verifier -->|"score"| Native
    Native -->|"sample index or −1"| Bridge
    Bridge -->|"accepted wake"| Listener
    Listener -->|"post activation to main thread"| Service
    Service -->|"Binder · showSession with detection time"| Manager
    Manager -->|"show session"| Session
```

The privileged APK lives in `/system_ext/priv-app/AlamosAgent/`. With microphone permission, the service selects `HOTWORD` when granted `CAPTURE_AUDIO_HOTWORD`. The standalone emulator demo uses `VOICE_RECOGNITION`.

## 2. One listener, from startup to shutdown

```mermaid
sequenceDiagram
    participant K as Kotlin · WakeListener / WakeEngine
    participant A as Android · AudioRecord
    participant N as JNI + C++ cascade
    participant U as Kotlin · assistant service / session
    K->>N: nativeCreate(wake model, settings, cooldown, pre-roll, verifier model, threshold)
    N->>N: Load both models and prime streaming state
    N-->>K: Cascade handle
    loop While listening
        A-->>K: Up to 160 PCM samples per read (10 ms)
        K->>N: nativeFeed(handle, direct buffer, actual sample count)
        N->>N: Update features and model state, score a trigger with the verifier
        alt No accepted wake
            N-->>K: −1
        else Accepted wake
            N-->>K: Cumulative sample index
            K--)U: Post activation and timestamp
            U->>U: Set the bar to listening, request the session and start the command turn
        end
    end
    K->>N: nativeDestroy(handle)
```

The capture thread continues reading.
It passes the buffered audio from before the activation, then the audio after it, to the command turn.
The wake cascade alone decides the activation; the turn's transcript does not confirm it.
The native return value identifies the detection sample.
Kotlin supplies the timestamp used to measure feedback latency.

## 3. Native scoring and repeat activation

```mermaid
flowchart LR
    PCM["PCM chunk"] --> F["Audio features · 10 ms step"]
    PCM --> R["Rolling 2 s audio buffer"]
    F --> M["Streaming TFLite Micro model"]
    M --> S["Quantized wake score"]
    S --> W{"Mean of 3 scores above cutoff 0.5?"}
    W -->|No| L["Continue listening"]
    W -->|Yes| G{"Wake model armed?"}
    G -->|No| L
    G -->|Yes| H["Wake model triggers and waits for 3 consecutive low scores to re-arm"]
    H --> C{"1.5 s cooldown since last accepted wake elapsed?"}
    C -->|No| L
    C -->|Yes| V{"Verifier score of the 2 s buffer at or above 0.2294?"}
    R --> V
    V -->|No| L
    V -->|Yes| E["Emit activation sample index and restart cooldown"]
    R --> T["Command turn receives the buffer"]
    E --> T
```

The release counter advances on model outputs.
The cooldown advances with incoming audio samples.
A trigger that arrives during cooldown is discarded before the verifier runs.
A trigger that the verifier rejects starts no turn and no cooldown.
The cutoff, the window and the threshold come from the verifier manifest; without the verifier files the wake model runs alone at the cutoff in its own manifest.
Open: an emulator replay of several wake phrases in one stream misses some of them, with and without the verifier.

## 4. Microphone source, indicator and assist data

`WakeListener` uses the `AudioRecord` constructor, because `AudioRecord.Builder.setAudioSource` rejects the internal `HOTWORD` source (1999).
[Platform recorder](https://github.com/GrapheneOS/platform_frameworks_base/blob/138e1794535822204f78cf459ed0a4b79f6ab6b0/media/java/android/media/AudioRecord.java)

Native audio maps `HOTWORD` to the hotword AppOp and `VOICE_RECOGNITION` to the ordinary recording AppOp.
SystemUI shows the microphone indicator for the ordinary recording AppOp only, so standby on the `HOTWORD` source shows no indicator.
[Audio source mapping](https://github.com/GrapheneOS/platform_frameworks_av/blob/c50595c7a27e20be694acb0e5d4e0b0bd90b0a90/media/utils/ServiceUtilities.cpp#L85-L104) · [SystemUI operation list](https://github.com/GrapheneOS/platform_frameworks_base/blob/138e1794535822204f78cf459ed0a4b79f6ab6b0/packages/SystemUI/src/com/android/systemui/privacy/AppOpsPrivacyItemMonitor.kt#L74-L82)

When `ro.hotword.detection_service_required` is true, AppOps changes direct hotword recording by the assistant into ordinary, indicated recording.
The property is false by default, and the AlamOS image does not set it.
[AppOps policy](https://github.com/GrapheneOS/platform_frameworks_base/blob/138e1794535822204f78cf459ed0a4b79f6ab6b0/services/core/java/com/android/server/policy/AppOpsPolicy.java#L452-L466)

Android shares the microphone between the preinstalled assistant that holds the assistant role and one ordinary recorder.
A privacy-sensitive recorder silences Alamos: a `CAMCORDER` or `VOICE_COMMUNICATION` source, a recorder that asks for privacy-sensitive capture, or a call.
Android gives the stream back to Alamos when that recorder stops.
[Android sharing rules](https://developer.android.com/media/platform/sharing-audio-input) · [Audio policy decisions](https://github.com/GrapheneOS/platform_frameworks_av/blob/c50595c7a27e20be694acb0e5d4e0b0bd90b0a90/services/audiopolicy/service/AudioPolicyService.cpp#L1085-L1199)

Android 17 can withhold the assist data of a session that the voice interaction service starts for itself.
`VoiceInteractionManagerService.enforceSessionFlags` keeps the screen flags only when `isSelfTriggerAllowed` holds: a hardware or DSP keyphrase detection in the last 30 s, a visible window of the same UID, or an active MediaProjection of the same package.
A software wake, such as the wake cascade, does not count as a detection.
AlamosAgent asks through the declared assist path and continues with the text when the platform withholds the screen.
[Session flags](https://github.com/GrapheneOS/platform_frameworks_base/blob/2026110700/services/voiceinteraction/java/com/android/server/voiceinteraction/VoiceInteractionManagerService.java#L1265-L1427) · [Sound trigger callback](https://github.com/GrapheneOS/platform_frameworks_base/blob/2026110700/services/voiceinteraction/java/com/android/server/voiceinteraction/HotwordDetectionConnection.java#L713-L778)

A Sound Trigger detector needs a compatible recognition module and an enrolled model.
The emulator has only the test module, so the wake cascade runs on the CPU in the app process.
