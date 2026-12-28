import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

import ios_package


ROOT = Path(__file__).resolve().parents[1]


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.directory = Path(tmp.name)
        self.ipa = self.directory / "FM1Flasher.ipa"
        self.ipa.write_bytes(b"synthetic release")
        digest = hashlib.sha256(self.ipa.read_bytes()).hexdigest()
        self.env = dict(os.environ, GITHUB_SHA="a"*40, SOURCE_SHA="a"*40,
                        IOS_TEAM_ID="A123456789", BUILD_NUMBER="51", APPROVED_SHA256=digest)
        self.manifest = dict(source_sha="a"*40, team="A123456789", build="51",
                             bundle="pl.ekim.fm1-flasher", version=ios_package.expected()["CFBundleShortVersionString"],
                             expires="2099-12-01T00:00:00+00:00", sha256=digest)

    def verify(self, **changes):
        (self.directory / "release.json").write_text(json.dumps({**self.manifest, **changes}))
        return subprocess.run(["bash", "scripts/ios_release.sh", "verify", self.directory],
                              cwd=ROOT, env=self.env, capture_output=True, text=True)

    def test_valid(self):
        run = self.verify()
        self.assertEqual(run.returncode, 0, run.stderr)

    def test_reject_wrong_candidate(self):
        for key, value in dict(source_sha="b"*40, team="B123456789", build="52",
                               bundle="pl.ekim.fm1_flasher", version=self.manifest["version"] + "9",
                               expires="2001-01-01T00:00:00+00:00", sha256="f"*64).items():
            with self.subTest(key=key):
                self.assertNotEqual(self.verify(**{key: value}).returncode, 0)

    def test_reject_invalid_settings(self):
        self.env["IOS_TEAM_ID"] = "short"
        self.assertNotEqual(self.verify(team="short").returncode, 0)
        self.env["IOS_TEAM_ID"] = self.manifest["team"]
        self.env["BUILD_NUMBER"] = "0"
        self.assertNotEqual(self.verify(build="0").returncode, 0)

    def test_reject_wrong_approved_digest_even_when_manifest_matches(self):
        self.env["APPROVED_SHA256"] = "b"*64
        self.assertNotEqual(self.verify().returncode, 0)

    def test_reject_corruption(self):
        self.ipa.write_bytes(b"modified")
        self.assertNotEqual(self.verify().returncode, 0)

    def test_existing_build_even_processing_blocks_reuse(self):
        from ios_release import require_available
        require_available({"data": []})
        for result in [{"data": [{"attributes": {"processingState": "PROCESSING"}}]},
                       {"errors": [{}]}, {"data": None}]:
            with self.subTest(result=result), self.assertRaises(ValueError):
                require_available(result)

    def test_expired_development_or_wrong_certificate_profile(self):
        import datetime as dt
        from unittest.mock import patch
        from ios_release import profile

        certificate = b"cert"
        team = self.manifest["team"]
        appid = team + "." + self.manifest["bundle"]
        valid = dict(TeamIdentifier=[team], UUID="abcd1234-ffff-1111-2222-000000000000",
                     ExpirationDate=dt.datetime(2099, 1, 1), DeveloperCertificates=[b"cert"],
                     Entitlements={"application-identifier": appid, "get-task-allow": False,
                                   "com.apple.developer.team-identifier": team})
        with patch.dict(os.environ, self.env):
            self.assertEqual(profile(valid, certificate), valid["UUID"])
            for changes in (dict(DeveloperCertificates=[b"wrong"]), dict(ProvisionedDevices=[]),
                            dict(ProvisionsAllDevices=True), dict(ExpirationDate=dt.datetime(2000, 1, 1)),
                            dict(Entitlements={**valid["Entitlements"], "get-task-allow": True}),
                            dict(Entitlements={**valid["Entitlements"], "application-identifier": team + ".*"})):
                with self.subTest(changes=changes), self.assertRaises(ValueError):
                    profile({**valid, **changes}, certificate)

    def test_export_uses_apple_selector_but_checks_full_certificate(self):
        import datetime as dt
        import plistlib
        from unittest.mock import patch
        from ios_release import options

        team = self.manifest["team"]
        profile = dict(TeamIdentifier=[team], UUID="abcd1234-ffff-1111-2222-000000000000",
                       ExpirationDate=dt.datetime(2099, 1, 1), DeveloperCertificates=[b"other", b"leaf"],
                       Entitlements={"application-identifier": team + "." + self.manifest["bundle"],
                                     "com.apple.developer.team-identifier": team})
        (self.directory / "profile.plist").write_bytes(plistlib.dumps(profile))
        cert = self.directory / "distribution.der"
        selector = "A" * 40
        with patch.dict(os.environ, self.env):
            for wrong in (b"", b"leaF", selector.encode()):
                cert.write_bytes(wrong)
                with self.assertRaises(ValueError):
                    options(self.directory, selector)
            cert.write_bytes(b"leaf")
            options(self.directory, selector)
            exported = plistlib.loads((self.directory / "ExportOptions.plist").read_bytes())
            self.assertEqual(selector, exported["signingCertificate"])

    def test_refuse_non_private_or_repeated_dispatch_before_key_handling(self):
        head = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
        env = dict(self.env, GITHUB_REF="refs/heads/main", SOURCE_SHA=head, GITHUB_SHA=head,
                   GITHUB_EVENT_NAME="workflow_dispatch", GITHUB_RUN_ATTEMPT="1", PRIVATE_RELEASE="true")
        for key, value in dict(GITHUB_REF="refs/heads/other", PRIVATE_RELEASE="false",
                               GITHUB_RUN_ATTEMPT="2", GITHUB_EVENT_NAME="pull_request").items():
            run = subprocess.run(["bash", "scripts/ios_release.sh", "upload"],
                                 env={**env, key: value}, cwd=ROOT, capture_output=True, text=True)
            self.assertNotEqual(run.returncode, 0)
            self.assertIn("private main", run.stderr)

    def test_refuse_different_signer_even_if_profile_contains_both(self):
        from ios_release import verify_signer
        verify_signer(b"expected", b"expected")
        with self.assertRaises(ValueError):
            verify_signer(b"unexpected", b"expected")

    def test_live_repository_guard(self):
        head = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
        env = dict(self.env, GITHUB_REF="refs/heads/main", SOURCE_SHA=head, GITHUB_SHA=head,
                   GITHUB_EVENT_NAME="workflow_dispatch", GITHUB_RUN_ATTEMPT="1", PRIVATE_RELEASE="true",
                   GITHUB_REPOSITORY="fixture/example", PATH=str(self.directory)+":"+os.environ["PATH"])
        gh = self.directory/"gh"
        gh.write_text("""#!/bin/sh
case "$2" in
  repos/fixture/example) echo "$VISIBILITY" ;;
  repos/fixture/example/commits/main) echo "$TIP" ;;
  *) exit 2 ;;
esac
""")
        gh.chmod(0o755)
        for private, tip, valid in (("true", head, True), ("false", head, False), ("true", "a"*40, False)):
            run = subprocess.run(["bash", "scripts/ios_release.sh", "guard"], cwd=ROOT,
                                 env={**env, "VISIBILITY":private, "TIP":tip}, capture_output=True)
            self.assertEqual(run.returncode == 0, valid, run.stderr)
