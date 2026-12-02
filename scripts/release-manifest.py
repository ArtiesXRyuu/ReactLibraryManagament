"""Validate version metadata and checksum a private candidate or approved artifact set."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parent.parent


def verify_version(version):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:-rc\.[0-9]+)?", version):
        raise SystemExit("Use version X.Y.Z or X.Y.Z-rc.N.")
    pom = ET.parse(ROOT / "LibraryEnd/springboot_library/pom.xml").getroot()
    package = json.loads((ROOT / "frontend_1/package.json").read_text())
    lock = json.loads((ROOT / "frontend_1/package-lock.json").read_text())
    versions = [pom.findtext("{*}version"), package["version"], lock["version"], lock["packages"][""]["version"]]
    if any(value != version for value in versions):
        raise SystemExit("Maven and frontend versions must match the candidate version.")


def digest(path):
    with path.open("rb") as content:
        return hashlib.file_digest(content, "sha256").hexdigest()


def image_metadata(tag):
    names = [f"library-{service}:{tag}" for service in ("backend", "frontend", "mysql")]
    images = json.loads(subprocess.check_output(["docker", "image", "inspect", *names], text=True))
    return [
        {
            "reference": name,
            "image_id": image["Id"],
            "repo_digests": image.get("RepoDigests") or [],
            "os": image["Os"],
            "architecture": image["Architecture"],
            "size_bytes": image["Size"],
        }
        for name, image in zip(names, images, strict=True)
    ]


def write_manifest(args):
    directory = args.artifacts.resolve(strict=True)
    files = []
    for path in sorted(directory.rglob("*")):
        if path.is_symlink():
            raise SystemExit("Artifact directories must not contain symlinks.")
        relative = path.relative_to(directory).as_posix()
        if path.is_file() and relative not in {"release-manifest.json", "SHA256SUMS"}:
            if "\n" in relative or "\r" in relative or "\\" in relative:
                raise SystemExit("Artifact filenames must be suitable for SHA256SUMS.")
            files.append({"path": relative, "size_bytes": path.stat().st_size, "sha256": digest(path)})
    if not files:
        raise SystemExit("The artifact directory is empty.")
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    manifest = {
        "version": args.version,
        "purpose": args.purpose,
        "source_commit": revision,
        "images": image_metadata(args.image_tag or args.version),
        "files": files,
    }
    output = directory / "release-manifest.json"
    output.write_text(json.dumps(manifest, indent=2) + "\n")
    checksums = [f"{item['sha256']}  {item['path']}" for item in files]
    checksums.append(f"{digest(output)}  {output.name}")
    (directory / "SHA256SUMS").write_text("\n".join(checksums) + "\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version")
    parser.add_argument("--artifacts", type=Path)
    parser.add_argument("--image-tag")
    parser.add_argument("--purpose", choices=("local-verification", "release-artifact"), default="local-verification")
    args = parser.parse_args()
    verify_version(args.version)
    if args.artifacts:
        write_manifest(args)


if __name__ == "__main__":
    main()
