#!/usr/bin/env python3
"""Validate OrbitForge starter ZIP contents before the CI workflow extracts it."""

from pathlib import Path
import argparse
import stat
import sys
from zipfile import BadZipFile, ZipFile

ROOT_DIR = "OrbitForge"
MAX_ARCHIVE_BYTES = 50 * 1024 * 1024
MAX_TOTAL_UNCOMPRESSED_BYTES = 100 * 1024 * 1024
MAX_FILE_BYTES = 25 * 1024 * 1024
MAX_ENTRIES = 5_000
SENSITIVE_DIRECTORIES = {".ssh", ".aws", ".azure", ".gcloud", ".kube"}
SENSITIVE_NAMES = {
    "local.properties", "secrets.properties", "credentials.json", "google-credentials.json",
    "service-account.json", ".netrc", ".npmrc", ".pypirc", ".git-credentials",
    "id_rsa", "id_ed25519", "id_ecdsa", "id_dsa",
}
SAFE_ENV_EXAMPLES = {".env.example", ".env.sample", ".env.template"}
SENSITIVE_SUFFIXES = {
    ".jks", ".keystore", ".p12", ".pfx", ".pem", ".key",
    ".tfstate", ".tfstate.backup", ".tfvars", ".tfvars.json",
}


class ArchiveValidationError(ValueError):
    """Raised when the starter archive violates the extraction policy."""


def validate_archive(archive_path: Path) -> tuple[int, int]:
    """Return (file_count, uncompressed_bytes) or reject the archive."""
    archive_path = Path(archive_path)
    if not archive_path.is_file():
        raise ArchiveValidationError("archive file is missing")
    if archive_path.stat().st_size > MAX_ARCHIVE_BYTES:
        raise ArchiveValidationError("compressed archive exceeds 50 MiB")

    try:
        with ZipFile(archive_path) as archive:
            entries = archive.infolist()
            if not entries:
                raise ArchiveValidationError("archive is empty")
            if len(entries) > MAX_ENTRIES:
                raise ArchiveValidationError("archive contains too many entries")

            file_count = 0
            total_bytes = 0
            root_seen = False
            seen_paths = set()
            for entry in entries:
                name = entry.filename
                if not name or "\x00" in name or "\\" in name or any(
                    ord(char) < 0x20 or ord(char) == 0x7F for char in name
                ):
                    raise ArchiveValidationError("entry name is invalid")
                mode = (entry.external_attr >> 16) & 0xFFFF
                kind = stat.S_IFMT(mode)
                if kind == stat.S_IFLNK:
                    raise ArchiveValidationError("symbolic links are not allowed")
                if kind not in (0, stat.S_IFREG, stat.S_IFDIR):
                    raise ArchiveValidationError("special file entries are not allowed")
                if entry.is_dir() and kind not in (0, stat.S_IFDIR):
                    raise ArchiveValidationError("directory entry has an incompatible file type")
                if not entry.is_dir() and kind not in (0, stat.S_IFREG):
                    raise ArchiveValidationError("file entry has an incompatible file type")

                normalized = name[:-1] if entry.is_dir() and name.endswith("/") else name
                normalized_key = normalized.casefold()
                if normalized_key in seen_paths:
                    raise ArchiveValidationError("archive contains duplicate or case-colliding paths")
                seen_paths.add(normalized_key)
                if normalized == ROOT_DIR:
                    if not entry.is_dir() or entry.file_size != 0:
                        raise ArchiveValidationError("project root entry must be an empty directory")
                    root_seen = True
                    continue

                parts = normalized.split("/")
                if any(part in ("", ".", "..") for part in parts):
                    raise ArchiveValidationError("entry path contains an unsafe component")
                if parts[0] != ROOT_DIR:
                    raise ArchiveValidationError("all entries must be inside OrbitForge/")
                root_seen = True
                lower_parts = [part.lower() for part in parts[1:]
                ]
                if any(part in {".git", ".github"} for part in lower_parts):
                    raise ArchiveValidationError("Git metadata and GitHub workflow paths are not allowed")
                if any(part in SENSITIVE_DIRECTORIES for part in lower_parts):
                    raise ArchiveValidationError("credential directories are not allowed")
                if any(part.startswith(".env") and part not in SAFE_ENV_EXAMPLES for part in lower_parts):
                    raise ArchiveValidationError("environment secret files are not allowed")
                if any(":" in part for part in parts):
                    raise ArchiveValidationError("entry path contains a drive or alternate-stream separator")
                leaf = lower_parts[-1]
                if leaf in SENSITIVE_NAMES or leaf.endswith(tuple(SENSITIVE_SUFFIXES)):
                    raise ArchiveValidationError("credential or private-key files are not allowed")
                if (leaf.startswith("service-account") and leaf.endswith(".json")) or (
                    leaf.startswith("firebase-adminsdk") and leaf.endswith(".json")
                ):
                    raise ArchiveValidationError("service-account files are not allowed")
                if leaf == "config.json" and len(lower_parts) > 1 and lower_parts[-2] == ".docker":
                    raise ArchiveValidationError("Docker credential files are not allowed")

                if entry.is_dir():
                    if entry.file_size != 0:
                        raise ArchiveValidationError("directory entries must not contain data")
                    continue

                file_count += 1
                if entry.file_size > MAX_FILE_BYTES:
                    raise ArchiveValidationError("a file exceeds 25 MiB")
                total_bytes += entry.file_size
                if total_bytes > MAX_TOTAL_UNCOMPRESSED_BYTES:
                    raise ArchiveValidationError("archive exceeds 100 MiB uncompressed")

            if not root_seen or file_count == 0:
                raise ArchiveValidationError("archive must contain files under OrbitForge/")
            if archive.testzip() is not None:
                raise ArchiveValidationError("archive CRC check failed")
            return file_count, total_bytes
    except ArchiveValidationError:
        raise
    except (BadZipFile, OSError, RuntimeError) as error:
        raise ArchiveValidationError("archive is unreadable or corrupt") from error


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", nargs="?", default="OrbitForge-starter.zip")
    args = parser.parse_args()
    try:
        files, total_bytes = validate_archive(Path(args.archive))
    except ArchiveValidationError as error:
        print(f"Starter archive rejected: {error}", file=sys.stderr)
        return 1
    print(f"Starter archive valid: {files} files, {total_bytes} bytes uncompressed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
