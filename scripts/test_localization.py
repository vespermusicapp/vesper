import tempfile
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET

from check_localization import android_values_directory, read_catalog, validate_translation


def catalog(xml):
    return {item.get("name"): item for item in ET.fromstring(xml)}


class LocalizationTests(unittest.TestCase):
    def test_partial_catalog_and_reordered_parameters(self):
        source = catalog('<resources><string name="message">%1$s: %2$d</string><string name="fallback">English</string></resources>')
        target = catalog('<resources><string name="message">%2$d — %1$s</string></resources>')
        self.assertEqual([], validate_translation(source, target))

    def test_reject_missing_or_changed_format_parameters(self):
        source = catalog('<resources><string name="value">%1$d%%</string></resources>')
        for text in ("100%", "%1$s%%", "%1$d"):
            with self.subTest(text=text):
                target = catalog(f'<resources><string name="value">{text}</string></resources>')
                self.assertTrue(validate_translation(source, target))

    def test_nontranslatable_unknown_and_wrong_type(self):
        source = catalog('<resources><string name="private" translatable="false">x</string><string name="name">y</string></resources>')
        target = catalog('<resources><string name="private">x</string><string name="unknown">z</string><string-array name="name"><item>y</item></string-array></resources>')
        self.assertEqual(3, len(validate_translation(source, target)))

    def test_detect_duplicate_names(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "strings.xml"
            path.write_text('<resources><string name="x">a</string><string name="x">b</string></resources>')
            with self.assertRaisesRegex(ValueError, "duplicate"):
                read_catalog(path)

    def test_more_plural_forms_and_locale_qualifiers(self):
        source = catalog('<resources><plurals name="songs"><item quantity="one">%d song</item><item quantity="other">%d songs</item></plurals></resources>')
        target = catalog('<resources><plurals name="songs"><item quantity="one">%d</item><item quantity="few">%d</item><item quantity="other">%d</item></plurals></resources>')
        self.assertEqual([], validate_translation(source, target))
        self.assertEqual("values-es", android_values_directory("es"))
        self.assertEqual("values-es-rMX", android_values_directory("es-MX"))
        self.assertEqual("values-b+zh+Hans", android_values_directory("zh-Hans"))


if __name__ == "__main__":
    unittest.main()
