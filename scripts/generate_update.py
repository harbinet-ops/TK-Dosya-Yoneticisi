#!/usr/bin/env python3
"""Create the update manifest from the final, signed APKs only."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--version", required=True)
parser.add_argument("--build", required=True, type=int)
parser.add_argument("--directory", type=Path, default=Path("."))
parser.add_argument("--apksigner", required=True, type=Path,
                    help="Path to Android apksigner or apksigner.jar")
args = parser.parse_args()
if not re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,3}", args.version) or args.build < 1:
    parser.error("Invalid version or build")

signer = (["java", "-jar", str(args.apksigner.resolve())]
          if args.apksigner.suffix == ".jar" else [str(args.apksigner.resolve())])
manifest = {
    "schemaVersion": 1,
    "packageName": "com.tk.dosyoneticisi",
    "versionName": args.version,
    "versionCode": args.build,
    "tag": "v" + args.version,
    "apks": {},
}
certs = set()
for key, variant in [("arm64", "ARM64"), ("universal", "Universal")]:
    name = f"TK-Dosya-Yoneticisi-{args.version}-Build-{args.build}-{variant}.apk"
    path = args.directory / name
    verification = subprocess.run(signer + ["verify", "--print-certs", str(path)],
                                  check=True, capture_output=True, text=True)
    digests = {d.lower() for d in re.findall(
        r"certificate SHA-256 digest:\s*([0-9a-fA-F]{64})(?:\s|$)", verification.stdout)}
    if len(digests) != 1:
        raise ValueError(f"Expected one verified signing certificate for {name}")
    certs.update(digests)
    sha = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            sha.update(block)
    manifest["apks"][key] = {
        "fileName": name,
        "sizeBytes": path.stat().st_size,
        "sha256": sha.hexdigest(),
        "downloadUrl": ("https://github.com/harbinet-ops/TK-Dosya-Yoneticisi/"
                        f"releases/download/v{args.version}/{name}"),
    }
if len(certs) != 1:
    raise ValueError("The two APK variants must use the same signing certificate.")
manifest["signingCertificateSha256"] = next(iter(certs))
output = args.directory / "update.json"
output.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
print(f"Manifest created: {output}; signing certificate SHA-256: {next(iter(certs))}")
