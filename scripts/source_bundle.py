#!/usr/bin/env python3
"""Archive the assembled source and exact recipe alongside release binaries."""
import argparse
from pathlib import Path
import subprocess
import tarfile

from assemble import ROOT, safe_path


def add_tracked(archive: tarfile.TarFile, folder: Path, prefix: str) -> None:
    names = subprocess.check_output(["git", "-C", str(folder), "ls-files", "-z"]).decode("utf-8").split("\0")
    for name in names:
        if name:
            safe_path(name)
            archive.add(folder / name, arcname=f"{prefix}/{name}", recursive=False)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=ROOT / "build/source")
    parser.add_argument("--output", type=Path, default=ROOT / "dist/Eta-corresponding-source.tar.gz")
    args = parser.parse_args()
    provenance = args.source / "eta-provenance.json"
    if not provenance.is_file():
        parser.error("Assemble the pinned source first")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with tarfile.open(args.output, "w:gz") as archive:
        add_tracked(archive, args.source, "source")
        add_tracked(archive, ROOT, "recipe")
        archive.add(provenance, arcname="source/eta-provenance.json")
    print(args.output)


if __name__ == "__main__":
    main()
