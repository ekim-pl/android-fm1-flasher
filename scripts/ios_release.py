"""Private iOS release checks. No external Python dependencies."""
import datetime as dt
import hashlib
import json
import os
from pathlib import Path
import plistlib
import re
import subprocess
import sys
import tempfile
import urllib.parse
import urllib.request

from ios_package import expected, validate_resources

BUNDLE = "pl.ekim.fm1-flasher"
ENV = os.environ


def check(ok, message):
    if not ok:
        raise ValueError(message)


def candidate():
    sha, team, build = ENV["SOURCE_SHA"], ENV["IOS_TEAM_ID"], ENV["BUILD_NUMBER"]
    check(re.fullmatch("[0-9a-f]{40}", sha) and sha == ENV["GITHUB_SHA"], "Wrong source")
    check(re.fullmatch("[A-Z0-9]{10}", team), "Wrong team")
    check(re.fullmatch("[1-9][0-9]*", build), "Wrong build")
    return dict(source_sha=sha, team=team, bundle=BUNDLE,
                version=expected()["CFBundleShortVersionString"], build=build)


def digest(directory):
    return hashlib.sha256((directory / "FM1Flasher.ipa").read_bytes()).hexdigest()


def verify(directory):
    actual = json.loads((directory / "release.json").read_text())
    for name, value in candidate().items():
        check(actual[name] == value, f"Wrong {name}")
    check(dt.datetime.fromisoformat(actual["expires"]) > dt.datetime.now(dt.timezone.utc),
          "Expired profile")
    check(digest(directory) == actual["sha256"] == ENV["APPROVED_SHA256"], "Wrong IPA digest")


def require_available(response):
    check(response.get("data") == [] and "errors" not in response,
          "Build number used or unknown. Inspect App Store Connect before proceeding.")


def available():
    candidate()
    app = ENV["ASC_APP_ID"]
    check(re.fullmatch("[1-9][0-9]*", app), "Missing numeric app ID")
    token = subprocess.check_output(["xcrun", "swift", "scripts/ios_token.swift"], text=True).strip()

    def query(path):
        req = urllib.request.Request("https://api.appstoreconnect.apple.com/v1/" + path,
                                     headers={"Authorization": "Bearer " + token})
        with urllib.request.urlopen(req, timeout=30) as response:
            return json.load(response)

    check(query("apps/" + app)["data"]["attributes"]["bundleId"] == BUNDLE, "Wrong app record")
    params = urllib.parse.urlencode({"filter[app]": app, "filter[version]": ENV["BUILD_NUMBER"]})
    require_available(query("builds?" + params))


def entitlements(values, team):
    check(values["application-identifier"] == team + "." + BUNDLE and
          values["com.apple.developer.team-identifier"] == team and
          values.get("get-task-allow", False) is False, "Invalid distribution entitlements")


def profile(data, identity):
    team = candidate()["team"]
    entitlements(data["Entitlements"], team)
    check(data["TeamIdentifier"] == [team] and "ProvisionedDevices" not in data and
          not data.get("ProvisionsAllDevices"), "Not an App Store profile")
    check(data["ExpirationDate"] > dt.datetime.now(dt.timezone.utc).replace(tzinfo=None),
          "Expired profile")
    check(identity in [hashlib.sha1(cert).hexdigest().upper() for cert in data["DeveloperCertificates"]],
          "Profile does not match signing certificate")
    uuid = data["UUID"]
    check(re.fullmatch("[A-Fa-f0-9-]{36}", uuid), "Invalid profile UUID")
    return uuid


def options(tmp, identity):
    uuid = profile(plistlib.loads((tmp / "profile.plist").read_bytes()), identity)
    values = dict(method="app-store-connect", signingStyle="manual", teamID=ENV["IOS_TEAM_ID"],
                  provisioningProfiles={BUNDLE: uuid}, signingCertificate=identity,
                  manageAppVersionAndBuildNumber=False, destination="export")
    (tmp / "ExportOptions.plist").write_bytes(plistlib.dumps(values))
    print(uuid)


def verify_signer(leaf, identity):
    # security find-identity identifies the leaf by its SHA-1 fingerprint.
    check(hashlib.sha1(leaf).hexdigest().upper() == identity, "Unexpected signing identity")


def inspect(app, identity, directory=None):
    validate_resources(app)
    info = plistlib.loads((app / "Info.plist").read_bytes())
    expected = candidate()
    check(info["CFBundleIdentifier"] == BUNDLE and info["CFBundleVersion"] == expected["build"]
          and info["CFBundleShortVersionString"] == expected["version"]
          and info["FM1BuildConfiguration"] == "Release", "Wrong signed product")
    check(not list(app.rglob("GoogleService-Info.plist")), "Unexpected Firebase configuration")
    subprocess.run(["codesign", "--verify", "--deep", "--strict", app], check=True)
    with tempfile.TemporaryDirectory() as temp:
        subprocess.run(["codesign", "-d", "--extract-certificates", app.resolve()], cwd=temp, check=True)
        verify_signer((Path(temp) / "codesign0").read_bytes(), identity)
    signed = subprocess.check_output(["codesign", "-d", "--entitlements", ":-", app])
    entitlements(plistlib.loads(signed), expected["team"])
    raw = subprocess.check_output(["security", "cms", "-D", "-i", app / "embedded.mobileprovision"])
    embedded = plistlib.loads(raw)
    check(profile(embedded, identity) == ENV["PROFILE_UUID"], "Wrong embedded profile")
    if directory:
        expires = embedded["ExpirationDate"].replace(tzinfo=dt.timezone.utc).isoformat()
        manifest = dict(expected, expires=expires, sha256=digest(directory))
        (directory / "release.json").write_text(json.dumps(manifest, indent=2) + "\n")


if __name__ == "__main__":
    command, *args = sys.argv[1:]
    if command == "verify":
        verify(Path(args[0]))
    elif command == "available":
        available()
    elif command == "options":
        options(Path(args[0]), args[1])
    elif command == "inspect":
        inspect(Path(args[0]), args[1], Path(args[2]) if len(args) == 3 else None)
    else:
        sys.exit("Unknown release check")
