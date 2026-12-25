#!/usr/bin/env python3
"""Check a signed universal release APK, then stage its offline-signed update assets."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile, BadZipFile

PACKAGE = "org.stanatny.libretvtv"
CERT_SHA256 = "8ba89ede2fb7e3195545fd817eac849b8b65361bdb1e320280c37452a23baea9"
VERIFIER = (Path(__file__).resolve().parents[1] /
            "app/src/main/java/org/stanatny/libretvtv/UpdateManifest.java")
VERSION = re.compile(r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}(?:-alpha\.[1-9][0-9]*)?")
MAX_APK = 128 * 1024 * 1024


def require(condition, message):
    if not condition:
        raise ValueError(message)


def capture(*command, data=None):
    return subprocess.run(command, input=data, stdout=subprocess.PIPE, check=True).stdout


def inspect(apk, tools, expected):
    certs = capture(tools / "apksigner", "verify", "--verbose", "--print-certs", apk).decode()
    fingerprints = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]+)$",
                              certs, re.MULTILINE)
    require([s.lower() for s in fingerprints] == [CERT_SHA256], "Unexpected APK signer")
    for scheme in ("v1", "v2"):
        require(re.search(rf"^Verified using {scheme} scheme \([^)]+\): true$", certs, re.MULTILINE),
                f"Missing APK signature scheme {scheme}")
    badging = capture(tools / "aapt", "dump", "badging", apk).decode()
    package = re.search(r"^package: (.*)$", badging, re.MULTILINE)
    sdk = re.search(r"^sdkVersion:'([0-9]+)'$", badging, re.MULTILINE)
    require(package and sdk, "Missing package metadata")
    attributes = dict(re.findall(r"(\w+)='([^']*)'", package[1]))
    require(attributes.get("name") == PACKAGE and "split" not in attributes, "Wrong application or split APK")
    require(not re.search(r"^(?:native-code|application-debuggable):?", badging, re.MULTILINE),
            "Expected a non-debuggable universal APK without native libraries")
    with ZipFile(apk) as archive:
        require(not any(n.startswith("lib/") for n in archive.namelist()), "Native APK not supported")
    version = attributes.get("versionName", "")
    require(len(version) <= 96 and VERSION.fullmatch(version), "Invalid stable or Alpha version")
    require(expected is None or expected == version, "Unexpected APK version")
    code = int(attributes.get("versionCode", "0"))
    minimum = int(sdk[1])
    require(0 < code <= 2147483647 and 21 <= minimum <= 2147483647, "Unsupported versionCode or minSdk")
    digest = hashlib.sha256()
    with apk.open("rb") as stream:
        for chunk in iter(lambda: stream.read(65536), b""):
            digest.update(chunk)
    return {
        "packageName": PACKAGE, "version": version, "versionCode": code, "minSdk": minimum,
        "abi": "universal", "fileName": f"LibreTV-TV-{version}.apk",
        "size": apk.stat().st_size, "sha256": digest.hexdigest(),
    }


def prepare(args, tools):
    require(args.apk.is_file() and 0 < args.apk.stat().st_size <= MAX_APK, "Missing or oversized APK")
    require(args.key.is_file(), "Missing manifest signing key")
    require(not os.path.lexists(args.out), "Choose a new output directory")
    pin = re.search(r'PUBLIC_KEY_HEX\s*=\s*"([0-9a-f]+)"', VERIFIER.read_text(encoding="utf-8"))
    require(pin, "Cannot find the pinned update key in UpdateManifest.java")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=".prepare-", dir=args.out.parent) as stage:
        # Take a private snapshot so verification, hashing and the final copy cover the same bytes.
        apk = Path(stage) / "release.apk"
        shutil.copyfile(args.apk, apk)
        require(0 < apk.stat().st_size <= MAX_APK, "Invalid staged APK size")
        details = inspect(apk, tools, args.version)
        apk = apk.rename(Path(stage) / details["fileName"])
        manifest = apk.with_suffix(".json")
        signature = manifest.with_suffix(".json.sig")
        manifest.write_bytes((json.dumps(details, sort_keys=True, separators=(",", ":")) + "\n").encode())
        public = Path(stage) / "public.pem"
        public.write_bytes(capture("openssl", "pkey", "-pubin", "-inform", "DER", "-pubout",
                                   data=bytes.fromhex(pin[1])))
        capture("openssl", "dgst", "-sha256", "-sign", args.key, "-out", signature, manifest)
        # Verify with the client trust anchor, not a public key derived from the supplied private key.
        capture("openssl", "dgst", "-sha256", "-verify", public, "-signature", signature, manifest)
        args.out.mkdir(mode=0o700)
        created = []
        try:
            for source in (apk, manifest, signature):
                target = args.out / source.name
                os.link(source, target)
                created.append(target)
        except OSError:
            for path in created:
                path.unlink()
            args.out.rmdir()
            raise
    print(f"Checked v{details['version']} (versionCode {details['versionCode']})")
    print(f"SHA-256 {details['sha256']}")
    for path in created:
        print(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True, help="Signed universal APK")
    parser.add_argument("--key", type=Path, required=True, help="Independent P-256 PEM signing key")
    parser.add_argument("--out", type=Path, required=True, help="New directory for all three assets")
    parser.add_argument("--version", help="Check versionName against this version without the v prefix")
    parser.add_argument("--build-tools", type=Path, help="SDK build-tools directory containing aapt and apksigner")
    args = parser.parse_args()
    tools = args.build_tools
    if not tools:
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        if not sdk:
            parser.error("Set ANDROID_HOME or pass --build-tools")
        tools = Path(sdk) / "build-tools" / "35.0.0"
    try:
        prepare(args, tools)
    except subprocess.CalledProcessError as error:
        sys.exit(f"Verification failed in {Path(error.cmd[0]).name}. No assets produced.")
    except (OSError, ValueError, BadZipFile) as error:
        sys.exit(f"Could not prepare update: {error}")


if __name__ == "__main__":
    main()
