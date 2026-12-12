"""Public ROM fixtures and a transport-free adapter for pinned upstream Rust plans."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.request
import zipfile

from release_fixtures import HttpsRedirect, LIMIT, fixtures, prepare

REV = '500cb94c390ab5b25d9b34151f4c15ae8d3dc5a0'
EXTRA = Path('scripts/rom-fixtures.json')
OUT = Path('build/rom-fixtures')
BASES = {'v16': 'B36014', 'mini16': 'B36014', 'smk37-pro-v16': 'EB6014', 'smk37-elite-v16': 'EB6014'}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def packages():
    prepare()
    files = {k: Path('build/firmware-fixtures', k + '.fwsc') for k in fixtures()}
    OUT.mkdir(parents=True, exist_ok=True)
    opener = urllib.request.build_opener(HttpsRedirect())
    for name, spec in json.loads(EXTRA.read_text()).items():
        target = OUT / (name + '.fwsc')
        if target.exists():
            raw = target.read_bytes()
        else:
            req = urllib.request.Request(spec['url'], headers={'Accept': 'application/octet-stream', 'User-Agent': 'android-fm1-flasher-fixtures'})
            with opener.open(req, timeout=60) as response:
                raw = response.read(64 * LIMIT if name == 'mini16' else LIMIT + 1)
            if name == 'mini16':
                with zipfile.ZipFile(io.BytesIO(raw)) as archive:
                    entry, = [e for e in archive.infolist() if e.filename.lower().endswith('.fwsc')
                              and e.file_size <= LIMIT and '__MACOSX' not in e.filename]
                    raw = archive.read(entry)
        if sha(raw) != spec['sha256'] or len(raw) > LIMIT:
            raise ValueError(f"{name}: received {sha(raw)}, expected {spec['sha256']}. Check author and Rust reference.")
        if not target.exists():
            target.write_bytes(raw)
        files[name] = target
    if len(files) != 18:
        raise ValueError('Expected 18 separate ROM fixtures')
    return files


def reference(repo, tmp):
    # Extract the original methods verbatim. Exclude USB, filesystem writers and GUI dependencies.
    def source(name):
        return subprocess.check_output(['git', '-C', repo, 'show', REV + ':' + name])

    for name in ['boards', 'formats', 'sectormap']:
        (tmp / (name + '.rs')).write_bytes(source('src/' + name + '.rs'))
    for tag in ['fm1', 'smk37']:
        (tmp / (tag + '.boot')).write_bytes(source('data/bootloader-' + tag + '.boot'))
    ops = source('src/ops.rs').decode().splitlines(True)

    def lines(start, end):
        return ''.join(ops[start - 1:end])

    code = """
#![allow(dead_code, unused_imports)]
mod boards; mod formats; mod sectormap;
use boards::*; use formats::*; use sectormap::*; use std::path::Path;
#[derive(Debug)] pub enum Error { Refused(String) }
struct Dev(u32);
impl Dev { fn chip_key(&self)->u16 { CHIP_KEY } fn flash_id(&self)->u32 { self.0 } }
struct Session { dev: Dev, flash: Vec<u8>, analysis: Analysis, board_override: Option<&'static Board>,
                 unit_id: Option<String> }
