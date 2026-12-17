package dev.canopii.kingdomnpcs.storage;

import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.recording.codec.Journal;
import dev.canopii.kingdomnpcs.recording.codec.RecordingCodec;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Recordings on disk ({@code recordings/<name>.knr}). All file access runs on the I/O thread; the
 * main thread only gets futures. Recently used recordings are cached in memory (recordings are
 * treated as immutable once saved; editing works on copies).
 */
public final class RecordingStore {

    public static final String EXTENSION = ".knr";
    public static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,48}");
    private static final int CACHE_SIZE = 16;

    private final Path directory;
    private final Path journalDirectory;
    private final IoExecutor io;
    private final Logger logger;
    private final Map<String, Recording> cache = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Recording> eldest) {
            return size() > CACHE_SIZE;
        }
    });
    /** Names known to exist (refreshed on every change; used for tab completion). */
    private final Map<String, Boolean> names = new ConcurrentHashMap<>();

    public RecordingStore(Path directory, IoExecutor io, Logger logger) {
        this.directory = directory;
        this.journalDirectory = directory.resolve(".journal");
        this.io = io;
        this.logger = logger;
    }

    public static String normalise(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public static boolean validName(String name) {
        return NAME.matcher(normalise(name)).matches();
    }

    public Path journalDirectory() {
        return journalDirectory;
    }

    public IoExecutor io() {
        return io;
    }

    /** Scans the directory (blocking; call once at startup). */
    public void scan() {
        names.clear();
        try {
            Files.createDirectories(directory);
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*" + EXTENSION)) {
                for (Path file : stream) {
                    String fileName = file.getFileName().toString();
                    names.put(fileName.substring(0, fileName.length() - EXTENSION.length()), Boolean.TRUE);
                }
            }
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not list recordings", e);
        }
    }

    public List<String> names() {
        List<String> list = new ArrayList<>(names.keySet());
        Collections.sort(list);
        return list;
    }

    public boolean exists(String name) {
        return names.containsKey(normalise(name));
    }

    private Path file(String name) {
        return directory.resolve(normalise(name) + EXTENSION);
    }

    public CompletableFuture<Recording> load(String name) {
        String key = normalise(name);
        Recording cached = cache.get(key);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        return io.supply(() -> {
            try {
                Recording recording = RecordingCodec.decode(Files.readAllBytes(file(key)));
                recording.name(key);
                cache.put(key, recording);
                return recording;
            } catch (java.nio.file.NoSuchFileException e) {
                throw new CompletionException(new IOException("No recording named " + key));
            } catch (IOException e) {
                throw new CompletionException(new IOException("Could not read recording " + key + ": " + e.getMessage(), e));
            }
        });
    }

    /** Saves a recording; the instance must not be modified afterwards. */
    public CompletableFuture<Void> save(Recording recording) {
        String key = normalise(recording.name());
        cache.put(key, recording);
        names.put(key, Boolean.TRUE);
        return io.run(() -> AtomicFiles.write(file(key), RecordingCodec.encode(recording), true));
    }

    /** Blocking save, for shutdown. */
    public void saveNow(Recording recording) throws IOException {
        String key = normalise(recording.name());
        cache.put(key, recording);
        names.put(key, Boolean.TRUE);
        AtomicFiles.write(file(key), RecordingCodec.encode(recording), true);
    }

    public CompletableFuture<Void> delete(String name) {
        String key = normalise(name);
        cache.remove(key);
        names.remove(key);
        return io.run(() -> {
            Files.deleteIfExists(file(key));
            Files.deleteIfExists(AtomicFiles.backupOf(file(key)));
        });
    }

    public CompletableFuture<Void> rename(String from, String to) {
        String a = normalise(from);
        String b = normalise(to);
        return load(a).thenCompose(recording -> {
            Recording renamed = recording.copy(b);
            cache.remove(a);
            names.remove(a);
            cache.put(b, renamed);
            names.put(b, Boolean.TRUE);
            return io.run(() -> {
                AtomicFiles.write(file(b), RecordingCodec.encode(renamed), true);
                Files.deleteIfExists(file(a));
                Files.deleteIfExists(AtomicFiles.backupOf(file(a)));
            });
        });
    }

    public CompletableFuture<Void> duplicate(String from, String to) {
        return load(from).thenCompose(recording -> save(recording.copy(normalise(to))));
    }

    // ------------------------------------------------------------------ crash recovery

    public Path journalFile(String sessionId) {
        return journalDirectory.resolve(sessionId + ".knj");
    }

    /**
     * Converts journals left behind by a crash into recordings (blocking, at startup).
     *
     * @return descriptions of recovered recordings
     */
    public List<String> recoverJournals() {
        List<String> recovered = new ArrayList<>();
        if (!Files.isDirectory(journalDirectory)) {
            return recovered;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(journalDirectory, "*.knj")) {
            for (Path journal : stream) {
                try {
                    Journal.Recovered result = Journal.recover(journal);
                    Recording recording = result.recording();
                    if (recording.frames().isEmpty()) {
                        logger.warning("Journal " + journal.getFileName() + " holds no frames; discarding it");
                        Files.delete(journal);
                        continue;
                    }
                    String base = normalise(recording.name());
                    String name = base;
                    int n = 1;
                    while (exists(name)) {
                        name = trim(base + "-recovered" + (n == 1 ? "" : "-" + n));
                        n++;
                    }
                    recording.name(name);
                    recording.notes((recording.notes().isEmpty() ? "" : recording.notes() + " ")
                            + "[recovered after an interrupted recording]");
                    saveNow(recording);
                    Files.delete(journal);
                    recovered.add(name + " (" + recording.durationTicks() + " ticks, " + result.chunks() + " chunks"
                            + (result.damagedTail() ? ", damaged tail skipped" : "") + ")");
                } catch (IOException e) {
                    logger.log(Level.SEVERE, "Could not recover journal " + journal.getFileName(), e);
                    Files.move(journal, journal.resolveSibling(journal.getFileName() + ".failed"),
                            StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not scan recording journals", e);
        }
        return recovered;
    }

    private static String trim(String name) {
        return name.length() > 48 ? name.substring(0, 48) : name;
    }
}
