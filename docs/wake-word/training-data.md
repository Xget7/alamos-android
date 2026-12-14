# Wake phrase training data

This document holds the rules for the training data of the wake model and the wake verifier.
The training scripts are in [`tools/alamos/wake-training`](../../tools/alamos/wake-training/README.md).
The corpus is outside this repository.

## Rules from upstream

- **Render distinct utterances before augmentation.**
  The microWakeWord example starts with 1,000 Piper renders and suggests more samples, phonetic variants and generator noise settings.
  Count original renders, voices and pronunciations apart from augmented copies.
  [Upstream training notebook](https://github.com/OHF-Voice/micro-wake-word/blob/4665173cd35f1cff9a61e06fc427f124766c488e/notebooks/basic_training_notebook.ipynb) · [Piper generator](https://github.com/rhasspy/piper-sample-generator#generator)
- **Vary the recording conditions.**
  The notebook varies gain, pitch, filtering, distortion, background sound and room impulse response, and mixes background audio at -5 to +10 dB signal-to-noise ratio.
  Make sure that both words survive trimming, noise and reverberation.
  Keep all derivatives of one source utterance in one split.
- **Cover confusable speech and ordinary listening time.**
  Upstream generates adversarial phrases and takes negatives from conversation, music and environmental sound.
  For "Hey Alamos", test "hey", "Alamos" and the confusables of its phrase file, such as "Hey Amos" and "Hey Alabama", with uninterrupted conversation and media playback.
  [Upstream data sources](https://github.com/OHF-Voice/micro-wake-word/blob/4665173cd35f1cff9a61e06fc427f124766c488e/documentation/data_sources.md)
- **Calibrate on continuous audio.**
  Sweep the cutoff on a development stream with the deployed score window and cooldown, then freeze the settings before a test on other sessions.
  Report false activations per negative listening hour and detected attempts per labeled attempt, with the raw counts.
  [Upstream training and detection](https://github.com/OHF-Voice/micro-wake-word/blob/4665173cd35f1cff9a61e06fc427f124766c488e/README.md)
- **Measure recall with real microphones.**
  Upstream trains with synthetic positives and warns that a test on the same generator can inflate the scores.
  Measure live recall with fresh human attempts through the real capture path, and record the speaker, session, distance and noise.
  Label an emulator result as an emulator result.
