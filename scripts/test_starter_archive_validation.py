#!/usr/bin/env python3
"""Unit and policy tests for the starter archive validation workflow."""

from pathlib import Path
import stat
import struct
import subprocess
import tempfile
import unittest
import warnings
from unittest.mock import patch
from zipfile import ZipFile, ZipInfo

from validate_starter_archive import ArchiveValidationError, validate_archive

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW = ROOT / ".github" / "workflows" / "unpack-project.yml"
ANDROID_WORKFLOW = ROOT / ".github" / "workflows" / "android.yml"


class StarterArchiveValidationTest(unittest.TestCase):
    def create_archive(self, entries):
        temp_dir = tempfile.TemporaryDirectory()
        archive_path = Path(temp_dir.name) / "starter.zip"
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with ZipFile(archive_path, "w") as archive:
                for name, payload in entries:
                    if isinstance(payload, ZipInfo):
                        archive.writestr(payload, b"link target")
                    else:
                        archive.writestr(name, payload)
        self.addCleanup(temp_dir.cleanup)
        return archive_path

    def assert_rejected(self, entries):
        with self.assertRaises(ArchiveValidationError):
            validate_archive(self.create_archive(entries))

    def test_accepts_project_files_only_under_root(self):
        path = self.create_archive([("OrbitForge/", b""), ("OrbitForge/src/Main.kt", "class Main {}\n")])
        self.assertEqual((1, len("class Main {}\n")), validate_archive(path))

    def test_rejects_files_outside_project_root(self):
        self.assert_rejected([("README.md", "unexpected")])

    def test_rejects_traversal_backslash_and_control_character_paths(self):
        self.assert_rejected([("OrbitForge/../outside.txt", "x")])
        self.assert_rejected([("OrbitForge\\..\\outside.txt", "x")])
        self.assert_rejected([("OrbitForge/line\nbreak.txt", "x")])
        self.assert_rejected([("OrbitForge/control\x01.txt", "x")])

    def test_rejects_git_metadata_and_workflow_paths(self):
        self.assert_rejected([("OrbitForge/.git/config", "x")])
        self.assert_rejected([("OrbitForge/.github/workflows/new.yml", "x")])

    def test_rejects_sensitive_paths_but_accepts_example_env(self):
        for path in (
            "OrbitForge/.env",
            "OrbitForge/.env.local",
            "OrbitForge/local.properties",
            "OrbitForge/.ssh/id_rsa",
            "OrbitForge/.aws/credentials",
            "OrbitForge/keys/signing.p12",
        ):
            with self.subTest(path=path):
                self.assert_rejected([(path, "placeholder")])
        valid = self.create_archive([("OrbitForge/.env.example", "API_KEY=replace-me")])
        self.assertEqual((1, len("API_KEY=replace-me")), validate_archive(valid))

    def test_rejects_duplicate_and_case_colliding_entries(self):
        self.assert_rejected([
            ("OrbitForge/file.txt", "first"),
            ("OrbitForge/file.txt", "second"),
        ])
        self.assert_rejected([
            ("OrbitForge/Config.txt", "first"),
            ("OrbitForge/config.txt", "second"),
        ])

    def test_rejects_symlink_and_special_file_entries(self):
        link = ZipInfo("OrbitForge/link")
        link.create_system = 3
        link.external_attr = (stat.S_IFLNK | 0o777) << 16
        self.assert_rejected([("OrbitForge/", ""), (link.filename, link)])
        root_link = ZipInfo("OrbitForge/")
        root_link.create_system = 3
        root_link.external_attr = (stat.S_IFLNK | 0o777) << 16
        self.assert_rejected([(root_link.filename, root_link), ("OrbitForge/file.txt", "x")])
        fifo = ZipInfo("OrbitForge/fifo")
        fifo.create_system = 3
        fifo.external_attr = (stat.S_IFIFO | 0o600) << 16
        self.assert_rejected([("OrbitForge/", ""), (fifo.filename, fifo)])

    def test_rejects_missing_root_and_empty_project(self):
        self.assert_rejected([("OtherProject/file.txt", "x")])
        self.assert_rejected([("OrbitForge/", "")])

    def test_rejects_too_many_entries(self):
        entries = [("OrbitForge/", "")] + [(f"OrbitForge/f{i}.txt", "x") for i in range(10)]
        with patch("validate_starter_archive.MAX_ENTRIES", 5):
            self.assert_rejected(entries)

    def test_rejects_oversized_file_and_total_uncompressed_data(self):
        with patch("validate_starter_archive.MAX_FILE_BYTES", 3):
            self.assert_rejected([("OrbitForge/large.txt", "1234")])
        with patch("validate_starter_archive.MAX_TOTAL_UNCOMPRESSED_BYTES", 3):
            self.assert_rejected([("OrbitForge/a.txt", "12"), ("OrbitForge/b.txt", "34")])

    def test_rejects_corrupted_crc(self):
        path = self.create_archive([("OrbitForge/file.txt", "payload")])
        with ZipFile(path) as archive:
            info = archive.getinfo("OrbitForge/file.txt")
            offset = info.header_offset
            with path.open("r+b") as stream:
                stream.seek(offset + 26)
                name_len, extra_len = struct.unpack("<HH", stream.read(4))
                data_offset = offset + 30 + name_len + extra_len
                stream.seek(data_offset)
                byte = stream.read(1)
                stream.seek(data_offset)
                stream.write(bytes([byte[0] ^ 0xFF]))
        with self.assertRaises(ArchiveValidationError):
            validate_archive(path)

    def test_rejects_compressed_archive_over_limit(self):
        path = self.create_archive([("OrbitForge/file.txt", "x")])
        with patch("validate_starter_archive.MAX_ARCHIVE_BYTES", 1):
            with self.assertRaises(ArchiveValidationError):
                validate_archive(path)


class UnpackWorkflowPolicyTest(unittest.TestCase):
    def test_push_trigger_is_archive_only_and_workflow_is_not_staged(self):
        workflow = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("OrbitForge-starter.zip", workflow)
        self.assertNotIn(".github/workflows/unpack-project.yml", workflow)
        self.assertIn("actions/checkout@v7", workflow)
        self.assertIn("git add -A -- . ':!.github/**'", workflow)
        self.assertLess(workflow.index("Validate starter archive"), workflow.index("Unpack project files"))

    def test_android_ci_lints_workflows_and_runs_policy_tests(self):
        workflow = ANDROID_WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("docker://rhysd/actionlint:1.7.12", workflow)
        self.assertIn("python3 scripts/test_starter_archive_validation.py", workflow)

    def test_git_pathspec_excludes_workflows_but_stages_project_files(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            root = Path(temp_dir)
            subprocess.run(["git", "init", "-q"], cwd=root, check=True)
            (root / "source.txt").write_text("source", encoding="utf-8")
            workflow_dir = root / ".github" / "workflows"
            workflow_dir.mkdir(parents=True)
            (workflow_dir / "unpack-project.yml").write_text("workflow", encoding="utf-8")
            subprocess.run(["git", "add", "-A", "--", ".", ":!.github/**"], cwd=root, check=True)
            staged = subprocess.run(
                ["git", "ls-files"], cwd=root, check=True, capture_output=True, text=True
            ).stdout.splitlines()
            self.assertIn("source.txt", staged)
            self.assertNotIn(".github/workflows/unpack-project.yml", staged)


if __name__ == "__main__":
    unittest.main()
