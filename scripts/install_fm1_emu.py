"""Install the optional FM-1 desktop test tools into the project's emu directory."""

import hashlib
import platform
import shutil
import subprocess
import tarfile
import tempfile
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.6.0"
RELEASE = f"https://github.com/joakimeriksson/fm1-emu/releases/download/v{VERSION}"
SHA256 = {
    "linux-x86_64": "68ab90db2ed4aac39de8f97c48c934350a5c489c5ab50669d56b2aef26a2d5d0",
    "linux-arm64": "0364a44c12c3e3e5f826b89a6ed8077cdf955ddb7cf12a469b33bf73f32cbf33",
    "macos-universal": "dad8d7420fd81ae1989e4d7ea6f02c4df23ed7cd07d0f6848e7774f40a60c2c3",
    "windows-x86_64": "75aabe9c8f4523cbf72f7800f87c63a2cd01cee984c85cfbcc1d44678f3c5f17",
}


def install():
    system = platform.system().lower()
    machine = platform.machine().lower()
    arch = {"amd64": "x86_64", "aarch64": "arm64"}.get(machine, machine)
    target = "macos-universal" if system == "darwin" else f"{system}-{arch}"
    if target not in SHA256:
        raise SystemExit(f"No fm1-emu release for {target}")

    dest = ROOT / "emu"
    windows = system == "windows"
    suffix = ".exe" if windows else ""
    package = f"fm1-emu-{VERSION}-{target}"
    filename = package + (".zip" if windows else ".tar.gz")
    cache = ROOT / "build" / "fm1-emu" / filename
    cache.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT) as temp:
        stage = Path(temp)
        archive = cache
        if not cache.is_file():
            archive = stage / filename
            print(f"Downloading {filename} ...", flush=True)
            with urllib.request.urlopen(f"{RELEASE}/{filename}", timeout=60) as response:
                with archive.open("wb") as output:
                    shutil.copyfileobj(response, output)
        if hashlib.sha256(archive.read_bytes()).hexdigest() != SHA256[target]:
            raise SystemExit(f"SHA-256 mismatch for {archive}. Check the download before retrying.")
        if archive != cache:
            archive.replace(cache)

        programs = ["fm1-emu" + suffix, "fm1-live" + suffix]
        files = programs + ["README.txt"]
        with (zipfile.ZipFile(cache) if windows else tarfile.open(cache)) as bundle:
            for name in files:
                member = f"{package}/{name}"
                data = bundle.read(member) if windows else bundle.extractfile(member).read()
                (stage / name).write_bytes(data)
        for name in programs:
            (stage / name).chmod(0o755)
        subprocess.run([str(stage / programs[0]), "--version"], check=True)

        if dest.is_symlink():
            raise SystemExit(f"Refusing to install into a symlink: {dest}")
        dest.mkdir(exist_ok=True)
        (dest / "work").mkdir(exist_ok=True)
        for name in files:
            path = dest / name
            if path.is_symlink() or (path.exists() and path.read_bytes() != (stage / name).read_bytes()):
                raise SystemExit(f"Refusing to overwrite {path}. Move it aside and retry.")
        for name in files:
            (stage / name).replace(dest / name)
    print(f"Installed fm1-emu and fm1-live in {dest}")


if __name__ == "__main__":
    try:
        install()
    except (OSError, subprocess.CalledProcessError) as error:
        raise SystemExit(f"Installation failed: {error}") from error
