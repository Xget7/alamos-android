# Wake training

These scripts train the wake model and the wake verifier of one wake phrase.
The [glossary](../../../GLOSSARY.md) defines the wake model, the wake verifier and the wake cascade.
The [training data rules](../../../docs/wake-word/training-data.md) give the rules for the corpus.

## Wake phrase file

Each wake phrase has one file in `phrases/`, named by the phrase identifier.

| Field | Content |
| --- | --- |
| `id` | The identifier, which names the model files |
| `wake_word` | The phrase as the manifests show it |
| `spoken` | For each language, the text that a voice of that language reads |
| `english_voice_spellings` | The texts that an English voice reads; more than one spelling gives more than one pronunciation |
| `confusables` | For each language, phrases that sound near the wake phrase and are not the wake phrase |
| `commands` | For each language, requests that follow the wake phrase |

`hey_alamos.json` has an English and a Spanish pronunciation.
The English Piper voice reads "Hey Alamos" as `ˈæləmˌoʊz`, "Hey Ahlahmoss" as `ˈɑːlɑːmˌɔs` and "Hey Ahlamos" as `ˈɑːləmˌoʊz`.
A Spanish commercial voice reads "Hey Álamos" in Spanish and "Hey Alamos" in English.

## Requirements

- `uv` and `ffmpeg` on the Mac.
- A Modal account with the `modal` command set up, for the wake model.
- An account with a commercial voice provider, for the verifier corpus.
  Set `COMMERCIAL_VOICES_KEY` for its key, `COMMERCIAL_VOICES_HOST` for its endpoint and `COMMERCIAL_VOICES_MODEL` for the voice model.
  Write the three lines in `.build/wake-training/keys.env` instead, or point `ALAMOS_WAKE_KEYS` to a file that has them.
- The host replay tool: `cmake -S tools/alamos/mac -B .build/alamos-mac/host && cmake --build .build/alamos-mac/host --target alamos_wake_cascade_replay`.

`./run <command>` starts a command with the pinned Python packages.
All data goes to `.build/wake-training/`, which git ignores; set `ALAMOS_WAKE_WORK` to use a different folder.

## Paid steps

| Step | Service | What it costs |
| --- | --- | --- |
| `train_detector.py` | Modal | One A100 GPU run and the CPU preparation |
| `render_commercial.py` | Commercial voices | About 0.11 credits for each character (measured on 2026-11-21); the second argument is the largest number of credits that the run can spend |

All other steps run on the Mac and cost nothing.

## Steps

Run the steps from this folder.
`<phrase>` is the identifier, for example `hey_alamos`.

1. Get the shared data: `./run python fetch_shared.py`.
   It gets the Piper voices, the noise beds, the room responses, LibriSpeech and the speech embedding module.
2. Render the verifier corpus: `./run python render_piper.py <phrase>` and `./run python render_commercial.py <phrase> <credits>`.
3. Render the added wake clips: `./run python render_detector_positives.py <phrase>`.
   The step renders 1,000 clips of the Spanish text with the Spanish Piper voices and copies the isolated wake clips of the commercial training voices.
   It writes them to `.build/wake-training/<phrase>/detector-positives/`.
4. Train the wake model: `./run modal run train_detector.py::main --phrase <phrase> --added`.
   The run renders 1,000 Piper clips for each English voice spelling and follows the microWakeWord training notebook at a pinned commit.
   `--added` adds the clips of step 3 as a second set of wake clips, with the same augmentation; without `--added`, the run uses only the English Piper clips.
   To run only the CPU preparation and stop before the GPU stage, use `train_detector.py::prepare`.
   The next run of `::main` uses the prepared data again.
   It writes the model and its manifest to `.build/wake-training/<phrase>/detector-runs/<time>/`.
5. Copy the model that you select to `.build/wake-training/<phrase>/detector/<phrase>.tflite`.
6. Make the embedding model one time: `./run --export python export_embedding.py`.
7. Find the triggers of the wake model: `./run python mine_triggers.py <phrase> <source>` for `piper`, `commercial`, `speech` and `speech-train`.
   The step prints how many wake clips triggered on the first pass for each split and language, and for each commercial voice group.
8. Compute the embeddings: `./run python embed_windows.py <phrase> piper commercial speech speech-train`.
9. Compare the verifier heads on the development split: `./run python fit_verifier.py select <phrase> piper commercial speech speech-train`.
10. Build the verifier: `./run python fit_verifier.py build <phrase> <head> <frames> piper commercial speech speech-train`.
    It writes `<phrase>_verifier.onnx` and its manifest to `.build/wake-training/<phrase>/verifier/`.
11. Measure the test split one time through the native wake cascade: `./run python measure_cascade.py <phrase> <cutoff> <window> piper commercial`.
    The cutoff and the window are the settings of the wake model when it runs with no verifier.
12. Install the files in the agent: `tools/alamos/install-wake-model.sh <phrase> .build/wake-training/<phrase>/detector` and `tools/alamos/install-wake-verifier.sh <phrase> .build/wake-training/<phrase>/verifier`.
    Then add the wake phrase to `WakePhrase` in AlamosAgent and run the host tests.

## Splits

Each voice is in one split only.
Piper speakers 0 to 699 are training data, 700 to 799 are development data and 800 to 903 are test data.
A hash of the voice identifier gives the split of a commercial voice.
Only the commercial voices of the training split give clips to the wake model.
One fifth of the confusable phrases never enter the training data.

## Commercial voices

`render_commercial.py` keeps the voice list in `.build/wake-training/shared/commercial-voices.json`.
Each language has voice groups with a number of voices; English has groups for its accents, for example American, British, Scottish, Welsh, Northern English, Irish and Australian.
When a group has more voices in the list than its number, the extra voices are retired.
A retired voice keeps the clips that are already paid and gets no new clips.
The listing of the voice library gives new voices for a group that has too few.
The voice library through the API needs a paid plan.

## Tests

`python3 -m unittest discover -s tools/alamos/tests/wake_training -p "test_*.py"` checks the wake phrase files.
