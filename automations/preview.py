"""Navigate English Android API 36 via a device-bound agent-device command. Never confirm writes."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import time

from fm1 import BOOT, PACKAGES, check, directory, load_saved


def agent(*args):
    return subprocess.check_output([os.environ['AGENT_DEVICE'], *args], text=True, timeout=30)


def snapshot():
    return agent('snapshot', '--force-full')


def tap(view, label, kind='button'):
    suffix = r', [^"]*' if kind == 'cardview' else ''
    matches = re.findall(r'(@e\d+) \[' + kind + r'\] "' + re.escape(label) + suffix + '"', view)
    check(len(matches) == 1, 'Expected one visible control: ' + label)
    print(agent('tap', matches[0]).strip(), label, flush=True)
    time.sleep(0.7)
    return snapshot()


def select_file(view, item):
    check('refusal' not in item, 'Refused ROM package')
    view = tap(view, 'Install firmware')
    view = tap(view, 'Import FWSC file…')
    check('com.google.android.documentsui' in view, 'Select Downloads in the system file picker')
    if item['filename'] not in view:
        view = tap(view, 'FM1-seria-1212', 'cardview')
    if not re.search(r'\[cardview\] "' + re.escape(item['filename']) + ',', view):
        agent('swipe', '500', '1840', '500', '780')
        time.sleep(0.7)
        view = snapshot()
    return tap(view, item['filename'], 'cardview')


def select_backup(view, meta):
    prefix = meta['id'][:8]
    check(directory(prefix) == 'files/recovery/' + meta['id'], 'Wrong snapshot')
    view = tap(view, 'Restore backup')
    check('[checkbox] [unchecked]' in view and 'Keep current bootloader' in view,
          'Expected full restore including bootloader')
    labels = re.findall(r'\[button\] "(Full flash backup · ' + prefix + r' · [^"]*)"', view)
    check(len(labels) == 1, 'Expected one visible full backup. Check the list manually.')
    return tap(view, labels[0])


def preview(name, folder=None):
    view = snapshot()
    check('App: pl.ekim.fm1_flasher' in view and
          ('Instrument tools' in view or 'Show flash map and details' in view), 'Open Instrument tools')
    check('Write reviewed plan' not in view, 'Resolve the current plan in Android first')
    if '"Install firmware"' not in view:
        agent('swipe', '534', '669', '532', '1985')
        time.sleep(0.7)
        view = snapshot()
    check('[disabled]' not in '\n'.join(x for x in view.splitlines() if '"Install firmware"' in x),
          'Wait for the previous operation to finish')
    if name == 'backup':
        view = tap(tap(view, 'Back up'), 'Read and back up ROM flash')
        expected, digest = ('Application:',), None
    elif name == 'restore':
        check(folder is not None, 'Supply the full backup directory')
        meta = load_saved(folder)
        view = select_backup(view, meta)
        expected, digest = ('Preview: Restore backup including bootloader', meta['id'][:8]), meta['sha256']
    elif name == 'boot':
        view = tap(tap(view, 'Bootloader'), 'm-bootloader 3.1')
        expected, digest = ('Preview: Install bootloader', 'm-bootloader 3.1 · fm1', '0x00000–0x03FFF'), BOOT
    else:
        item = PACKAGES[name]
        view = select_file(view, item)
        expected, digest = ('Preview: Install firmware over ROM', item['product']), item['sha256']
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        if 'Allow FM‑1 Flasher to access WL80UBOOT1.00?' in view:
            view = tap(view, 'OK')
        if 'Device tools result ready' in view and all(s in view for s in expected):
            break
        time.sleep(1)
        view = snapshot()
    else:
        raise ValueError('No matching result. Inspect the screen.')
    for line in view.splitlines():
        if any(s in line for s in ('Saved snapshot:', 'Preview:', ' → ', '0x04000', '0x00000')):
            print(line.strip())
    if not digest:
        return
    agent('gesture', 'pan', '520', '1750', '0', '-990', '650')
    time.sleep(0.7)
    view = snapshot()
    if name in PACKAGES:
        check('Keep current bootloader' in view, 'Check boot setting manually')
    if name == 'restore':
        check('Restoring as a backup of this unit.' in view, 'Check backup identity manually')
    if 'Data layouts differ' in view:
        print('WARNING: Layout change. Old presets or sequences may be replaced or unreadable.')
    check('SHA-256 ' + digest in view, 'Check SHA-256 manually')
    print('Preview only. Check data warnings and backup before confirming in Android.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['backup', 'restore', 'boot', *PACKAGES])
    parser.add_argument('folder', type=Path, nargs='?')
    args = parser.parse_args()
    preview(args.action, args.folder)
