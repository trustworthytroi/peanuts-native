#!/usr/bin/env python3
"""Regression tests for the Android first-runtime-shader profile overlay."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "android/app/src/main/java/dev/peanuts/build/RuntimeProfileOverlay.java"

RUNNER = r"""
package dev.peanuts.build;
import java.io.File;
public final class RuntimeProfileOverlayTestRunner {
    public static void main(String[] args) throws Exception {
        File result = RuntimeProfileOverlay.prepare(new File(args[0]), new File(args[1]), new File(args[2]));
        System.out.println(result == null ? "NO_OVERLAY" : result.getPath());
    }
}
"""


class RuntimeProfileOverlayTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix="runtime-profile-overlay-test-")
        cls.base = Path(cls.tmp.name)
        cls.classes = cls.base / "classes"
        cls.classes.mkdir()
        runner = cls.base / "RuntimeProfileOverlayTestRunner.java"
        runner.write_text(RUNNER, encoding="utf-8")
        subprocess.run(
            ["javac", "-encoding", "UTF-8", "-d", str(cls.classes), str(SOURCE), str(runner)],
            check=True,
            capture_output=True,
            text=True,
        )

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def call_prepare(self, profile, split, work):
        result = subprocess.run(
            ["java", "-cp", str(self.classes), "dev.peanuts.build.RuntimeProfileOverlayTestRunner",
             str(profile), str(split), str(work)],
            capture_output=True, text=True,
        )
        return result

    def fixture(self, name, bootstrap=2):
        root = self.base / name
        profile, split, work = root / "profile" / "0100554023408000", root / "split", root / "work"
        profile.mkdir(parents=True)
        split.mkdir(parents=True)
        work.mkdir(parents=True)
        (profile / "game.tsv").write_text(
            "title_id\t0100554023408000\n"
            "name\tPokémon FireRed Version\n"
            f"runtime_shader_bootstrap\t{bootstrap}\n"
            "mem_used\t0x6a00000\n",
            encoding="utf-8",
        )
        (profile / "shader_map.tsv").write_text(
            "package\tindex\tstage\tdm_ctl_sha16\tsource\n",
            encoding="utf-8",
        )
        (profile / "shader_map.tsv.conflicts.tsv").write_text("stale conflict\n", encoding="utf-8")
        (profile / "shader_seen.tsv").write_text("stale selection\n", encoding="utf-8")
        (profile / "shader_optional.tsv").write_text("stale optional\n", encoding="utf-8")
        (profile / "README.md").write_text("keep profile documentation\n", encoding="utf-8")
        return profile, split, work

    def write_split_tables(self, split):
        (split / "shader_map.tsv").write_text(
            "package\tindex\tstage\tdm_ctl_sha16\tsource\n"
            "vs_capture.bin\t0\tvertex\t1111111111111111\t/glslc_capture/a.glslc#GLSLC@0x0\n"
            "ps_capture.bin\t0\tpixel\t2222222222222222\t/glslc_capture/b.glslc#GLSLC@0x0\n",
            encoding="utf-8",
        )
        for name in ("shader_facts.tsv", "shader_pairs.tsv", "pso_pairs.tsv"):
            (split / name).write_text("generated\trows\n", encoding="utf-8")

    def test_empty_first_pass_does_not_create_overlay(self):
        profile, split, work = self.fixture("empty-first-pass")
        (split / "shader_map.tsv").write_text(
            "package\tindex\tstage\tdm_ctl_sha16\tsource\n",
            encoding="utf-8",
        )
        result = self.call_prepare(profile, split, work)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "NO_OVERLAY")

    def test_captured_map_overlays_all_shader_tables_and_removes_stale_selection(self):
        profile, split, work = self.fixture("captured-pass")
        self.write_split_tables(split)
        result = self.call_prepare(profile, split, work)
        self.assertEqual(result.returncode, 0, result.stderr)
        overlay_root = Path(result.stdout.strip())
        overlay = overlay_root / profile.name
        self.assertTrue(overlay.is_dir())
        self.assertEqual(
            (overlay / "shader_map.tsv").read_text(encoding="utf-8"),
            (split / "shader_map.tsv").read_text(encoding="utf-8"),
        )
        for name in ("shader_facts.tsv", "shader_pairs.tsv", "pso_pairs.tsv"):
            self.assertEqual(
                (overlay / name).read_text(encoding="utf-8"),
                (split / name).read_text(encoding="utf-8"),
            )
        self.assertTrue((overlay / "game.tsv").is_file())
        self.assertTrue((overlay / "README.md").is_file())
        for stale in ("shader_seen.tsv", "shader_optional.tsv", "shader_map.tsv.conflicts.tsv"):
            self.assertFalse((overlay / stale).exists(), stale)
        # The shipped profile is never modified.
        self.assertTrue((profile / "shader_seen.tsv").is_file())
        self.assertNotEqual(
            (profile / "shader_map.tsv").read_text(encoding="utf-8"),
            (overlay / "shader_map.tsv").read_text(encoding="utf-8"),
        )

    def test_rejects_non_runtime_rows_in_bootstrap_map(self):
        profile, split, work = self.fixture("wrong-source")
        self.write_split_tables(split)
        p = split / "shader_map.tsv"
        p.write_text(
            p.read_text(encoding="utf-8").replace("/glslc_capture/a.glslc", "/romfs/static.bin"),
            encoding="utf-8",
        )
        result = self.call_prepare(profile, split, work)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("non-runtime shader row", result.stderr)

    def test_rejects_static_rows_in_the_shipped_bootstrap_profile(self):
        profile, split, work = self.fixture("static-source-profile")
        self.write_split_tables(split)
        (profile / "shader_map.tsv").write_text(
            "package\\tindex\\tstage\\tdm_ctl_sha16\\tsource\\n"
            "vs_static.bin\\t0\\tvertex\\t3333333333333333\\t/romfs/static.bin\\n",
            encoding="utf-8",
        )
        result = self.call_prepare(profile, split, work)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("non-runtime shader row", result.stderr)


if __name__ == "__main__":
    unittest.main()