""" + lines(45, 127).replace('../data/bootloader-', '') + lines(665, 669) + lines(701, 705)
    code += 'impl Session {\n' + lines(203, 209) + lines(296, 561) + """
}
fn main() {
    let a: Vec<_> = std::env::args().collect();
    let raw = std::fs::read(&a[2]).unwrap();
    if a[1] == "stock" {
        let mut f = Package::parse(&raw).unwrap().flash;
        f.resize(FLASH_SIZE, 255);
        std::fs::write(&a[3], f).unwrap();
        return;
    }
    let flash = std::fs::read(&a[1]).unwrap();
    let id = u32::from_str_radix(&a[3], 16).unwrap();
    let analysis = Analysis::new(&flash, Some(id), CHIP_KEY);
    let s = Session { flash, dev:Dev(id), analysis, board_override:None, unit_id:Some("0102030405060708".into()) };
    let plan = match a[5].as_str() {
        "boot" => s.plan_bootloader(None, None),
        "stockBoot" => s.plan_bootloader(None, Some(&raw)),
        "restore" | "keep" => s.plan_restore(&raw, backup_unit_id(Path::new(&a[2])).as_deref(), a[5]=="keep"),
        _ => s.plan_firmware(&raw)
    };
    match plan {
        Ok(p) => {
            std::fs::write(&a[4], &p.target).unwrap();
            println!("{}|{}|{:?}", ranges_text(&p.allowed), ranges_text(&p.runs()), p.warnings);
        },
        Err(Error::Refused(e)) => println!("ERR|{e}"),
    }
}
"""
    src = tmp / 'reference.rs'
    src.write_text(code)
    exe = tmp / 'reference'
    subprocess.run([os.environ.get('RUSTC', 'rustc'), '--edition=2024', '-O', src, '-o', exe], check=True)
    return exe


def check_export(exe, files, tmp):
    image = OUT / 'roundtrip.bin'
    meta = json.loads(image.with_suffix('.json').read_text())
    before = tmp / 'stock.bin'
    subprocess.run([exe, 'stock', files['v16'], before], check=True)
    data = bytearray(before.read_bytes())
    if image.read_bytes() != data or meta.get('sha256') != sha(data):
        raise ValueError('Android export does not match the stock image')
    if meta['flash'] != '0xB36014' or meta['chip key'] != '0x980F' or meta['unit id'] != '0102030405060708':
        raise ValueError('Incorrect Linux metadata')
    # A nonblank factory difference is restored only if Rust could read the matching UID.
    data[0xFF010] = 1
    before.write_bytes(data)
    row = run(exe, 'v16', before, 'android', image, BASES['v16'], tmp / 'restored.bin', 'restore')
    if row.get('target') != meta['sha256']:
        raise ValueError('Rust did not restore the Android export')


def vectors(files, exe, tmp):
    target = tmp / 'result.bin'
    for base, chip in BASES.items():
        before = tmp / 'before.bin'
        subprocess.run([exe, 'stock', files[base], before], check=True)
        for name, pkg in files.items():
            yield run(exe, base, before, name, pkg, chip, target, 'firmware')
        yield run(exe, base, before, base, files[base], chip, target, 'boot')
        yield run(exe, base, before, base, files[base], chip, target, 'stockBoot')
        for uid in ['0102030405060708', '0807060504030201', '–']:
            saved = tmp / 'saved.bin'
            data = bytearray(before.read_bytes())
            for at in [0x1000, 0xA0000, 0xC1000, 0xFF010]:
                data[at] ^= 1
            saved.write_bytes(data)
            saved.with_suffix('.json').write_text(json.dumps({'unit id': uid, 'sha256': sha(data)}, ensure_ascii=False))
            for op in ['restore', 'keep']:
                yield run(exe, base, before, uid, saved, chip, target, op)


def run(exe, base, before, name, pkg, chip, target, op):
    result = subprocess.check_output([exe, before, pkg, chip, target, op], text=True).strip()
    fields = result.split('|', 2)
    row = dict(base=base, chip=chip, before=sha(before.read_bytes()), op=op, name=name, input=sha(pkg.read_bytes()))
    if fields[0] == 'ERR':
        return dict(row, refusal=fields[1])
    return dict(row, allowed=fields[0], sectors=fields[1], warnings=json.loads(fields[2]), target=sha(target.read_bytes()))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--reference', type=Path, help='local m-flasher git repository')
    parser.add_argument('--check-export', action='store_true', help='check the synthetic Android export after romParityTest')
    args = parser.parse_args()
    if args.check_export and not args.reference:
        parser.error('--check-export requires --reference')
    files = packages()
    if args.reference:
        with tempfile.TemporaryDirectory() as directory:
            tmp = Path(directory)
            exe = reference(args.reference, tmp)
            if args.check_export:
                check_export(exe, files, tmp)
            data = list(vectors(files, exe, tmp))
            (OUT / 'vectors.json').write_text(json.dumps(data, indent=2, ensure_ascii=False) + '\n')
