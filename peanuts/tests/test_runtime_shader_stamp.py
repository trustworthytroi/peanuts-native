#!/usr/bin/env python3
"""Regression tests for a bootstrap game's per-device runtime shader identity."""
import struct
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "android/app/src/main/java/dev/nxnative/android/RuntimeShaderStamp.java"
CAPTURE_SOURCE = ROOT / "android/app/src/main/java/dev/peanuts/build/RuntimeShaderCaptureState.java"
TITLE_ID = "0100554023408000"
CHAIN = "0123456789ab"
BASE_INPUTS = "14773e9bd84e"
CAPTURED_INPUTS = "bfa708e83333"

BUILD_CONFIG = r"""
package dev.nxnative.android;
public final class BuildConfig {
    public static final String NX_DMSH_VK_CHAIN = "0123456789ab";
}
"""

RUNNER = r"""
package dev.nxnative.android;
import java.io.File;
public final class RuntimeShaderStampTestRunner {
    public static void main(String[] args) throws Exception {
        File pack = new File(args[0]);
        String action = args[1];
        if ("write".equals(action)) {
            RuntimeShaderStamp.write(pack, args[2], args[3]);
            System.out.println("WRITTEN");
        } else {
            String value = RuntimeShaderStamp.inputs(pack, args[2], args[3]);
            System.out.println(value == null ? "NONE" : value);
        }
    }
}
"""

CAPTURE_RUNNER = r"""
package dev.peanuts.build;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
public final class RuntimeShaderCaptureStateTestRunner {
    public static void main(String[] args) throws Exception {
        File capture = new File(args[0]);
        File pack = new File(args[1]);
        String action = args[2];
        if ("write-progress".equals(action)) {
            RuntimeShaderCaptureState.writeProgress(capture, Integer.parseInt(args[3]), args[4]);
            System.out.println("WRITTEN");
        } else if ("read-progress".equals(action)) {
            String[] progress = RuntimeShaderCaptureState.readProgress(capture);
            System.out.println(progress == null ? "NONE" : progress[0] + "\t" + progress[1]);
        } else if ("mark".equals(action)) {
            RuntimeShaderCaptureState.markComplete(capture, pack, args[3], args[4], args[5], Integer.parseInt(args[6]));
            System.out.println("WRITTEN");
        } else if ("mark-pid".equals(action)) {
            int pid = (int) ProcessHandle.current().pid();
            RuntimeShaderCaptureState.markProcess(capture, pid);
            System.out.println(RuntimeShaderCaptureState.processAlive(capture)
                    && RuntimeShaderCaptureState.activeProcessId(capture) == pid);
        } else if ("active-pid".equals(action)) {
            System.out.println(RuntimeShaderCaptureState.activeProcessId(capture));
        } else if ("stale-pid".equals(action)) {
            String stale = ProcessHandle.current().pid() + "\t" + Long.MAX_VALUE;
            Files.write(new File(capture, ".capture-process.pid").toPath(), stale.getBytes(StandardCharsets.UTF_8));
            System.out.println(RuntimeShaderCaptureState.processAlive(capture));
        } else if ("foreground".equals(action)) {
            RuntimeShaderCaptureState.setForeground(capture, Boolean.parseBoolean(args[3]));
            System.out.println(RuntimeShaderCaptureState.foreground(capture));
        } else if ("clear-pid".equals(action)) {
            RuntimeShaderCaptureState.clearProcess(capture);
            System.out.println(RuntimeShaderCaptureState.processAlive(capture));
        } else {
            System.out.println(RuntimeShaderCaptureState.complete(capture, pack, args[3], args[4], args[5]));
        }
    }
}
"""


class RuntimeShaderStampTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix="runtime-shader-stamp-test-")
        cls.base = Path(cls.tmp.name)
        cls.classes = cls.base / "classes"
        cls.classes.mkdir()
        config = cls.base / "BuildConfig.java"
        runner = cls.base / "RuntimeShaderStampTestRunner.java"
        capture_runner = cls.base / "RuntimeShaderCaptureStateTestRunner.java"
        config.write_text(BUILD_CONFIG, encoding="utf-8")
        runner.write_text(RUNNER, encoding="utf-8")
        capture_runner.write_text(CAPTURE_RUNNER, encoding="utf-8")
        subprocess.run(
            ["javac", "-encoding", "UTF-8", "-d", str(cls.classes),
             str(config), str(SOURCE), str(CAPTURE_SOURCE), str(runner), str(capture_runner)],
            check=True, capture_output=True, text=True,
        )

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def fixture(self, name):
        pack = self.base / name / "pack"
        lib_dir = pack / "shaders" / f"v-{CHAIN}"
        lib_dir.mkdir(parents=True)
        header = bytearray(128)
        struct.pack_into("<II", header, 0, 0x4B56534D, 1)
        header[40:56] = TITLE_ID.encode("ascii")
        header[56:72] = CAPTURED_INPUTS.encode("ascii")
        (lib_dir / "dmsh_vk.lib").write_bytes(header)
        (lib_dir / "inputs.tsv").write_text(
            f"format\t1\ninputs\t{CAPTURED_INPUTS}\n", encoding="utf-8"
        )
        return pack, lib_dir

    def run_java(self, pack, action, title=TITLE_ID, base=BASE_INPUTS):
        return subprocess.run(
            ["java", "-cp", str(self.classes), "dev.nxnative.android.RuntimeShaderStampTestRunner",
             str(pack), action, title, base],
            check=True, capture_output=True, text=True,
        ).stdout.strip()

    def run_capture_state(self, capture, pack, action, title=TITLE_ID, version="0.1.10-test", chain=CHAIN, required=2):
        args = ["java", "-cp", str(self.classes), "dev.peanuts.build.RuntimeShaderCaptureStateTestRunner",
                str(capture), str(pack), action, title, version, chain]
        if action == "mark":
            args.append(str(required))
        return subprocess.run(args, check=True, capture_output=True, text=True).stdout.strip()

    def test_capture_progress_snapshot_round_trips(self):
        capture = self.base / "capture-progress-state"
        capture.mkdir(parents=True)
        runner = ["java", "-cp", str(self.classes), "dev.peanuts.build.RuntimeShaderCaptureStateTestRunner",
                  str(capture), str(capture)]
        written = subprocess.run(
            runner + ["write-progress", "82", "2 shaders captured · 148 of 180 seconds"],
            check=True, capture_output=True, text=True,
        ).stdout.strip()
        self.assertEqual(written, "WRITTEN")

        snapshot = subprocess.run(
            runner + ["read-progress"], check=True, capture_output=True, text=True,
        ).stdout.strip()
        self.assertEqual(snapshot, "82\t2 shaders captured · 148 of 180 seconds")

    def test_capture_process_pid_and_background_state(self):
        capture = self.base / "capture-process-state"
        capture.mkdir(parents=True)
        self.assertEqual(self.run_capture_state(capture, capture, "mark-pid"), "true")
        self.assertEqual(self.run_capture_state(capture, capture, "check"), "false")
        self.assertEqual(self.run_capture_state(capture, capture, "stale-pid"), "false")
        self.assertEqual(self.run_capture_state(capture, capture, "active-pid"), "0")
        self.assertEqual(self.run_capture_state(capture, capture, "foreground", title="true"), "true")
        self.assertEqual(self.run_capture_state(capture, capture, "foreground", title="false"), "false")
        self.assertEqual(self.run_capture_state(capture, capture, "foreground", title="true"), "true")
        self.assertEqual(self.run_capture_state(capture, capture, "clear-pid"), "false")

    def test_bootstrap_capture_requires_full_window_marker_bound_to_pack(self):
        root = self.base / "capture-state"
        capture = root / "glslc_capture"
        pack = root / "pack"
        lib_dir = pack / "shaders" / f"v-{CHAIN}"
        capture.mkdir(parents=True)
        lib_dir.mkdir(parents=True)
        (capture / "boot-a.glslc").write_text("shader a", encoding="utf-8")
        (capture / "boot-b.glslc").write_text("shader b", encoding="utf-8")
        (pack / "pack.tsv").write_text("title_id\t" + TITLE_ID + "\n", encoding="utf-8")
        library = lib_dir / "dmsh_vk.lib"
        library.write_bytes(b"library bytes")

        self.assertEqual(self.run_capture_state(capture, pack, "check"), "false")
        self.assertEqual(self.run_capture_state(capture, pack, "mark"), "WRITTEN")
        self.assertEqual(self.run_capture_state(capture, pack, "check"), "true")
        self.assertEqual(self.run_capture_state(capture, pack, "check", version="0.1.11-test"), "false")
        self.assertEqual(self.run_capture_state(capture, pack, "check", title="010034D02340E000"), "false")

        library.write_bytes(b"changed library")
        self.assertEqual(self.run_capture_state(capture, pack, "check"), "false")
        library.write_bytes(b"library bytes")
        (pack / "pack.tsv").write_text("title_id\t" + TITLE_ID + "\nversion\tv1\n", encoding="utf-8")
        self.assertEqual(self.run_capture_state(capture, pack, "check"), "false")

        self.assertEqual(self.run_capture_state(capture, pack, "mark"), "WRITTEN")
        self.assertEqual(self.run_capture_state(capture, pack, "check"), "true")
        (capture / "boot-b.glslc").unlink()
        self.assertEqual(self.run_capture_state(capture, pack, "check"), "false")

    def test_accepts_capture_bound_to_current_base_profile(self):
        pack, _ = self.fixture("matching")
        self.assertEqual(self.run_java(pack, "write"), "WRITTEN")
        self.assertEqual(self.run_java(pack, "read"), CAPTURED_INPUTS)

    def test_rejects_marker_after_apk_base_profile_changes(self):
        pack, _ = self.fixture("changed-base")
        self.run_java(pack, "write")
        self.assertEqual(self.run_java(pack, "read", base="aaaaaaaaaaaa"), "NONE")

    def test_rejects_other_game(self):
        pack, _ = self.fixture("wrong-game")
        self.run_java(pack, "write")
        self.assertEqual(self.run_java(pack, "read", title="010034D02340E000"), "NONE")

    def test_rejects_library_or_stamp_changed_after_capture(self):
        pack, lib_dir = self.fixture("changed-library")
        self.run_java(pack, "write")
        header = bytearray((lib_dir / "dmsh_vk.lib").read_bytes())
        header[56:72] = b"aaaaaaaaaaaa"
        (lib_dir / "dmsh_vk.lib").write_bytes(header)
        self.assertEqual(self.run_java(pack, "read"), "NONE")

        pack2, lib_dir2 = self.fixture("changed-inputs-file")
        self.run_java(pack2, "write")
        (lib_dir2 / "inputs.tsv").write_text("format\t1\ninputs\taaaaaaaaaaaa\n", encoding="utf-8")
        self.assertEqual(self.run_java(pack2, "read"), "NONE")


if __name__ == "__main__":
    unittest.main()
