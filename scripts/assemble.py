#!/usr/bin/env python3
"""Fetch an exact upstream commit, apply reviewed patches, then add owned files."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def git(directory: Path, *args: str) -> str:
    result = subprocess.run(
        ["git", "-C", str(directory), *args],
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, encoding="utf-8",
    )
    if result.returncode:
        raise RuntimeError(f"git {args[0]} failed:\n{result.stdout}{result.stderr}")
    return result.stdout.strip()


def read_lock(root: Path) -> dict:
    lock = json.loads((root / "upstream.lock.json").read_text(encoding="utf-8"))
    if lock.get("schema") != 1:
        raise ValueError("Unsupported upstream lock schema")
    if not re.fullmatch(r"[A-Za-z0-9-]+/[A-Za-z0-9_.-]+", lock.get("repository", "")):
        raise ValueError("Upstream must be a GitHub owner/repository")
    for key in ("commit", "tree"):
        if not re.fullmatch(r"[0-9a-f]{40}", lock.get(key, "")):
            raise ValueError(f"Upstream {key} must be a full SHA")
    return lock


def safe_path(value: str) -> PurePosixPath:
    path = PurePosixPath(value)
    if (not value or "\\" in value or ":" in value or path.is_absolute()
            or any(part in (".", "..", ".git") for part in value.split("/"))):
        raise ValueError(f"Unsafe relative path: {value}")
    return path


def patch_series(root: Path) -> list[Path]:
    folder = (root / "patches").resolve()
    paths = []
    for line in (folder / "series").read_text(encoding="utf-8").splitlines():
        name = line.strip()
        if not name or name.startswith("#"):
            continue
        path = folder / safe_path(name)
        if path.is_symlink() or not path.is_file() or not path.resolve().is_relative_to(folder):
            raise ValueError(f"Invalid patch: {name}")
        if path in paths:
            raise ValueError(f"Duplicate patch: {name}")
        paths.append(path)
    if not paths:
        raise ValueError("Patch series cannot be empty")
    return paths


def overlay_files(root: Path) -> list[tuple[Path, PurePosixPath]]:
    folder = root / "overlay"
    paths = []
    for path in sorted(folder.rglob("*")):
        if path.is_symlink():
            raise ValueError(f"Overlay symlinks are forbidden: {path}")
        if not path.is_file():
            continue
        relative = safe_path(path.relative_to(folder).as_posix())
        if relative.parts[:2] == (".github", "workflows"):
            raise ValueError("Overlay cannot install upstream workflows")
        paths.append((path, relative))
    return paths


def digest(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def assemble(root: Path, output: Path, source: Path | None = None) -> dict:
    root, output = root.resolve(), output.resolve()
    lock = read_lock(root)
    patches, owned = patch_series(root), overlay_files(root)
    if output.exists():
        raise ValueError(f"Output already exists; choose a fresh directory: {output}")
    if output == root or root.is_relative_to(output):
        raise ValueError("Output cannot contain the recipe repository")
    output.parent.mkdir(parents=True, exist_ok=True)
    if source is None:
        output.mkdir()
        git(output, "init", "--quiet")
        git(output, "remote", "add", "origin", f"https://github.com/{lock['repository']}.git")
        git(output, "-c", "core.hooksPath=", "fetch", "--depth=1", "--no-tags", "origin", lock["commit"])
    else:
        subprocess.run(
            ["git", "clone", "--quiet", "--no-hardlinks", "--no-checkout", str(source.resolve()), str(output)],
            check=True,
        )
    git(output, "config", "core.autocrlf", "false")
    git(output, "config", "core.hooksPath", ".git/disabled-hooks")
    git(output, "checkout", "--quiet", "--detach", lock["commit"])
    if git(output, "rev-parse", "HEAD") != lock["commit"]:
        raise ValueError("Upstream commit mismatch")
    if git(output, "rev-parse", "HEAD^{tree}") != lock["tree"]:
        raise ValueError("Upstream tree mismatch")
    if git(output, "status", "--porcelain"):
        raise ValueError("Upstream checkout is not clean")
    for patch in patches:
        git(output, "apply", "--check", "--index", str(patch))
        git(output, "apply", "--index", str(patch))
    for path, relative in owned:
        destination = output / relative
        if destination.exists() or destination.is_symlink():
            raise ValueError(f"Overlay would overwrite upstream; use a patch: {relative}")
        if any(parent.is_symlink() for parent in destination.parents if parent != output):
            raise ValueError(f"Overlay parent is a symlink: {relative}")
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, destination)
        git(output, "add", "--force", "--", relative.as_posix())
    git(output, "diff", "--cached", "--check")
    provenance = {
        "upstream": lock,
        "recipe_commit": git(root, "rev-parse", "HEAD"),
        "patches": {p.relative_to(root).as_posix(): digest(p) for p in patches},
        "overlay": {relative.as_posix(): digest(path) for path, relative in owned},
        "assembled_tree": git(output, "write-tree"),
    }
    (output / "eta-provenance.json").write_text(json.dumps(provenance, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(provenance, indent=2))
    return provenance


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "build/source")
    parser.add_argument("--source", type=Path, help="Existing local Git repository for offline verification")
    args = parser.parse_args()
    assemble(ROOT, args.output, args.source)


if __name__ == "__main__":
    main()
