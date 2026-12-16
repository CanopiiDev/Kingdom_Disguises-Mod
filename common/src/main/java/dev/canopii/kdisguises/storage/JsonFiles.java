package dev.canopii.kdisguises.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Crash-safe JSON file helpers: writes go to a temporary file that atomically replaces the target,
 * optionally keeping the previous version as {@code <file>.bak}.
 */
public final class JsonFiles {

    public static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private JsonFiles() {
    }

    /** Reads a file, falling back to its backup if the main file is corrupt. Returns null if neither exists. */
    public static <T> T read(Path file, Type type) throws IOException {
        if (Files.exists(file)) {
            try {
                return readFile(file, type);
            } catch (JsonParseException | IOException e) {
                Path backup = backupOf(file);
                if (Files.exists(backup)) {
                    Path corrupt = file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis());
                    Files.copy(file, corrupt, StandardCopyOption.REPLACE_EXISTING);
                    return readFile(backup, type);
                }
                throw e instanceof IOException io ? io : new IOException("Corrupt JSON in " + file, e);
            }
        }
        Path backup = backupOf(file);
        return Files.exists(backup) ? readFile(backup, type) : null;
    }

    private static <T> T readFile(Path file, Type type) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return GSON.fromJson(reader, type);
        }
    }

    public static void write(Path file, Object value, boolean keepBackup) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
            GSON.toJson(value, writer);
        }
        if (keepBackup && Files.exists(file)) {
            Files.copy(file, backupOf(file), StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Path backupOf(Path file) {
        return file.resolveSibling(file.getFileName() + ".bak");
    }
}
