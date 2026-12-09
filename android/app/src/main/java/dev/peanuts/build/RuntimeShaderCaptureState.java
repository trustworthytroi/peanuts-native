package dev.peanuts.build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Records that a bootstrap game's scripted capture ran for the full capture window.
 *
 * A bootstrap profile's shader count is only a minimum needed to create its first
 * non-empty library. Reaching that count does not mean that the title's menu or
 * gameplay scenes have been visited. This marker prevents a later Prepare from
 * treating that minimum as proof that capture is complete.
 */
final class RuntimeShaderCaptureState {
    private static final String FILE = ".capture-complete.tsv";
    private static final String FORMAT = "1";

    private RuntimeShaderCaptureState() {}

    private static final String PROCESS_FILE = ".capture-process.pid";
    private static final String FOREGROUND_FILE = ".capture-foreground";

    /** Called by GameActivity after Native.start succeeds. Save Linux start ticks as well as PID: Android can reuse a PID. */
    static void markProcess(File captureDir, int pid) throws IOException {
        if (pid <= 0) throw new IOException("Invalid shader-capture process ID.");
        File selfStat = new File("/proc/self/stat");
        if (processPid(selfStat) != pid) throw new IOException("Shader-capture PID does not match the current process.");
        long startTicks = processStartTicks(selfStat);
        writeState(captureDir, PROCESS_FILE, pid + "\t" + startTicks);
    }

    /** The recorded PID, or 0 when no capture process has registered. */
    static int processId(File captureDir) {
        ProcessIdentity identity = processIdentity(captureDir);
        return identity == null ? 0 : identity.pid;
    }

    /**
     * The PID only while it still identifies the exact process that registered it.
     * Comparing /proc stat start ticks prevents a later process that reused the PID
     * from being counted as the capture, or killed by capture cleanup.
     */
    static int activeProcessId(File captureDir) {
        ProcessIdentity identity = processIdentity(captureDir);
        if (identity == null) return 0;
        try {
            return processStartTicks(new File("/proc/" + identity.pid + "/stat")) == identity.startTicks
                    ? identity.pid : 0;
        } catch (IOException e) {
            return 0;
        }
    }

    /** Uses /proc directly; ActivityManager may omit a secondary :game process on some Android builds. */
    static boolean processAlive(File captureDir) {
        return activeProcessId(captureDir) > 0;
    }

    private static final class ProcessIdentity {
        final int pid;
        final long startTicks;
        ProcessIdentity(int pid, long startTicks) { this.pid = pid; this.startTicks = startTicks; }
    }

    private static ProcessIdentity processIdentity(File captureDir) {
        try {
            String value = new String(Files.readAllBytes(new File(captureDir, PROCESS_FILE).toPath()), StandardCharsets.UTF_8).trim();
            String[] fields = value.split("\\t", -1);
            if (fields.length != 2) return null;
            int pid = Integer.parseInt(fields[0]);
            long startTicks = Long.parseLong(fields[1]);
            return pid > 0 && startTicks > 0 ? new ProcessIdentity(pid, startTicks) : null;
        } catch (IOException | NumberFormatException e) {
            return null;
        }
    }

    /** Linux /proc/<pid>/stat field 1 (pid). */
    private static int processPid(File stat) throws IOException {
        String value = new String(Files.readAllBytes(stat.toPath()), StandardCharsets.US_ASCII).trim();
        int end = value.indexOf(' ');
        if (end <= 0) throw new IOException("Cannot read process ID.");
        try {
            int pid = Integer.parseInt(value.substring(0, end));
            if (pid <= 0) throw new IOException("Invalid process ID.");
            return pid;
        } catch (NumberFormatException e) {
            throw new IOException("Cannot read process ID.", e);
        }
    }

    /** Linux /proc/<pid>/stat field 22 (starttime), after the parenthesized comm field. */
    private static long processStartTicks(File stat) throws IOException {
        String value = new String(Files.readAllBytes(stat.toPath()), StandardCharsets.US_ASCII).trim();
        int close = value.lastIndexOf(')');
        if (close < 0 || close + 2 >= value.length()) throw new IOException("Cannot read process identity.");
        String[] fields = value.substring(close + 2).trim().split("\\s+");
        if (fields.length <= 19) throw new IOException("Cannot read process start time.");
        try {
            long ticks = Long.parseLong(fields[19]);
            if (ticks <= 0) throw new IOException("Invalid process start time.");
            return ticks;
        } catch (NumberFormatException e) {
            throw new IOException("Cannot read process start time.", e);
        }
    }

    static void setForeground(File captureDir, boolean foreground) throws IOException {
        writeState(captureDir, FOREGROUND_FILE, foreground ? "1" : "0");
    }

    static boolean foreground(File captureDir) {
        try {
            return "1".equals(new String(Files.readAllBytes(new File(captureDir, FOREGROUND_FILE).toPath()), StandardCharsets.UTF_8).trim());
        } catch (IOException e) {
            return false;
        }
    }

    static void clearProcess(File captureDir) {
        try {
            Files.deleteIfExists(new File(captureDir, PROCESS_FILE).toPath());
            Files.deleteIfExists(new File(captureDir, FOREGROUND_FILE).toPath());
        } catch (IOException ignored) { }
    }

