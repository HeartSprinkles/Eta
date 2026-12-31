from pathlib import Path
import contextlib
import io
import json
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from assemble import assemble, git, overlay_files, patch_series, read_lock, safe_path


def initialize(path):
    path.mkdir()
    git(path, "init", "--quiet")
    git(path, "config", "core.autocrlf", "false")
    git(path, "config", "user.name", "Test")
    git(path, "config", "user.email", "test@example.invalid")
    git(path, "config", "commit.gpgsign", "false")


class AssemblyTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.base = Path(self.temp.name)
        self.upstream = self.base / "upstream"
        self.recipe = self.base / "recipe"
        self.output = self.base / "output"
        initialize(self.upstream)
        initialize(self.recipe)
        (self.upstream / "existing.txt").write_text("upstream\n", encoding="utf-8", newline="\n")
        git(self.upstream, "add", ".")
        git(self.upstream, "commit", "--quiet", "-m", "Upstream")
        self.commit = git(self.upstream, "rev-parse", "HEAD")
        self.tree = git(self.upstream, "rev-parse", "HEAD^{tree}")
        self.lock = {"schema": 1, "repository": "example/upstream", "commit": self.commit, "tree": self.tree}
        self.write_lock()
        (self.upstream / "existing.txt").write_text("custom\n", encoding="utf-8", newline="\n")
        patch = subprocess.check_output(["git", "-C", str(self.upstream), "diff", "--binary", "--full-index"])
        (self.recipe / "patches").mkdir()
        (self.recipe / "patches/change.patch").write_bytes(patch)
        (self.recipe / "patches/series").write_text("change.patch\n", encoding="utf-8")
        (self.recipe / "overlay").mkdir()
        (self.recipe / "overlay/owned.txt").write_text("owned\n", encoding="utf-8", newline="\n")
        git(self.recipe, "add", ".")
        git(self.recipe, "commit", "--quiet", "-m", "Recipe")

    def write_lock(self):
        (self.recipe / "upstream.lock.json").write_text(json.dumps(self.lock), encoding="utf-8")

    def run_assembly(self):
        with contextlib.redirect_stdout(io.StringIO()):
            return assemble(self.recipe, self.output, self.upstream)

    def test_assembles_exact_commit_even_when_source_has_uncommitted_changes(self):
        result = self.run_assembly()
        self.assertEqual((self.output / "existing.txt").read_text(), "custom\n")
        self.assertEqual((self.output / "owned.txt").read_text(), "owned\n")
        self.assertEqual(result["upstream"]["commit"], self.commit)
        self.assertEqual(result["assembled_tree"], git(self.output, "write-tree"))
        self.assertEqual(git(self.output, "rev-parse", "HEAD"), self.commit)

    def test_refuses_to_replace_existing_output(self):
        self.output.mkdir()
        marker = self.output / "keep.txt"
        marker.write_text("keep")
        with self.assertRaisesRegex(ValueError, "already exists"):
            self.run_assembly()
        self.assertEqual(marker.read_text(), "keep")

    def test_rejects_mismatched_upstream_tree(self):
        self.lock["tree"] = "0" * 40
        self.write_lock()
        with self.assertRaisesRegex(ValueError, "tree mismatch"):
            self.run_assembly()

    def test_patch_conflict_stops_without_adding_overlay(self):
        patch = self.recipe / "patches/change.patch"
        patch.write_bytes(patch.read_bytes().replace(b"-upstream", b"-wrong-context"))
        with self.assertRaisesRegex(RuntimeError, "apply failed"):
            self.run_assembly()
        self.assertFalse((self.output / "owned.txt").exists())

    def test_overlay_cannot_silently_replace_existing_upstream_file(self):
        (self.recipe / "overlay/existing.txt").write_text("unreviewed")
        with self.assertRaisesRegex(ValueError, "overwrite upstream"):
            self.run_assembly()

    def test_rejects_unpinned_or_invalid_upstream(self):
        for key, value in (("commit", "main"), ("tree", "short"), ("repository", "../elsewhere")):
            with self.subTest(key=key):
                original = self.lock[key]
                self.lock[key] = value
                self.write_lock()
                with self.assertRaises(ValueError):
                    read_lock(self.recipe)
                self.lock[key] = original

    def test_rejects_path_traversal(self):
        for path in ("../secret", "/absolute", "C:/absolute", "a/../b", ".git/config", "a\\b", "a//../b"):
            with self.subTest(path=path), self.assertRaises(ValueError):
                safe_path(path)

    def test_rejects_duplicate_or_escaping_patches(self):
        for series in ("change.patch\nchange.patch\n", "../upstream.lock.json\n"):
            (self.recipe / "patches/series").write_text(series)
            with self.assertRaises(ValueError):
                patch_series(self.recipe)

    def test_overlay_cannot_install_workflows(self):
        path = self.recipe / "overlay/.github/workflows/build.yml"
        path.parent.mkdir(parents=True)
        path.write_text("name: injected")
        with self.assertRaisesRegex(ValueError, "workflows"):
            overlay_files(self.recipe)


if __name__ == "__main__":
    unittest.main()
