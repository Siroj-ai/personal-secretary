#!/usr/bin/env python3
"""Small, testable helpers used by the Android release workflow."""

from __future__ import annotations

import base64
import binascii
import os
import re
import secrets
import subprocess
import sys
from pathlib import Path
from typing import Callable, Mapping


VERSION_RE = re.compile(r"[0-9]+\.[0-9]+\.[0-9]+\Z")
OUTPUT_NAME_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_]*\Z")
REQUIRED_SIGNING_SECRETS = (
    "ANDROID_KEYSTORE_BASE64",
    "ANDROID_KEYSTORE_PASSWORD",
    "ANDROID_KEY_ALIAS",
    "ANDROID_KEY_PASSWORD",
)


def resolve_release_version(event_name: str, ref_name: str, input_version: str) -> tuple[str, str]:
    if event_name == "workflow_dispatch":
        version = input_version
    else:
        if not ref_name.startswith("v"):
            raise ValueError("Tag-triggered releases must use vMAJOR.MINOR.PATCH.")
        version = ref_name[1:]

    if not VERSION_RE.fullmatch(version):
        raise ValueError("Release version must match MAJOR.MINOR.PATCH using digits only.")

    return version, f"v{version}"


def require_signing_secrets(environment: Mapping[str, str]) -> None:
    missing = [name for name in REQUIRED_SIGNING_SECRETS if not environment.get(name, "").strip()]
    if missing:
        names = ", ".join(missing)
        raise ValueError(f"Missing required release secret(s): {names}.")


def append_multiline_output(
    output_path: str | Path,
    name: str,
    value: str,
    token_factory: Callable[[int], str] = secrets.token_hex,
) -> str:
    if not OUTPUT_NAME_RE.fullmatch(name):
        raise ValueError("Invalid GitHub Actions output name.")

    value_lines = value.splitlines()
    while True:
        delimiter = f"EOF_{token_factory(16)}"
        if delimiter not in value_lines:
            break

    with Path(output_path).open("a", encoding="utf-8", newline="") as output:
        output.write(f"{name}<<{delimiter}\n")
        output.write(value)
        if not value.endswith("\n"):
            output.write("\n")
        output.write(f"{delimiter}\n")
    return delimiter


def write_single_line_output(output_path: str | Path, name: str, value: str) -> None:
    if not OUTPUT_NAME_RE.fullmatch(name) or "\n" in value or "\r" in value:
        raise ValueError("Invalid single-line GitHub Actions output.")
    with Path(output_path).open("a", encoding="utf-8", newline="") as output:
        output.write(f"{name}={value}\n")


def decode_keystore(encoded_value: str, destination: str | Path) -> None:
    compact = "".join(encoded_value.split())
    if not compact:
        raise ValueError("ANDROID_KEYSTORE_BASE64 is empty.")
    try:
        decoded = base64.b64decode(compact, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ValueError("ANDROID_KEYSTORE_BASE64 is invalid.") from exc
    if not decoded:
        raise ValueError("ANDROID_KEYSTORE_BASE64 decoded to an empty file.")

    path = Path(destination)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(decoded)
    if os.name == "posix":
        os.chmod(path, 0o600)


def cleanup_keystore(path: str | Path) -> None:
    Path(path).unlink(missing_ok=True)


def _resolve_outputs(environment: Mapping[str, str]) -> None:
    version, tag = resolve_release_version(
        environment.get("RELEASE_EVENT_NAME", ""),
        environment.get("RELEASE_REF_NAME", ""),
        environment.get("RELEASE_INPUT_VERSION", ""),
    )
    notes = environment.get("RELEASE_INPUT_NOTES", "")
    if not notes.strip():
        completed = subprocess.run(
            ["git", "log", "-1", "--pretty=%B"],
            check=True,
            capture_output=True,
            text=True,
        )
        notes = completed.stdout.rstrip("\r\n")

    output_path = environment["GITHUB_OUTPUT"]
    write_single_line_output(output_path, "version", version)
    write_single_line_output(output_path, "tag", tag)
    append_multiline_output(output_path, "notes", notes)


def main(arguments: list[str] | None = None) -> int:
    arguments = sys.argv[1:] if arguments is None else arguments
    if len(arguments) != 1:
        print("Usage: release_workflow.py {resolve|validate-signing|decode-keystore|cleanup-keystore}", file=sys.stderr)
        return 2

    action = arguments[0]
    try:
        if action == "resolve":
            _resolve_outputs(os.environ)
        elif action == "validate-signing":
            require_signing_secrets(os.environ)
        elif action == "decode-keystore":
            require_signing_secrets(os.environ)
            decode_keystore(os.environ["ANDROID_KEYSTORE_BASE64"], os.environ["RELEASE_KEYSTORE_PATH"])
        elif action == "cleanup-keystore":
            cleanup_keystore(os.environ["RELEASE_KEYSTORE_PATH"])
        else:
            print("Unknown release workflow action.", file=sys.stderr)
            return 2
    except (KeyError, OSError, subprocess.SubprocessError, ValueError) as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
