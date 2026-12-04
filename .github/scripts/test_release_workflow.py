import base64
import os
import stat
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from release_workflow import (  # noqa: E402
    REQUIRED_SIGNING_SECRETS,
    append_multiline_output,
    cleanup_keystore,
    decode_keystore,
    require_signing_secrets,
    resolve_release_version,
)


ROOT = Path(__file__).resolve().parents[2]


class ReleaseWorkflowHelperTests(unittest.TestCase):
    def test_resolves_dispatch_and_tag_versions_and_rejects_injection(self):
        self.assertEqual(("1.8.4", "v1.8.4"), resolve_release_version("workflow_dispatch", "", "1.8.4"))
        self.assertEqual(("1.8.4", "v1.8.4"), resolve_release_version("push", "v1.8.4", ""))

        invalid_versions = (
            "v1.8.4",
            "1.8.4-rc1",
            "1.8.4\n$(touch /tmp/pwned)",
            '1.8.4"; touch /tmp/pwned; #',
            "1.8",
            "1.8.4/../../other",
        )
        for version in invalid_versions:
            with self.subTest(version=version), self.assertRaises(ValueError):
                resolve_release_version("workflow_dispatch", "", version)

        for tag in ("1.8.4", "v1.8.4\n$(id)", "v1.8"):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                resolve_release_version("push", tag, "")

    def test_each_required_signing_secret_is_validated_without_printing_values(self):
        complete = {name: f"test-{name}" for name in REQUIRED_SIGNING_SECRETS}
        require_signing_secrets(complete)

        for missing_name in REQUIRED_SIGNING_SECRETS:
            environment = complete.copy()
            environment[missing_name] = "  "
            with self.subTest(missing=missing_name), self.assertRaisesRegex(ValueError, missing_name):
                require_signing_secrets(environment)

    def test_multiline_notes_are_written_as_data_with_a_collision_safe_delimiter(self):
        notes = "First line\nEOF_collision\nEOF\n$(touch /tmp/pwned)\n`whoami`\nA \"quoted\" note"
        tokens = iter(("collision", "safe-token"))
        with tempfile.TemporaryDirectory() as temp_dir:
            output_path = Path(temp_dir) / "github-output.txt"
            delimiter = append_multiline_output(output_path, "notes", notes, lambda _: next(tokens))
            lines = output_path.read_text(encoding="utf-8").splitlines()

        self.assertEqual("EOF_safe-token", delimiter)
        self.assertEqual("notes<<EOF_safe-token", lines[0])
        self.assertEqual(notes.splitlines(), lines[1:-1])
        self.assertEqual(delimiter, lines[-1])

    def test_multiline_output_rejects_invalid_output_names(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            with self.assertRaises(ValueError):
                append_multiline_output(Path(temp_dir) / "output", "bad\nname", "value")

    def test_keystore_decode_and_cleanup(self):
        payload = b"test keystore bytes"
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "runner-temp" / "release.jks"
            decode_keystore(base64.b64encode(payload).decode("ascii"), path)
            self.assertEqual(payload, path.read_bytes())
            cleanup_keystore(path)
            self.assertFalse(path.exists())
            cleanup_keystore(path)  # Cleanup is safe after a skipped or failed decode step.

        with tempfile.TemporaryDirectory() as temp_dir:
            with self.assertRaisesRegex(ValueError, "is invalid"):
                decode_keystore("not-base64!", Path(temp_dir) / "release.jks")

    @unittest.skipUnless(os.name == "posix", "POSIX file modes are not available on Windows")
    def test_keystore_decode_restricts_permissions_to_owner(self):
        payload = b"private test keystore"
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "release.jks"
            decode_keystore(base64.b64encode(payload).decode("ascii"), path)
            self.assertEqual(0o600, stat.S_IMODE(path.stat().st_mode))


class ReleaseWorkflowContractTests(unittest.TestCase):
    def test_release_workflow_uses_tested_inputs_and_unconditional_key_cleanup(self):
        workflow = (ROOT / ".github" / "workflows" / "release.yml").read_text(encoding="utf-8")
        self.assertIn("RELEASE_INPUT_VERSION: ${{ inputs.version }}", workflow)
        self.assertIn("RELEASE_INPUT_NOTES: ${{ inputs.notes }}", workflow)
        self.assertNotIn('CLEAN="${{ inputs.version }}"', workflow)
        self.assertNotIn('echo "${{ inputs.notes }}"', workflow)
        self.assertNotIn('APK_OUT="PersonalSecretary-${{ steps.ver.outputs.tag }}.apk"', workflow)

        for secret_name in REQUIRED_SIGNING_SECRETS:
            self.assertIn(f"{secret_name}: ${{{{ secrets.{secret_name} }}}}", workflow)

        self.assertIn("python3 .github/scripts/release_workflow.py validate-signing", workflow)
        self.assertIn("if: always()", workflow)
        self.assertIn("python3 .github/scripts/release_workflow.py cleanup-keystore", workflow)
        self.assertLess(workflow.index("python3 .github/scripts/release_workflow.py cleanup-keystore"),
                        workflow.index("- name: Prepare OTA release artifact & SHA-256"))

    def test_ci_runs_release_workflow_regression_tests(self):
        workflow = (ROOT / ".github" / "workflows" / "ci.yml").read_text(encoding="utf-8")
        self.assertIn("python3 -B -m unittest discover -s .github/scripts -p \"test_*.py\" -v", workflow)
        self.assertIn("node .github/scripts/test_apps_script_bridge.mjs", workflow)
        self.assertIn("./gradlew testDebugUnitTest assembleDebug lintDebug --no-daemon", workflow)

    def test_ci_verifies_cached_sherpa_aar_after_cache_restore_or_download(self):
        workflow = (ROOT / ".github" / "workflows" / "ci.yml").read_text(encoding="utf-8")
        verify_step = workflow.index("- name: Verify sherpa-onnx AAR checksum")
        download_step = workflow.index("- name: Download sherpa-onnx AAR if not cached")
        self.assertGreater(verify_step, download_step)
        self.assertIn(
            "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50  app/libs/sherpa-onnx-2.0.3.aar",
            workflow[verify_step:]
        )


if __name__ == "__main__":
    unittest.main()
