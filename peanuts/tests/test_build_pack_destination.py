#!/usr/bin/env python3
"""Regression test: Prepare must use the same resolved Build folder as import."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "android/app/src/main/java/dev/peanuts/build/BuildService.java"


class BuildPackDestinationTests(unittest.TestCase):
    def test_prepare_uses_saved_build_folder_when_request_override_is_null(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("private File stepPrepare(BuildRequest r, File dump)")
        end = source.index("private File stepRuntimeShaders", start)
        method = source[start:end]

        self.assertIn("File dir = destination(r);", method)
        self.assertIn('File pack = dir == null ? null : new File(dir, "pack");', method)
        self.assertNotIn("r.buildDestination == null ? null : destination(r)", method)


if __name__ == "__main__":
    unittest.main()
