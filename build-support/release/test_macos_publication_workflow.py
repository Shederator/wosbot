import base64
import json
import os
import shutil
import subprocess
import tempfile
import textwrap
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / '.github/workflows/signed-macos-channel-release.yml'
VERSION = '3.0.2-nightly.20261210.1'
NAME = f'Frostguard-Nightly-{VERSION}-macos-arm64.pkg'
MANIFEST = 'frostguard-nightly-manifest.json'
TAG = f'v{VERSION}'


def envelope(version):
    payload = {'version': version, 'channel': 'nightly', 'artifacts': {'windows-x64': {'fileName': 'windows.msi'}}}
    return json.dumps({'payload': base64.b64encode(json.dumps(payload).encode()).decode()})


class MacPublicationWorkflowTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.bin = self.root / 'bin'
        self.bin.mkdir()
        self.run_dir = self.root / 'run'
        self.run_dir.mkdir()
        (self.run_dir / 'package').mkdir()
        (self.run_dir / 'package' / NAME).write_bytes(b'new package')
        (self.root / 'build-support/release').mkdir(parents=True)
        shutil.copy(ROOT / 'build-support/release/add_update_manifest_artifact.py', self.root / 'build-support/release')
        (self.root / 'mvnw').write_text('#!/bin/sh\nexit 0\n')
        (self.root / 'mvnw').chmod(0o755)
        for release in (TAG, 'nightly'):
            (self.root / 'releases' / release).mkdir(parents=True)
            (self.root / 'releases' / release / MANIFEST).write_text(envelope(VERSION))
        self.script('git', '#!/bin/sh\necho abc123\n')
        self.script('java', '''#!/usr/bin/env python3
import base64,json,sys
if 'sign' in sys.argv:
    i=sys.argv.index('sign'); open(sys.argv[i+2],'w').write(json.dumps({'payload':base64.b64encode(open(sys.argv[i+1],'rb').read()).decode()}))
''')
        self.script('gh', '''#!/usr/bin/env python3
import os,pathlib,shutil,sys
args=sys.argv[1:]; root=pathlib.Path(os.environ['FAKE_RELEASES'])
if args[0]=='api': print('abc123')
elif args[:2]==['release','view']:
    print('\\n'.join(p.name for p in (root/args[2]).iterdir()))
elif args[:2]==['release','download']:
    target=root/args[2]/args[args.index('--pattern')+1]
    if not target.exists(): sys.exit(1)
    shutil.copy(target,pathlib.Path(args[args.index('--dir')+1])/target.name)
elif args[:2]==['release','upload']:
    source=pathlib.Path(args[3]); destination=root/args[2]/source.name
    if os.environ.get('FAIL_MANIFEST')=='1' and source.name.endswith('manifest.json') and args[2]!='nightly': sys.exit(1)
    shutil.copy(source,destination)
else: sys.exit(2)
''')

    def script(self, name, content):
        path = self.bin / name
        path.write_text(textwrap.dedent(content))
        path.chmod(0o755)

    def publish(self, fail=False):
        text = WORKFLOW.read_text()
        fragment = text.split('      - name: Verify the original manifest and publish the package\n', 1)[1]
        shell = textwrap.dedent(fragment.split('        run: |\n', 1)[1])
        env = dict(os.environ, PATH=f'{self.bin}:/usr/bin:/bin', RUNNER_TEMP=str(self.run_dir),
                   FAKE_RELEASES=str(self.root / 'releases'), GH_TOKEN='test',
                   FROSTGUARD_UPDATE_SIGNING_PRIVATE_KEY_BASE64='test', GITHUB_REPOSITORY='owner/repo',
                   CHANNEL='nightly', VERSION=VERSION, TAG=TAG, INSTALLER_NAME=NAME, MANIFEST_NAME=MANIFEST,
                   FAIL_MANIFEST='1' if fail else '0')
        return subprocess.run(['bash', '-c', shell], cwd=self.root, env=env, capture_output=True, text=True)

    def test_partial_upload_can_be_retried_without_replacing_package(self):
        self.assertNotEqual(0, self.publish(fail=True).returncode)
        published = self.root / 'releases' / TAG / NAME
        self.assertEqual(b'new package', published.read_bytes())
        (self.run_dir / 'package' / NAME).write_bytes(b'different rebuild')
        result = self.publish()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(b'new package', published.read_bytes())
        updated = json.loads(base64.b64decode(json.loads((self.root / 'releases' / 'nightly' / MANIFEST).read_text())['payload']))
        self.assertIn('windows-x64', updated['artifacts'])
        self.assertIn('macos-arm64', updated['artifacts'])

    def test_old_retry_does_not_replace_newer_nightly(self):
        rolling = self.root / 'releases' / 'nightly' / MANIFEST
        original = envelope('3.0.2-nightly.20261211.1')
        rolling.write_text(original)
        result = self.publish()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(original, rolling.read_text())

    def test_existing_package_that_disagrees_with_manifest_is_rejected(self):
        release = self.root / 'releases' / TAG
        (release / NAME).write_bytes(b'tampered package')
        payload = {'version': VERSION, 'channel': 'nightly', 'artifacts': {
            'windows-x64': {'fileName': 'windows.msi'},
            'macos-arm64': {'fileName': NAME, 'size': 1, 'sha256': '0' * 64}}}
        original = json.dumps({'payload': base64.b64encode(json.dumps(payload).encode()).decode()})
        (release / MANIFEST).write_text(original)
        result = self.publish()
        self.assertNotEqual(0, result.returncode)
        self.assertIn('does not match the signed manifest', result.stderr)
        self.assertEqual(original, (release / MANIFEST).read_text())


if __name__ == '__main__':
    unittest.main()
