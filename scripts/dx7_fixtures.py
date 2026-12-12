"""Reproduce the recovered DX7 set without redistributing any voices."""
import hashlib
import json
from pathlib import Path
from urllib.request import urlopen


def prepare():
    out = Path('build/dx7-fixtures')
    out.mkdir(parents=True, exist_ok=True)
    records = json.loads(Path('app/src/main/assets/dx7-catalog.json').read_text())['banks']
    if [r['id'] for r in records] != ['A', 'B', 'C', 'D', 'packed']:
        raise ValueError('Expected A–D and packed')
    banks = []
    for item in records:
        url = item['url']
        if not url.startswith('https://raw.githubusercontent.com/KingParamount/fm1-factory-presets/04b34cabd69745cf3a549af588619108e2866c0d/banks/'):
            raise ValueError('Unpinned input')
        path = out / url.split('/')[-1]
        if path.exists():
            data = path.read_bytes()
        else:
            with urlopen(url, timeout=30) as response:
                data = response.read(16385)
        digest = hashlib.sha256(data).hexdigest()
        if digest != item['sha256']:
            raise ValueError(f"{path.name}: got {digest}, expected {item['sha256']}")
        if item['id'] == 'packed':
            if len(data) != 16384 or b''.join(bank[6:-2] for bank in banks) != data:
                raise ValueError('Packed voices differ')
            for n, bank in enumerate(banks):
                payload = data[n * 4096:(n + 1) * 4096]
                if bank != bytes.fromhex('f0 43 00 09 20 00') + payload + bytes([-sum(payload) & 127, 247]):
                    raise ValueError(f'Invalid Yamaha bank {n + 1}')
        elif len(data) == 4104 and max(data[6:-1]) < 128:
            banks.append(data)
        else:
            raise ValueError(path.name)
        if not path.exists():
            path.write_bytes(data)
        print(path.name, digest)


if __name__ == '__main__':
    prepare()
