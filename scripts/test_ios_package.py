import hashlib
import json
import os
from pathlib import Path
import plistlib
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import ios_package as ipa


class DevicePackage(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.app = Path(temp.name) / "FM1Flasher.app"
        self.out = self.app.parent / "out"
        self.app.mkdir()
        project = ipa.expected()
        self.info = dict(CFBundleIdentifier="pl.ekim.fm1-flasher", CFBundleExecutable="FM1Flasher",
                         CFBundleShortVersionString=project["CFBundleShortVersionString"],
                         CFBundleVersion=project["CFBundleVersion"],
                         MinimumOSVersion="15.0", FM1BuildConfiguration="Debug")
        self.plist = self.app / "Info.plist"
        self.plist.write_bytes(plistlib.dumps(self.info))
        for name in ("about/app.md", "third_party/README.md", "third_party/m-flasher-LICENSE.txt", "third_party/Inter-OFL.txt", "compose-resources/composeResources/pl.ekim.fm1_flasher.resources/font/inter.ttf", "PrivacyInfo.xcprivacy", "LICENSE.md", "dx7-catalog.json", "mvave-open.json", "Assets.car", "FM1Flasher"):
            path = self.app / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b"fixture")
        (self.app / "FM1Flasher").chmod(0o755)
        (self.app / "FM1BuildDate.txt").write_text("2026-12-13\n")
        env = patch.dict(os.environ, GITHUB_SHA="a"*40, GITHUB_RUN_ID="123", GITHUB_RUN_ATTEMPT="1")
        env.start()
        self.addCleanup(env.stop)
        cmd = patch.object(ipa, "output", side_effect=lambda *args: {
            "vtool": " platform IOS\n minos 15.0", "lipo": "arm64"
        }.get(args[1], "version"))
        self.command = cmd.start()
        self.addCleanup(cmd.stop)

    def test_payload_layout(self):
        path = ipa.package(self.app, self.out)
        with zipfile.ZipFile(path) as archive:
            root = "Payload/FM1Flasher.app/"
            self.assertTrue(all(name.startswith(root) for name in archive.namelist()))
            self.assertIn(root + "Info.plist", archive.namelist())
            self.assertTrue((archive.getinfo(root+"FM1Flasher").external_attr >> 16) & 0o111)
        self.assertEqual(json.loads((self.out/"build.json").read_text())["source_sha"], "a"*40)

    def test_reject_wrong_platform(self):
        for platform, archs in [("IOSSIMULATOR", {"arm64"}), ("", {"arm64"}), ("IOS", {"x86_64"})]:
            with self.assertRaises(ValueError):
                ipa.validate_app(self.app, platform, archs)
        for platform in ("IOSSIMULATOR", "", "IOS\n platform IOSSIMULATOR"):
            self.command.side_effect = lambda *a: "arm64" if a[1] == "lipo" else " platform "+platform+"\n minos 15.0"
            with self.assertRaises(ValueError):
                ipa.package(self.app, self.out)

    def test_reject_incomplete_bundle(self):
        for name in ("FM1BuildDate.txt", "LICENSE.md", "about/app.md", "third_party/README.md", "third_party/m-flasher-LICENSE.txt", "third_party/Inter-OFL.txt", "compose-resources/composeResources/pl.ekim.fm1_flasher.resources/font/inter.ttf", "PrivacyInfo.xcprivacy", "FM1Flasher", "dx7-catalog.json", "mvave-open.json", "Assets.car"):
            path = self.app / name
            moved = path.rename(self.app.parent / path.name)
            with self.assertRaises(ValueError, msg=name):
                ipa.validate_app(self.app, "IOS", {"arm64"})
            moved.rename(path)
        for key in self.info:
            self.plist.write_bytes(plistlib.dumps({**self.info, key: self.info[key] + "9"}))
            with self.assertRaises(ValueError, msg=key):
                ipa.validate_app(self.app, "IOS", {"arm64"})
        self.plist.write_bytes(plistlib.dumps(self.info))
        for name in ("about/GoogleService-Info.plist", "embedded.mobileprovision", "other.app"):
            path = self.app / name
            path.touch()
            with self.assertRaises(ValueError):
                ipa.validate_app(self.app, "IOS", {"arm64"})
            path.unlink()

    def test_clean_rebuild(self):
        old = self.app / "old.txt"
        old.touch()
        ipa.package(self.app, self.out)
        old.unlink()
        path = ipa.package(self.app, self.out)
        self.assertNotIn("Payload/FM1Flasher.app/old.txt", zipfile.ZipFile(path).namelist())
        self.assertEqual((self.out/"SHA256SUMS").read_text(), hashlib.sha256(path.read_bytes()).hexdigest()+"  "+path.name+"\n")
        (self.out/"foreign").touch()
        with self.assertRaises(ValueError):
            ipa.package(self.app, self.out)

    def test_verify_rejects_mislabeled_run_or_simulator(self):
        ipa.package(self.app, self.out)
        manifest = self.out / "build.json"
        data = json.loads(manifest.read_text())
        for key, wrong in dict(run_id="999", attempt="3", platform="IOSSIMULATOR", arch="x86_64", unsigned=False).items():
            manifest.write_text(json.dumps({**data, key: wrong}))
            with self.assertRaises(ValueError, msg=key):
                ipa.verify(self.out)

    def test_missing_or_corrupt_artifact(self):
        path = ipa.package(self.app, self.out)
        path.write_bytes(b"bad")
        with self.assertRaises(ValueError):
            ipa.verify(self.out)
        path.unlink()
        with self.assertRaises(ValueError):
            ipa.verify(self.out)


class BuildContract(unittest.TestCase):
    def test_base_workflow(self):
        workflow = (ipa.ROOT/".github/workflows/ios-build.yml").read_text()
        self.assertNotIn("secrets.", workflow)
        self.assertIn("workflow_dispatch:", workflow)
        self.assertNotIn("push:", workflow)
        self.assertLess(workflow.index("ios_package.py --verify"), workflow.index("uses: actions/upload-artifact"))
        self.assertIn("if-no-files-found: error", workflow)

    def test_assets_and_manifest(self):
        root = ipa.ROOT/"iosApp"
        icons = root/"Assets.xcassets/AppIcon.appiconset"
        images = json.loads((icons/"Contents.json").read_text())["images"]
        sizes = set()
        for image in images:
            png = (icons/image["filename"]).read_bytes()
            size = int(image["size"].split("x")[0]) * int(image["scale"][0])
            self.assertEqual(png[:8], b"\x89PNG\r\n\x1a\n")
            self.assertEqual(png[16:24], size.to_bytes(4, "big") * 2)
            self.assertEqual(png[25], 2)  # RGB, no alpha
            sizes.add(size)
        self.assertEqual(sizes, {40, 58, 60, 80, 87, 120, 180, 1024})
        manifest = plistlib.loads((root/"PrivacyInfo.xcprivacy").read_bytes())
        self.assertIn({"NSPrivacyAccessedAPIType":"NSPrivacyAccessedAPICategorySystemBootTime",
                       "NSPrivacyAccessedAPITypeReasons":["35F9.1"]}, manifest["NSPrivacyAccessedAPITypes"])
