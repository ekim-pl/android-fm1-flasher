"""Regression checks for resource and Pages validation in disposable directories."""

from importlib.util import find_spec
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]


class LocalizationTest(unittest.TestCase):
    def test_japanese_resource_errors(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            script = root / 'tools/sync-resources.py'
            script.parent.mkdir()
            shutil.copyfile(ROOT / 'tools/sync-resources.py', script)
            resources = root / 'app/src/main/res'
            for folder in ('values', 'values-pl', 'values-b+zh+Hans', 'values-ja'):
                directory = resources / folder
                directory.mkdir(parents=True)
                (directory / 'strings.xml').write_text(
                    '<resources><string name="progress">%1$d / %2$s / %1$d</string></resources>')
            (root / 'app/src/main/java/pl/ekim/fm1_flasher').mkdir(parents=True)
            (root / 'composeApp/src/commonMain/kotlin/pl/ekim/fm1_flasher').mkdir(parents=True)
            path = resources / 'values-ja/strings.xml'
            original = path.read_text()
            path.write_text(original.replace('%1$d / %2$s', '%2$s / %1$d'))
            subprocess.run([sys.executable, script], check=True)
            for value, error in [
                ('<resources/>', "missing keys ['progress']"),
                (original.replace('%1$d / %2$s / %1$d', ' '), 'progress: empty translation'),
                (original.replace('%1$d', '%1$s', 1), 'progress: expected parameters'),
                (original.replace(' / %1$d', ''), 'progress: expected parameters'),
            ]:
                with self.subTest(value=value):
                    path.write_text(value)
                    result = subprocess.run([sys.executable, script, '--check'], capture_output=True, text=True)
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn(error, result.stderr)

    @unittest.skipUnless(find_spec('markdown'), 'Install website/requirements.txt for Pages tests')
    def test_japanese_links_and_aliases(self):
        import build_site
        import check_site

        with tempfile.TemporaryDirectory() as temp:
            site = Path(temp) / 'site'
            with patch.object(build_site, 'OUT', site), patch.object(check_site, 'ROOT', site):
                build_site.build()
                check_site.check()
                for name, old, new, error in [
                    ('ja/index.html', 'documentation.html#getting-started', 'documentation.html#missing', 'missing anchor'),
                    ('privacy/ja/index.html', 'canonical" href="../../ja/privacy.html', 'canonical" href="../../privacy.html', 'wrong canonical'),
                    ('ja/privacy.html', 'alternate" hreflang="ja"', 'alternate" hreflang="en"', 'privacy pages require static translations only'),
                ]:
                    with self.subTest(name=name):
                        path = site / name
                        original = path.read_text()
                        self.assertIn(old, original)
                        path.write_text(original.replace(old, new, 1))
                        with self.assertRaisesRegex(AssertionError, error):
                            check_site.check()
                        path.write_text(original)


if __name__ == '__main__':
    unittest.main()
