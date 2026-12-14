import json
import sys
from urllib.parse import quote
from concurrent.futures import ThreadPoolExecutor

import commercial_voices
import paths
import wake_phrase

SOURCE = "commercial"
ROSTER = paths.SHARED / "commercial-voices.json"
ACCENT = "accent"
SEARCH = "search"
VOICE_GROUPS = {
    "en": {
        "american": (48, ({ACCENT: "american"},)),
        "us southern": (3, ({ACCENT: "us southern"},)),
        "british": (14, ({ACCENT: "british"},)),
        "british soft": (4, ({ACCENT: "british", SEARCH: "soft"},)),
        "received pronunciation": (4, ({ACCENT: "received pronunciation"},)),
        "scottish": (6, ({ACCENT: "scottish"},)),
        "welsh": (4, ({SEARCH: "welsh"},)),
        "northern english": (5, ({ACCENT: "yorkshire"}, {ACCENT: "geordie"}, {ACCENT: "scouse"})),
        "irish": (5, ({ACCENT: "irish"},)),
        "australian": (5, ({ACCENT: "australian"},)),
        "indian": (2, ({ACCENT: "indian"},)),
    },
    "es": {"es": (100, ({},))},
    "pt": {"pt": (12, ({},))},
    "it": {"it": (10, ({},))},
    "fr": {"fr": (10, ({},))},
    "de": {"de": (10, ({},))},
    "hi": {"hi": (10, ({},))},
}
ROSTER_PAGES = 6
ROSTER_QUERY = ("/v1/shared-voices?page_size=100&page={page}&language={language}&category=professional"
                "&include_custom_rates=false&sort=cloned_by_count")
STANDARD_RATE = (None, 1)
SPLIT_ORDER = (commercial_voices.TEST, commercial_voices.DEV, commercial_voices.TRAIN)
WORKERS = 4
BATCH = 32
SENTENCE_END = (".", "!", "?")


def stored_group(voice):
    for group, (_, filters) in VOICE_GROUPS.get(voice["language"], {}).items():
        for chosen in filters:
            if SEARCH not in chosen and chosen.get(ACCENT) in (None, voice.get(ACCENT)):
                return group
    return None


def usable(voice):
    return voice.get("free_users_allowed") and not voice.get("fiat_rate") and voice.get("rate") in STANDARD_RATE


def listing_query(page, language, chosen):
    return ROSTER_QUERY.format(page=page, language=language) + "".join(
        f"&{name}={quote(value)}" for name, value in chosen.items())


def roster():
    stored = json.loads(ROSTER.read_text()) if ROSTER.exists() else []
    chosen, seen, counts = [], {voice["voice_id"] for voice in stored}, {}
    for voice in stored:
        group = voice.get("group") or stored_group(voice)
        key = (voice["language"], group)
        quota = VOICE_GROUPS.get(voice["language"], {}).get(group, (0,))[0]
        retired = voice.get("retired", False) or counts.get(key, 0) >= quota
        if not retired:
            counts[key] = counts.get(key, 0) + 1
        chosen.append({**voice, "group": group, "retired": retired})
    for language, groups in VOICE_GROUPS.items():
        for group, (quota, filters) in groups.items():
            key = (language, group)
            for chosen_filter in filters:
                for page in range(ROSTER_PAGES):
                    if counts.get(key, 0) >= quota:
                        break
                    listing = commercial_voices.get(listing_query(page, language, chosen_filter))
                    for voice in listing["voices"]:
                        if counts.get(key, 0) >= quota:
                            break
                        if voice["voice_id"] in seen or not usable(voice):
                            continue
                        seen.add(voice["voice_id"])
                        counts[key] = counts.get(key, 0) + 1
                        chosen.append({"voice_id": voice["voice_id"], "language": language,
                                       ACCENT: voice.get(ACCENT), "gender": voice.get("gender"), "group": group,
                                       "retired": False})
                    if not listing.get("has_more"):
                        break
            print(language, group, counts.get(key, 0), "of", quota, flush=True)
    if chosen != stored:
        ROSTER.parent.mkdir(parents=True, exist_ok=True)
        ROSTER.write_text(json.dumps(chosen))
    return chosen


