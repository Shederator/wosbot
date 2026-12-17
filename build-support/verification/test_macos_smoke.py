import os
import subprocess
import tempfile
import unittest
from pathlib import Path


class MacSmokeTest(unittest.TestCase):
    def test_failed_launcher_is_not_reported_as_success(self):
        script = Path(__file__).with_name('smoke_test_app_image.sh').resolve()
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            launcher = root / 'Frostguard.app/Contents/MacOS/Frostguard'
            launcher.parent.mkdir(parents=True)
            launcher.write_text('#!/bin/sh\nexit 12\n')
            launcher.chmod(0o755)
            result = subprocess.run(['bash', str(script), str(root / 'Frostguard.app')],
                                    env=dict(os.environ, TMPDIR=temp), capture_output=True, text=True)
            self.assertNotEqual(0, result.returncode, result.stdout)
            self.assertIn('Smoke check failed', result.stderr)


if __name__ == '__main__':
    unittest.main()
