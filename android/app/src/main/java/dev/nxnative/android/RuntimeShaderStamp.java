package dev.nxnative.android;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Records the per-device shader-table identity used by a bootstrap runtime-GLSLC build.
 *
 * The captured table is intentionally different from the empty table shipped in the APK.
 * The marker binds that captured input digest to the APK profile it was derived from, and
 * is accepted only while that exact base profile is installed. It never overrides a build kit.
 */
final class RuntimeShaderStamp {
    static final String FILE = "runtime_shader_profile.tsv";
    private static final String FORMAT = "1";

    private RuntimeShaderStamp() {}

    /** Write the marker only after the pack and its library have both been completed. */
    static void write(File pack, String titleId, String baseInputs) throws IOException {
        if (pack == null || titleId == null || !titleId.matches("[0-9A-Fa-f]{16}")
                || baseInputs == null || !baseInputs.matches("[0-9a-f]{12}"))
            throw new IOException("Invalid runtime shader profile identity.");

        File lib = new File(pack, "shaders/v-" + BuildConfig.NX_DMSH_VK_CHAIN + "/dmsh_vk.lib");
        File inputsFile = new File(lib.getParentFile(), "inputs.tsv");
        if (!lib.isFile() || !inputsFile.isFile())
            throw new IOException("The runtime shader pack has no completed library or inputs.tsv.");

        Map<String, String> stamp = rows(inputsFile);
        String captured = stamp.get("inputs");
        if (captured == null || !captured.matches("[0-9a-f]{12}"))
            throw new IOException("The runtime shader library has no valid inputs digest.");

        try (RandomAccessFile f = new RandomAccessFile(lib, "r")) {
            if (f.length() < 72) throw new IOException("The runtime shader library is incomplete.");
            byte[] game = new byte[16];
            f.seek(40);
            f.readFully(game);
            String libGame = new String(game, StandardCharsets.US_ASCII).replace("\0", "").trim();
            byte[] digest = new byte[16];
            f.seek(56);
            f.readFully(digest);
            String libInputs = new String(digest, StandardCharsets.US_ASCII).replace("\0", "").trim();
            if (!titleId.equalsIgnoreCase(libGame) || !captured.equals(libInputs))
                throw new IOException("The runtime shader library identity does not match its inputs.tsv.");
        }

        String text = "format\t" + FORMAT + "\n"
                + "title_id\t" + titleId.toUpperCase(java.util.Locale.ROOT) + "\n"
                + "base_inputs\t" + baseInputs + "\n"
                + "captured_inputs\t" + captured + "\n";
        File target = new File(pack, FILE);
        File temp = new File(pack, FILE + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                try {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException fallbackFailure) {
                    fallbackFailure.addSuppressed(atomicFailure);
                    throw fallbackFailure;
                }
            }
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    /**
     * The trusted captured input digest for this pack, or null. It is valid only for the same
     * title and the same original APK profile, and only when both the stamp and library agree.
     */
    static String inputs(File pack, String titleId, String currentBaseInputs) {
        if (pack == null || titleId == null || currentBaseInputs == null
                || !currentBaseInputs.matches("[0-9a-f]{12}")) return null;
        try {
            Map<String, String> marker = rows(new File(pack, FILE));
            if (!FORMAT.equals(marker.get("format"))
                    || !titleId.equalsIgnoreCase(marker.get("title_id"))
                    || !currentBaseInputs.equals(marker.get("base_inputs"))) return null;
            String captured = marker.get("captured_inputs");
            if (captured == null || !captured.matches("[0-9a-f]{12}")) return null;
            File lib = new File(pack, "shaders/v-" + BuildConfig.NX_DMSH_VK_CHAIN + "/dmsh_vk.lib");
            File inputsFile = new File(lib.getParentFile(), "inputs.tsv");
            if (!lib.isFile() || !inputsFile.isFile() || !captured.equals(rows(inputsFile).get("inputs"))) return null;
            try (RandomAccessFile f = new RandomAccessFile(lib, "r")) {
                if (f.length() < 72) return null;
                byte[] game = new byte[16], digest = new byte[16];
                f.seek(40); f.readFully(game);
                f.seek(56); f.readFully(digest);
                String libGame = new String(game, StandardCharsets.US_ASCII).replace("\0", "").trim();
                String libInputs = new String(digest, StandardCharsets.US_ASCII).replace("\0", "").trim();
                if (!titleId.equalsIgnoreCase(libGame) || !captured.equals(libInputs)) return null;
            }
            return captured;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static Map<String, String> rows(File file) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            int tab = line.indexOf('\t');
            if (tab <= 0 || tab == line.length() - 1) continue;
            String key = line.substring(0, tab), value = line.substring(tab + 1).trim();
            if (out.putIfAbsent(key, value) != null) throw new IOException("Duplicate " + key + " row in " + file);
        }
        return out;
    }
}