def tasks_for(phrase, voice):
    tasks = []
    for language in wake_phrase.reading_languages(phrase, voice["language"]):
        rows = wake_phrase.texts_for(phrase, voice["voice_id"], language, phrase.spoken[language])
        for index, row in enumerate(rows):
            text = row.text if row.text.endswith(SENTENCE_END) else row.text + "."
            tasks.append({"voice": voice, "language": language, "slug": f"{voice['voice_id']}-{language}-{index:02d}",
                          "kind": row.kind, "positive": row.positive, "text": text})
    return tasks


def paid_or_active(phrase, voice):
    return [task for task in tasks_for(phrase, voice) if not voice["retired"] or receipt(phrase.id, task).exists()]


def ordered(phrase, voices):
    per_voice = [tasks for tasks in (paid_or_active(phrase, voice) for voice in voices) if tasks]
    per_voice.sort(key=lambda tasks: SPLIT_ORDER.index(commercial_voices.split_of(tasks[0]["voice"]["voice_id"])))
    rounds = max(len(tasks) for tasks in per_voice)
    return [tasks[index] for index in range(rounds) for tasks in per_voice if index < len(tasks)]


def receipt(phrase_id, task):
    return paths.clips(phrase_id, SOURCE) / (task["slug"] + ".json")


def generate(job):
    phrase_id, task = job
    record = receipt(phrase_id, task)
    if record.exists():
        return json.loads(record.read_text())
    voice = task["voice"]
    target = paths.clips(phrase_id, SOURCE) / (task["slug"] + ".wav")
    try:
        cost = commercial_voices.speak(voice["voice_id"], task["text"], task["language"], task["slug"], target)
    except commercial_voices.VoiceFailed as failure:
        return {"voice_id": voice["voice_id"], "failed": str(failure)}
    row = {"file": f"{SOURCE}/{target.name}", "voice_id": voice["voice_id"], "source": SOURCE,
           "language": task["language"], "voice_language": voice["language"], "kind": task["kind"],
           "positive": task["positive"], "text": task["text"], "split": commercial_voices.split_of(voice["voice_id"]),
           "cost": cost}
    record.write_text(json.dumps(row, ensure_ascii=False))
    return row


def main(phrase_id, budget):
    phrase = wake_phrase.load(phrase_id)
    paths.clips(phrase_id, SOURCE).mkdir(parents=True, exist_ok=True)
    tasks = ordered(phrase, roster())
    rows, spent, dropped, closed = [], 0, set(), False
    with ThreadPoolExecutor(WORKERS) as workers:
        for start in range(0, len(tasks), BATCH):
            batch = [task for task in tasks[start:start + BATCH] if task["voice"]["voice_id"] not in dropped]
            fresh = [task for task in batch if not receipt(phrase_id, task).exists()]
            if fresh and spent >= budget and not closed:
                print("budget reached; the run reads only the paid clips from here", flush=True)
                closed = True
            if closed:
                batch = [task for task in batch if task not in fresh]
                fresh = []
            try:
                generated = list(workers.map(generate, [(phrase_id, task) for task in batch]))
            except commercial_voices.AccountFailed as failure:
                sys.exit(f"The account refused the request, {failure}; the manifest is unchanged")
            for task, row in zip(batch, generated):
                if "failed" in row:
                    if row["voice_id"] not in dropped:
                        print("voice dropped", row["voice_id"], row["failed"][:120], flush=True)
                    dropped.add(row["voice_id"])
                else:
                    rows.append({**row, "group": task["voice"]["group"]})
            spent += sum(json.loads(receipt(phrase_id, task).read_text())["cost"] for task in fresh
                         if receipt(phrase_id, task).exists())
    rows = [row for row in rows if row["voice_id"] not in dropped]
    paths.manifest(phrase_id, SOURCE).write_text(json.dumps(rows, ensure_ascii=False))
    counts = {}
    for row in rows:
        key = f"{row['split']} {row['language']} {'wake' if row['positive'] else 'other'}"
        counts[key] = counts.get(key, 0) + 1
    print("clips", len(rows), counts, "voices dropped", len(dropped), "credits spent in this run", spent, flush=True)


if __name__ == "__main__":
    main(sys.argv[1], int(sys.argv[2]))
