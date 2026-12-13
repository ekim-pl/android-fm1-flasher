"""Build an unsigned, device-only Debug IPA and check the final handoff."""
import datetime
import hashlib
import json
import os
from pathlib import Path
import plistlib
import re
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
NAME = "FM1Flasher-unsigned.ipa"
FILES = {NAME, "SHA256SUMS", "build.json"}


def output(*args):
    return subprocess.check_output(args, text=True, stderr=subprocess.STDOUT).strip()


def expected():
    spec = (ROOT / "iosApp/project.yml").read_text()
    def setting(key):
        values = re.findall(r"^\s*" + key + r""":\s*['"]?([0-9.]+)['"]?\s*$""", spec, re.M)
        if len(values) != 1:
            raise ValueError(f"Missing or ambiguous {key}")
        return values[0]

    version, build = setting("MARKETING_VERSION"), setting("CURRENT_PROJECT_VERSION")
    if not re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,2}", version) or not re.fullmatch("[1-9][0-9]*", build):
        raise ValueError("Invalid project version")
    return dict(CFBundleIdentifier="pl.ekim.fm1-flasher", CFBundleExecutable="FM1Flasher",
                MinimumOSVersion="15.0", FM1BuildConfiguration="Debug",
                CFBundleShortVersionString=version, CFBundleVersion=build)


def validate_app(app: Path, platform: str, archs: set[str]) -> None:
    if app.name != "FM1Flasher.app" or app.is_symlink() or platform != "IOS" or archs != {"arm64"}:
        raise ValueError("Expected FM1Flasher.app for IOS arm64")
    for item in app.rglob("*"):
        if (item.is_symlink() or item.name.lower().endswith((".mobileprovision", ".app", ".p8", ".p12"))
                or item.name.lower() in {"googleservice-info.plist", "_codesignature"}):
            raise ValueError(f"Unexpected bundle entry: {item}")
    validate_resources(app)
    info = plistlib.loads((app/"Info.plist").read_bytes())
    for key, value in expected().items():
        if info.get(key) != value:
            raise ValueError(f"Unexpected {key}")


def validate_resources(app):
    for name in ("Info.plist", "FM1Flasher", "about/app.md", "third_party/README.md",
                 "third_party/m-flasher-LICENSE.txt", "third_party/Inter-OFL.txt", "PrivacyInfo.xcprivacy",
                 "LICENSE.md", "dx7-catalog.json", "mvave-open.json", "FM1BuildDate.txt", "Assets.car"):
        path = app / name
        if not path.is_file() or not path.stat().st_size:
            raise ValueError(f"Missing or empty {name}")
    fonts = app.rglob("composeResources/pl.ekim.fm1_flasher.resources/font/inter.ttf")
    if not any(font.is_file() and font.stat().st_size for font in fonts):
        raise ValueError("Missing Inter font for the shared interface")
    if not (app/"FM1Flasher").stat().st_mode & 0o111:
        raise ValueError("Missing executable bit")
    datetime.date.fromisoformat((app/"FM1BuildDate.txt").read_text().strip())
    info = plistlib.loads((app/"Info.plist").read_bytes())
    if "FM1AnalyticsEnvironment" in info or any(k.upper().startswith("FIREBASE") for k in info):
        raise ValueError("Unexpected analytics configuration")


def provenance():
    sha = os.environ["GITHUB_SHA"]
    if not re.fullmatch("[0-9a-f]{40}", sha):
        raise ValueError("Invalid source SHA")
    return dict(source_sha=sha, run_id=os.environ["GITHUB_RUN_ID"], attempt=os.environ["GITHUB_RUN_ATTEMPT"],
                product=expected(), platform="IOS", arch="arm64", unsigned=True)


def verify(out):
    if {p.name for p in out.iterdir()} != FILES or any(p.is_symlink() for p in out.iterdir()):
        raise ValueError("Incomplete or unexpected output")
    digest = hashlib.sha256((out/NAME).read_bytes()).hexdigest()
    data = json.loads((out/"build.json").read_text())
    if (data["sha256"] != digest or (out/"SHA256SUMS").read_text() != f"{digest}  {NAME}\n"
            or any(data.get(k) != v for k, v in provenance().items())):
        raise ValueError("Artifact metadata mismatch")
    with zipfile.ZipFile(out/NAME) as archive:
        if archive.testzip() is not None:
            raise ValueError("Damaged IPA")


def package(app: Path, out: Path) -> Path:
    out.mkdir(parents=True, exist_ok=True)
    if out.is_symlink() or any(p.name not in FILES or p.is_symlink() or not p.is_file() for p in out.iterdir()):
        raise ValueError("Use a dedicated output directory")
    for path in out.iterdir():
        path.unlink()
    binary = app/"FM1Flasher"
    if not binary.is_file():
        raise ValueError("Missing executable")
    build = output("xcrun", "vtool", "-show-build", binary)
    platforms = re.findall(r"^\s*platform\s+(\S+)", build, re.M)
    if re.findall(r"^\s*minos\s+(\S+)", build, re.M) not in (["15.0"], ["15.0.0"]):
        raise ValueError("Unexpected Mach-O deployment target")
    validate_app(app, " ".join(platforms), set(output("xcrun", "lipo", "-archs", binary).split()))
    tools = {"xcode": output("xcodebuild", "-version"), "sdk": output("xcrun", "--sdk", "iphoneos", "--show-sdk-version"),
             "xcodegen": output("xcodegen", "--version"), "java": output("java", "-version"),
             "gradle": output(str(ROOT/"gradlew"), "--version")}
    with tempfile.TemporaryDirectory(dir=out.parent) as temp:
        stage = Path(temp)
        with zipfile.ZipFile(stage/NAME, "w", zipfile.ZIP_DEFLATED) as archive:
            for path in [app, *sorted(app.rglob("*"))]:
                archive.write(path, Path("Payload") / path.relative_to(app.parent))
        digest = hashlib.sha256((stage/NAME).read_bytes()).hexdigest()
        manifest = dict(provenance(), tools=tools, sha256=digest)
        (stage/"build.json").write_text(json.dumps(manifest, indent=2)+"\n")
        (stage/"SHA256SUMS").write_text(f"{digest}  {NAME}\n")
        for name in FILES:
            (stage/name).replace(out/name)
    verify(out)
    return out/NAME


if __name__ == "__main__":
    if sys.argv[1] == "--verify":
        verify(Path(sys.argv[2]))
    else:
        print(package(Path(sys.argv[1]), Path(sys.argv[2])))
