"""Local FM-1 lab. Only the Android confirmation screen can start a flash write."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import zipfile

HERE = Path(__file__).resolve().parent
PACKAGES = json.loads((HERE / 'packages.json').read_text())
BOOT = '9e6dd8b83c0f258e1533bea9a39bf1226a6ff4315bb4b4c730df89f6e3a33393'
IMAGE = 'full-flash-before.bin'


def check(cond, reason):
    if not cond:
        raise ValueError(reason)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def adb(*args):
    serial = os.environ.get('ANDROID_SERIAL', '')
    check(re.fullmatch('emulator-[0-9]+', serial), 'Set ANDROID_SERIAL to one emulator')
    return subprocess.check_output(['adb', '-s', serial, *args], timeout=30)


def app(*args):
    return adb('exec-out', 'run-as', 'pl.ekim.fm1_flasher', *args)


def prepare(push):
    cache = HERE.parent / 'build' / 'fm1-lab'
    cache.mkdir(parents=True, exist_ok=True)
    remote = '/storage/emulated/0/Download/FM1-seria-1212'
    accepted = []
    for name, spec in PACKAGES.items():
        file = cache / spec['filename']
        data = file.read_bytes() if file.exists() else subprocess.check_output([
            'curl', '--fail', '--silent', '--show-error', '--location', '--proto', '=https',
            '--max-time', '60', '--max-filesize', '2097152', '-H', 'Accept: application/octet-stream',
            spec['url']])
        check(sha(data) == spec['sha256'], f"{name}: got {sha(data)}, expected {spec['sha256']}")
        file.write_bytes(data)
        if 'refusal' not in spec:
            accepted.append(file)
        print(name, spec.get('refusal', 'SHA-256 OK'))
    if push:
        adb('shell', 'mkdir', '-p', remote)
        for file in accepted:
            path = remote + '/' + file.name
            adb('push', str(file), path)
            check(adb('shell', 'sha256sum', path).decode().split()[0] == sha(file.read_bytes()), path)
            adb('shell', 'content', 'call', '--uri', 'content://media', '--method', 'scan_file', '--arg', path)


def directory(prefix):
    check(re.fullmatch('[a-f0-9]{8}', prefix), 'Expected the eight characters from Saved snapshot')
    matches = [s for s in app('ls', 'files/recovery').decode().split()
               if re.fullmatch('[0-9a-f-]{36}', s) and s.startswith(prefix)]
    check(len(matches) == 1, 'Missing or ambiguous snapshot')
    return 'files/recovery/' + matches[0]


def validate(data, meta):
    check(meta['verified'] is True and meta['schema'] == 2 and
          re.fullmatch('[a-fA-F0-9]{16}', meta.get('uid') or ''), 'Unverified or incomplete backup')
    check(len(data) == meta['size'] == 1048576 and meta['chipKey'] == 0x980F, 'Size or chip key')
    check(meta['flashId'] in (0xB36014, 0x856014), 'Unexpected JEDEC')
    check(sha(data) == meta['sha256'] and sha(data[:16384]) == meta['bootHash'], 'Image or boot SHA-256')


def load_saved(path, expected=None):
    meta = json.loads((path / 'backup.json').read_bytes())
    data = (path / 'FM1.bin').read_bytes()
    validate(data, meta)
    if expected:
        check(all(expected[k] == meta[k] for k in ('uid', 'flashId', 'chipKey')), 'Instrument changed')
    return meta


def plan(folder, source, after):
    meta = load_saved(folder)
    root = HERE.parent
    if source == 'boot':
        path = root / 'app/src/main/assets/fm1-uboot-3.1.boot'
        check(sha(path.read_bytes()) == BOOT, 'Unexpected bootloader')
    elif source in PACKAGES:
        spec = PACKAGES[source]
        path = root / 'build/fm1-lab' / spec['filename']
        check(sha(path.read_bytes()) == spec['sha256'], 'Unexpected firmware')
    else:
        load_saved(Path(source), meta)
        path = Path(source) / 'FM1.bin'
        source = 'restore'
    home = Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle'))
    stdlib = next(home.glob('caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/*/*/kotlin-stdlib-2.2.21.jar'), None)
    check(stdlib and (root / 'shared/build/libs/shared-jvm.jar').exists(), 'Run ./gradlew :shared:jvmJar')
    # Real UIDs were compared above. Keep them out of the process list.
    command = ['java', '-cp', f'{root}/shared/build/libs/shared-jvm.jar:{stdlib}', HERE / 'CheckPlan.java',
               folder / 'FM1.bin', path, hex(meta['flashId']), '0102030405060708', source]
    if after:
        load_saved(after, meta)
        command.append(after / 'FM1.bin')
    subprocess.run(command, check=True)


def backup(prefix, dest, first):
    folder = directory(prefix)
    data = app('cat', folder + '/' + IMAGE)
    raw = app('cat', folder + '/backup.json')
    meta = json.loads(raw)
    check(folder.endswith('/' + meta['id']), 'Backup ID mismatch')
    validate(data, meta)
    if first:
        original = json.loads(first.read_bytes())
        check(all(original[k] == meta[k] for k in ('uid', 'flashId', 'chipKey')), 'Instrument changed')
    dest.mkdir(mode=0o700, parents=True, exist_ok=False)
    (dest / 'backup.json').write_bytes(raw)
    (dest / 'FM1.bin').write_bytes(data)
    sidecar = {'unit id': meta['uid'], 'flash': hex(meta['flashId']), 'chip key': hex(meta['chipKey']),
               'sha256': sha(data)}
    (dest / 'FM1.json').write_text(json.dumps(sidecar, indent=2))
    with zipfile.ZipFile(dest / 'FM1.zip', 'x', zipfile.ZIP_DEFLATED) as z:
        z.writestr(IMAGE, data)
        z.writestr('backup.json', raw)
    with zipfile.ZipFile(dest / 'FM1.zip') as z:
        validate(z.read(IMAGE), json.loads(z.read('backup.json')))
    validate((dest / 'FM1.bin').read_bytes(), json.loads((dest / 'backup.json').read_bytes()))
    print('Verified full backup, boot, ZIP and BIN:', dest)


def result(prefix, source):
    path = directory(prefix) + '/result.json'
    if source == 'boot':
        expected = BOOT
    elif source in PACKAGES:
        expected = PACKAGES[source]['sha256']
    else:
        expected = sha(Path(source).read_bytes())
    for _ in range(60):
        if 'result.json' in app('ls', path.rsplit('/', 1)[0]).decode().split():
            status = json.loads(app('cat', path))
            check(status['packageSha256'] == expected, 'Unexpected source SHA-256')
            if status['status'] != 'writing':
                check(status['status'] == 'verified', 'Write failed. Do not retry automatically')
                print('Memory verified by Android. Source SHA-256 matches.')
                return
        time.sleep(1)
    raise TimeoutError('No verified result. Do not disconnect or retry automatically')


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='command', required=True)
    sub.add_parser('prepare').add_argument('--push', action='store_true')
    preview = sub.add_parser('plan')
    preview.add_argument('folder', type=Path)
    preview.add_argument('source', help='Package ID, boot or full backup directory')
    preview.add_argument('--after', type=Path, help='Compare all bytes to a later backup')
    save = sub.add_parser('backup')
    save.add_argument('prefix')
    save.add_argument('dest', type=Path)
    save.add_argument('--first', type=Path, help='First backup.json for UID check')
    verify = sub.add_parser('result')
    verify.add_argument('prefix')
    verify.add_argument('source', help='Package ID, boot or original backup BIN')
    args = parser.parse_args()
    if args.command == 'prepare':
        prepare(args.push)
    elif args.command == 'plan':
        plan(args.folder, args.source, args.after)
    elif args.command == 'backup':
        backup(args.prefix, args.dest, args.first)
    elif args.command == 'result':
        result(args.prefix, args.source)


if __name__ == '__main__':
    try:
        main()
    except (ValueError, KeyError, OSError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
