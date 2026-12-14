import dataclasses
import importlib.util
from pathlib import Path
import sys
import unittest

path = Path(__file__).resolve().parents[2] / "wake-training" / "wake_phrase.py"
spec = importlib.util.spec_from_file_location("wake_phrase", path)
wake_phrase = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = wake_phrase
spec.loader.exec_module(wake_phrase)


class WakePhraseTest(unittest.TestCase):
    def test_hey_alamos_has_the_english_and_the_spanish_pronunciation(self):
        phrase = wake_phrase.load("hey_alamos")
        self.assertEqual({"en": "Hey Alamos", "es": "Hey Álamos"}, phrase.spoken)
        self.assertEqual(("Hey Alamos", "Hey Ahlahmoss", "Hey Ahlamos"), phrase.english_voice_spellings)

    def test_no_confusable_phrase_is_the_wake_phrase(self):
        phrase = wake_phrase.load("hey_alamos")
        said = {wake_phrase.normal(text) for text in phrase.spoken.values()}
        said |= {wake_phrase.normal(text) for text in phrase.english_voice_spellings}
        for language, texts in phrase.confusables.items():
            for text in texts:
                self.assertNotIn(wake_phrase.normal(text), said, language)

    def test_a_speaker_gets_five_wake_rows_seven_near_rows_and_one_plain_row(self):
        phrase = wake_phrase.load("hey_alamos")
        rows = wake_phrase.texts_for(phrase, seed=7, language="en", wake_text="Hey Ahlahmoss")
        kinds = [row.kind for row in rows]
        self.assertEqual(["isolated", "isolated", "command", "command", "command"] + ["near"] * 7 + ["plain"], kinds)
        for row in rows:
            self.assertEqual(row.positive, row.text.startswith("Hey Ahlahmoss"))

    def test_the_same_seed_gives_the_same_rows(self):
        phrase = wake_phrase.load("hey_alamos")
        first = wake_phrase.texts_for(phrase, seed=3, language="es", wake_text="Hey Álamos")
        second = wake_phrase.texts_for(phrase, seed=3, language="es", wake_text="Hey Álamos")
        self.assertEqual(first, second)

    def test_a_spanish_row_uses_the_spanish_lists(self):
        phrase = wake_phrase.load("hey_alamos")
        rows = wake_phrase.texts_for(phrase, seed=11, language="es", wake_text="Hey Álamos")
        spanish = set(phrase.confusables["es"]) | set(phrase.commands["es"])
        for row in rows:
            if row.kind == "plain":
                self.assertIn(row.text[0].lower() + row.text[1:], {t[0].lower() + t[1:] for t in phrase.commands["es"]})
            if row.kind == "near":
                self.assertTrue(any(row.text.startswith(text) for text in spanish))

    def test_a_spanish_voice_reads_spanish_and_english_and_another_voice_reads_english(self):
        phrase = wake_phrase.load("hey_alamos")
        self.assertEqual(["es", "en"], wake_phrase.reading_languages(phrase, "es"))
        self.assertEqual(["en"], wake_phrase.reading_languages(phrase, "en"))
        self.assertEqual(["en"], wake_phrase.reading_languages(phrase, "pt"))
        english_only = dataclasses.replace(phrase, spoken={"en": "Hey Alamos"})
        self.assertEqual(["en"], wake_phrase.reading_languages(english_only, "es"))

    def test_the_english_voice_spelling_changes_with_the_speaker(self):
        phrase = wake_phrase.load("hey_alamos")
        picked = [wake_phrase.english_voice_spelling(phrase, speaker) for speaker in range(3)]
        self.assertEqual(list(phrase.english_voice_spellings), picked)

    def test_an_unknown_phrase_is_refused(self):
        with self.assertRaises(FileNotFoundError):
            wake_phrase.load("hey_nobody")


if __name__ == "__main__":
    unittest.main()
