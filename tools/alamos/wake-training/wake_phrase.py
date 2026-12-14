import json
import random
import re
import unicodedata
from dataclasses import dataclass
from pathlib import Path

PHRASES = Path(__file__).resolve().parent / "phrases"
ENGLISH = "en"
ISOLATED = "isolated"
COMMAND = "command"
NEAR = "near"
PLAIN = "plain"
NEAR_ROWS = 7
COMMAND_ROWS_WITH_COMMA = 2
BARE_NEAR_SHARE = 0.6


@dataclass(frozen=True)
class WakePhrase:
    id: str
    wake_word: str
    spoken: dict
    english_voice_spellings: tuple
    confusables: dict
    commands: dict


@dataclass(frozen=True)
class Row:
    kind: str
    positive: bool
    text: str


def load(phrase_id):
    data = json.loads((PHRASES / f"{phrase_id}.json").read_text(encoding="utf-8"))
    return WakePhrase(
        id=data["id"],
        wake_word=data["wake_word"],
        spoken=dict(data["spoken"]),
        english_voice_spellings=tuple(data["english_voice_spellings"]),
        confusables={language: tuple(texts) for language, texts in data["confusables"].items()},
        commands={language: tuple(texts) for language, texts in data["commands"].items()},
    )


def normal(text):
    plain = unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode()
    return re.sub(r"[^a-z ]", "", plain.lower()).strip()


def reading_languages(phrase, voice_language):
    return [language for language in dict.fromkeys((voice_language, ENGLISH)) if language in phrase.spoken]


def english_voice_spelling(phrase, speaker):
    return phrase.english_voice_spellings[speaker % len(phrase.english_voice_spellings)]


def texts_for(phrase, seed, language, wake_text):
    choice = random.Random(f"{phrase.id}-{language}-{seed}")
    commands = phrase.commands[language]
    rows = [Row(ISOLATED, True, wake_text), Row(ISOLATED, True, wake_text + ".")]
    for command in choice.sample(commands, COMMAND_ROWS_WITH_COMMA):
        rows.append(Row(COMMAND, True, f"{wake_text}, {command}"))
    rows.append(Row(COMMAND, True, f"{wake_text} {choice.choice(commands)}"))
    for confusable in choice.sample(phrase.confusables[language], NEAR_ROWS):
        bare = choice.random() < BARE_NEAR_SHARE
        rows.append(Row(NEAR, False, confusable if bare else f"{confusable}, {choice.choice(commands)}"))
    plain = choice.choice(commands)
    rows.append(Row(PLAIN, False, plain[0].upper() + plain[1:]))
    return rows