    /** Write small lifecycle markers atomically so a process stop cannot leave a partial PID identity. */
    private static void writeState(File dir, String name, String value) throws IOException {
        Files.createDirectories(dir.toPath());
        File target = new File(dir, name);
        File temporary = new File(dir, name + ".tmp");
        try {
            Files.write(temporary.toPath(), value.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                try {
                    // Some Android shared-storage/FUSE providers reject atomic rename even though
                    // an ordinary same-directory replacement is supported.
                    Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException fallbackFailure) {
                    fallbackFailure.addSuppressed(atomicFailure);
                    throw fallbackFailure;
                }
            }
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    private static final String PROGRESS_FILE = ".capture-progress";
    
    /** One shared progress snapshot for the Build notification and the in-game capture cover. */
    static void writeProgress(File dir, int percent, String detail) throws IOException {
        if (dir == null) throw new IOException("Missing shader capture progress folder.");
        int safePercent = Math.max(0, Math.min(100, percent));
        String safeDetail = (detail == null ? "" : detail).replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        String value = safePercent + "\n" + safeDetail + "\n";
        Files.createDirectories(dir.toPath());
        File target = new File(dir, PROGRESS_FILE);
        File temporary = new File(dir, PROGRESS_FILE + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(temporary)) {
                out.write(value.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                try {
                    Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException fallbackFailure) {
                    fallbackFailure.addSuppressed(atomicFailure);
                    throw fallbackFailure;
                }
            }
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    /** Returns {percent, detail}, or null before the Build service publishes its first update. */
    static String[] readProgress(File dir) {
        if (dir == null) return null;
        try {
            List<String> lines = Files.readAllLines(new File(dir, PROGRESS_FILE).toPath(), StandardCharsets.UTF_8);
            if (lines.size() < 2) return null;
            int percent = Integer.parseInt(lines.get(0).trim());
            if (percent < 0 || percent > 100) return null;
            return new String[] {Integer.toString(percent), lines.get(1)};
        } catch (IOException | NumberFormatException e) {
            return null;
        }
    }

    static boolean complete(File captureDir, File pack, String titleId, String appVersion, String chain) {
        try {
            Map<String, String> marker = rows(new File(captureDir, FILE));
            if (!FORMAT.equals(marker.get("format"))
                    || !titleId.equalsIgnoreCase(marker.get("title_id"))
                    || !appVersion.equals(marker.get("app_version"))
                    || !chain.equals(marker.get("vk_chain"))) return false;

            int recorded = positive(marker.get("captured"));
            int required = positive(marker.get("required"));
            if (recorded <= 0 || required <= 0) return false;
            int current = captured(captureDir);
            if (current < recorded || current < required) return false;

            String expectedPack = marker.get("pack_sha256");
            String expectedLibrary = marker.get("library_sha256");
            File library = new File(pack, "shaders/v-" + chain + "/dmsh_vk.lib");
            return expectedPack != null && expectedLibrary != null
                    && expectedPack.equals(sha256(new File(pack, "pack.tsv")))
                    && expectedLibrary.equals(sha256(library));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Called only after the bounded capture window ended and the minimum output count was met. */
    static void markComplete(File captureDir, File pack, String titleId, String appVersion, String chain, int required)
            throws IOException {
        if (titleId == null || !titleId.matches("(?i)[0-9a-f]{16}")
                || appVersion == null || appVersion.trim().isEmpty()
                || chain == null || !chain.matches("[0-9a-f]{12}")
                || required < 1) {
            throw new IOException("Invalid runtime shader capture identity.");
        }
        int have = captured(captureDir);
        if (have < required) {
            throw new IOException("Runtime shader capture has only " + have + " of " + required + " required outputs.");
        }
        String packHash = sha256(new File(pack, "pack.tsv"));
        String libraryHash = sha256(new File(pack, "shaders/v-" + chain + "/dmsh_vk.lib"));
        String text = "format\t" + FORMAT + "\n"
                + "title_id\t" + titleId.toUpperCase(java.util.Locale.ROOT) + "\n"
                + "app_version\t" + appVersion + "\n"
                + "vk_chain\t" + chain + "\n"
                + "captured\t" + have + "\n"
                + "required\t" + required + "\n"
                + "pack_sha256\t" + packHash + "\n"
                + "library_sha256\t" + libraryHash + "\n";

        Files.createDirectories(captureDir.toPath());
        File target = new File(captureDir, FILE);
        File temporary = new File(captureDir, FILE + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(temporary)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    private static int captured(File dir) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".glslc"));
        if (files == null) return 0;
        int count = 0;
        for (File file : files) if (file.isFile()) count++;
        return count;
    }

    private static int positive(String value) {
        try {
            int n = Integer.parseInt(value == null ? "" : value);
            return n > 0 ? n : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Map<String, String> rows(File file) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            int tab = line.indexOf('\t');
            if (tab <= 0 || tab == line.length() - 1) continue;
            String key = line.substring(0, tab);
            if (out.putIfAbsent(key, line.substring(tab + 1).trim()) != null)
                throw new IOException("Duplicate " + key + " row in " + file);
        }
        return out;
    }

    private static String sha256(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("The completed pack has no pack.tsv.");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (FileInputStream in = new FileInputStream(file)) {
                byte[] buffer = new byte[32 * 1024];
                for (int n; (n = in.read(buffer)) >= 0; ) if (n > 0) digest.update(buffer, 0, n);
            }
            StringBuilder out = new StringBuilder(64);
            for (byte b : digest.digest()) out.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable.", e);
        }
    }
}
