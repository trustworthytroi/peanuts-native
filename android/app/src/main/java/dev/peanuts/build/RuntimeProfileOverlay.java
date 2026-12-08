package dev.peanuts.build;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Builds an isolated profile for a first runtime-GLSLC shader capture.
 *
 * The first split writes the real shader tables under ondevice/split. The shipped game profile
 * is intentionally empty because those shaders do not exist in the NSP's RomFS. The shader
 * translator and the final packer both load game.Game through DM_GAMES_DIR, so give them a copy
 * of the profile whose shader tables are replaced by the just-captured split's tables.
 *
 * This directory is inside the per-game work folder, never inside the repository or the game dump.
 */
public final class RuntimeProfileOverlay {
    private static final String[] TABLES = {
            "shader_map.tsv", "shader_facts.tsv", "shader_pairs.tsv", "pso_pairs.tsv"
    };

    private RuntimeProfileOverlay() {}

    /** Returns the overlay root for game.load(), or null for an ordinary non-bootstrap profile. */
    public static File prepare(File sourceProfile, File split, File work) throws IOException {
        int bootstrap = bootstrapCount(sourceProfile);
        if (bootstrap == 0) return null;

        File splitMap = new File(split, "shader_map.tsv");
        int shaderRows = runtimeShaderRows(splitMap);
        // The first build pass deliberately has an empty split. It must still finish once so
        // Prepare can start the hidden capture boot; the second split will contain the outputs.
        if (shaderRows == 0) return null;
        for (String table : TABLES) {
            if (!new File(split, table).isFile()) {
                throw new IOException("Runtime GLSLC split is incomplete; missing " + new File(split, table));
            }
        }

        if (!sourceProfile.isDirectory()) throw new IOException("Missing shipped game profile: " + sourceProfile);
        File root = new File(work, "runtime-profile");
        deleteTree(root);
        File profile = new File(root, sourceProfile.getName());
        copyTree(sourceProfile.toPath(), profile.toPath());

        for (String table : TABLES) {
            Files.copy(new File(split, table).toPath(), new File(profile, table).toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
        }

        // These are selections/conflicts made against the provisional empty map. They must not
        // restrict or alter the freshly captured map used by the translator.
        for (String stale : new String[] {
                "shader_seen.tsv", "shader_optional.tsv", "shader_map.tsv.conflicts.tsv"
        }) {
            Files.deleteIfExists(new File(profile, stale).toPath());
        }

        return root;
    }

    /** Extract only this title's profile from the APK/build-kit tools archive into private work storage. */
    public static File extractProfile(InputStream tools, String titleId, File work) throws IOException {
        File source = new File(new File(work, "runtime-profile-source"), titleId);
        deleteTree(source.getParentFile());
        String prefix = "dm/games/" + titleId + "/";
        try (ZipInputStream zip = new ZipInputStream(tools)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                String name = entry.getName();
                if (!name.startsWith(prefix) || entry.isDirectory()) continue;
                String relative = name.substring(prefix.length());
                if (relative.isEmpty() || relative.contains("../") || relative.startsWith("/")) continue;
                File out = new File(source, relative);
                File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory())
                    throw new IOException("Cannot create runtime profile folder " + parent);
                Files.copy(zip, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (!new File(source, "game.tsv").isFile()) throw new IOException("The APK/build kit has no profile for " + titleId);
        return source;
    }

    private static int bootstrapCount(File profile) throws IOException {
        File game = new File(profile, "game.tsv");
        if (!game.isFile()) return 0;
        int value = 0;
        for (String line : Files.readAllLines(game.toPath(), StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] cols = line.split("\\t", -1);
            if (cols.length > 0 && cols[0].trim().equals("runtime_shader_bootstrap")) {
                if (cols.length != 2 || value != 0) throw new IOException("Invalid runtime_shader_bootstrap in " + game);
                try {
                    value = Integer.parseInt(cols[1].trim());
                } catch (NumberFormatException e) {
                    throw new IOException("Invalid runtime_shader_bootstrap in " + game, e);
                }
                if (value < 1 || value > 64) throw new IOException("Invalid runtime_shader_bootstrap in " + game);
            }
        }
        return value;
    }

    /** The profile is currently all-runtime GLSLC: accept only .bin rows sourced from captured GLSLC output. */
    private static int runtimeShaderRows(File map) throws IOException {
        if (!map.isFile()) return 0;
        Set<String> keys = new HashSet<>();
        for (String line : Files.readAllLines(map.toPath(), StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("package\t")) continue;
            String[] cols = line.split("\\t", 6);
            if (cols.length < 5 || !cols[0].endsWith(".bin")) continue;
            if (!cols[4].startsWith("/glslc_capture/")) {
                throw new IOException("Bootstrap profile found a non-runtime shader row: " + line);
            }
            keys.add(cols[3]);
        }
        return keys.size();
    }

    private static void copyTree(Path source, Path target) throws IOException {
        try (Stream<Path> paths = Files.walk(source)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                Path relative = source.relativize(path);
                Path out = target.resolve(relative);
                if (Files.isDirectory(path)) {
                    Files.createDirectories(out);
                } else if (Files.isRegularFile(path)) {
                    Files.createDirectories(out.getParent());
                    Files.copy(path, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteTree(File root) throws IOException {
        if (!root.exists()) return;
        try (Stream<Path> paths = Files.walk(root.toPath())) {
            Path[] reverse = paths.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toArray(Path[]::new);
            for (Path path : reverse) Files.deleteIfExists(path);
        }
    }
}
