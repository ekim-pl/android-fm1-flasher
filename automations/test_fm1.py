import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import fm1
import preview


class LocalLabTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.dest = Path(temp.name) / 'backup'
        self.data = bytes(1048576)
        self.meta = dict(id='12345678-0000-0000-0000-000000000000', uid='0102030405060708',
                         verified=True, size=len(self.data), schema=2, chipKey=0x980F, flashId=0xB36014,
                         bootHash=fm1.sha(self.data[:16384]), sha256=fm1.sha(self.data))

    def test_backup_readback_and_reject_wrong_unit(self):
        def read(cmd, path):
            if cmd == 'ls':
                return self.meta['id'].encode()
            return self.data if path.endswith(fm1.IMAGE) else json.dumps(self.meta).encode()
        with patch.object(fm1, 'app', read):
            fm1.backup('12345678', self.dest, None)
        self.assertEqual(self.meta, fm1.load_saved(self.dest))
        with self.assertRaisesRegex(ValueError, 'Instrument changed'):
            fm1.load_saved(self.dest, dict(self.meta, uid='0807060504030201'))
        for key, value in [('verified', False), ('uid', None), ('bootHash', ''), ('sha256', '')]:
            with self.assertRaises(ValueError):
                fm1.validate(self.data, dict(self.meta, **{key: value}))

    def test_wrong_hash_and_failed_write_never_count_as_success(self):
        for status, digest in [('verified', 'wrong'), ('failed', fm1.BOOT)]:
            responses = [self.meta['id'].encode(), b'result.json',
                         json.dumps(dict(status=status, packageSha256=digest)).encode()]
            with patch.object(fm1, 'app', side_effect=responses), self.assertRaises(ValueError):
                fm1.result('12345678', 'boot')

    def test_refused_package_never_uses_picker(self):
        with patch.object(preview, 'agent') as agent, self.assertRaises(ValueError):
            preview.select_file('', fm1.PACKAGES['baudgirl-fm1-va'])
        agent.assert_not_called()

    def test_only_preview_never_write(self):
        top = 'App: pl.ekim.fm1_flasher\nInstrument tools\n@e1 [button] "Install firmware"'
        for name, first, second, plan, digest in [
                ('boot', 'Bootloader', 'm-bootloader 3.1',
                 'Preview: Install bootloader m-bootloader 3.1 · fm1 0x00000–0x03FFF', fm1.BOOT),
                ('restore', 'Restore backup', 'Full flash backup · 12345678 · ROM',
                 'Preview: Restore backup including bootloader 12345678', self.meta['sha256'])]:
            screens = iter([top + f'\n@e2 [button] "{first}"',
                            f'[checkbox] [unchecked] Keep current bootloader\n@e3 [button] "{second}"',
                            'Device tools result ready ' + plan,
                            'Restoring as a backup of this unit. SHA-256 ' + digest +
                            '\n@e4 [button] "Write reviewed plan"'])
            with patch.object(preview, 'snapshot', side_effect=screens), patch.object(preview, 'agent') as agent, \
                    patch.object(preview.time, 'sleep'), patch.object(preview, 'load_saved', return_value=self.meta), \
                    patch.object(preview, 'directory', return_value='files/recovery/' + self.meta['id']):
                preview.preview(name, self.dest)
                taps = [call.args for call in agent.call_args_list if call.args[0] == 'tap']
                self.assertEqual([('tap', '@e2'), ('tap', '@e3')], taps)
