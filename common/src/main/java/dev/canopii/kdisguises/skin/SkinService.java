package dev.canopii.kdisguises.skin;

import com.google.gson.reflect.TypeToken;
import dev.canopii.kdisguises.config.PluginConfig;
import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.model.SkinModel;
import dev.canopii.kdisguises.model.SkinTexture;
import dev.canopii.kdisguises.storage.JsonFiles;
import dev.canopii.kdisguises.util.ExpiringCache;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Resolves {@link SkinSource}s into signed {@link SkinTexture}s.
 *
 * <p>All network and file I/O happens on a bounded pool of worker threads; results are cached in
 * memory (and optionally on disk) so repeated lookups do not hit Mojang or MineSkin again.</p>
 */
public final class SkinService {

    /**
     * A resolved skin.
     *
     * @param texture  the signed texture
     * @param label    description for messages and storage
     * @param warnings message keys for non-fatal problems (model mismatch, legacy conversion)
     */
    public record Resolved(SkinTexture texture, String label, List<String> warnings) {
    }

    /** Cached result of an account lookup; texture is null for accounts without a skin. */
    record ProfileEntry(UUID uuid, SkinTexture texture) {
    }

    /** On-disk form of the caches. */
    record CacheFile(List<Entry<ProfileEntry>> profiles, List<Entry<SkinTexture>> generated) {
        record Entry<V>(String key, V value, long expiresAt) {
        }
    }

    private static final Type CACHE_TYPE = new TypeToken<CacheFile>() { }.getType();

    private final Logger logger;
    private final Path uploadsDirectory;
    private final Path cacheFile;
    private final ExecutorService workers;
    private final HttpService http;
    private final MojangClient mojang;
    private final MineSkinClient mineSkin;
    private final PluginConfig.Skins settings;
    private final ExpiringCache<String, ProfileEntry> profiles;
    private final ExpiringCache<String, SkinTexture> generated;
    private final Map<String, CompletableFuture<Resolved>> inFlight = new ConcurrentHashMap<>();
    private final boolean persistCache;
    private final boolean debug;

    public SkinService(PluginConfig config, Path dataFolder, Logger logger) {
        this.logger = logger;
        this.settings = config.skins();
        this.debug = config.debug();
        this.uploadsDirectory = dataFolder.resolve(settings.uploadsDirectory()).normalize();
        this.cacheFile = dataFolder.resolve(config.storage().directory()).resolve("cache.json");
        this.persistCache = config.cache().persistToDisk();
        AtomicInteger counter = new AtomicInteger();
        this.workers = Executors.newFixedThreadPool(config.network().maxConcurrentRequests(), r -> {
            Thread thread = new Thread(r, "KDisguises-Net-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        PluginConfig.Network network = config.network();
        this.http = new HttpService(new HttpService.Settings(network.connectTimeout(), network.requestTimeout(),
                network.userAgent(), network.blockPrivateAddresses(), network.maxRedirects()), workers);
        this.mojang = new MojangClient(http, settings.mojangUuidEndpoint(), settings.mojangProfileEndpoint());
        this.mineSkin = new MineSkinClient(http, settings.mineskinEndpoint(), settings.mineskinApiKey(),
                settings.mineskinVisibility());
        this.profiles = new ExpiringCache<>(config.cache().profileMaxEntries(), config.cache().profileExpiry());
        this.generated = new ExpiringCache<>(config.cache().generatedMaxEntries(), config.cache().generatedExpiry());
        try {
            Files.createDirectories(uploadsDirectory);
        } catch (IOException e) {
            logger.warning("Could not create uploads directory " + uploadsDirectory + ": " + e.getMessage());
        }
        loadCache();
    }

    public Path uploadsDirectory() {
        return uploadsDirectory;
    }

    /**
     * Resolves a skin.
     *
     * @param source         where to load the skin from
     * @param requestedModel model requested by the user, or null for the configured default
     * @param library        lookup for saved skins (called on the calling thread)
     * @param onlineTextures real textures of online players by exact name (called on the calling
     *                       thread, so it may use the Bukkit API); may return null
     */
    public CompletableFuture<Resolved> resolve(SkinSource source, SkinModel requestedModel,
                                               Function<String, Optional<SavedSkin>> library,
                                               Function<String, SkinTexture> onlineTextures) {
        try {
            return switch (source) {
                case SkinSource.Saved saved -> resolveSaved(saved, library);
                case SkinSource.PlayerName player -> resolvePlayer(player, requestedModel, onlineTextures);
                case SkinSource.Url url -> dedupe("url:" + url.uri() + ":" + requestedModel,
                        () -> resolveImage(source, http.downloadUntrusted(url.uri(), settings.maxUploadBytes()), requestedModel));
                case SkinSource.File file -> dedupe("file:" + file.fileName() + ":" + requestedModel,
                        () -> resolveImage(source, readUpload(file.fileName()), requestedModel));
            };
        } catch (SkinException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private CompletableFuture<Resolved> resolveSaved(SkinSource.Saved saved,
                                                     Function<String, Optional<SavedSkin>> library) throws SkinException {
        SavedSkin skin = library.apply(saved.skinId())
                .orElseThrow(() -> new SkinException(SkinException.Reason.SAVED_SKIN_NOT_FOUND, saved.skinId()));
        return CompletableFuture.completedFuture(new Resolved(skin.texture(), "saved:" + skin.name(), List.of()));
    }

    private CompletableFuture<Resolved> resolvePlayer(SkinSource.PlayerName player, SkinModel requestedModel,
                                                      Function<String, SkinTexture> onlineTextures) {
        String label = "player:" + player.name();
        SkinTexture online = onlineTextures == null ? null : onlineTextures.apply(player.name());
        if (online != null && online.signed()) {
            if (requestedModel == null || requestedModel == online.model()) {
                return CompletableFuture.completedFuture(new Resolved(online, label, List.of()));
            }
            return dedupe("remodel:" + online.skinHash().orElse(player.name()) + ":" + requestedModel,
                    () -> remodel(online, requestedModel, label));
        }
        return dedupe("player:" + player.name().toLowerCase(Locale.ROOT) + ":" + requestedModel, () -> {
            ProfileEntry entry = lookupProfile(player.name());
            if (entry.texture() == null) {
                throw new SkinException(SkinException.Reason.NO_SKIN, player.name());
            }
            if (requestedModel == null || requestedModel == entry.texture().model()) {
                return new Resolved(entry.texture(), label, List.of());
            }
            return remodel(entry.texture(), requestedModel, label);
        });
    }

    private ProfileEntry lookupProfile(String name) throws SkinException {
        String key = name.toLowerCase(Locale.ROOT);
        Optional<ProfileEntry> cached = profiles.get(key);
        if (cached.isPresent()) {
            if (cached.get().uuid() == null) {
                throw new SkinException(SkinException.Reason.PLAYER_NOT_FOUND, name);
            }
            debug("Profile cache hit for " + name);
            return cached.get();
        }
        Optional<UUID> uuid = mojang.lookupUuid(name);
        if (uuid.isEmpty()) {
            profiles.put(key, new ProfileEntry(null, null));
            throw new SkinException(SkinException.Reason.PLAYER_NOT_FOUND, name);
        }
        SkinTexture texture = mojang.fetchTextures(uuid.get()).orElse(null);
        ProfileEntry entry = new ProfileEntry(uuid.get(), texture);
        profiles.put(key, entry);
        debug("Looked up profile " + name + " -> " + uuid.get());
        return entry;
    }

    /** Re-signs an existing Mojang texture with a different arm model. */
    private Resolved remodel(SkinTexture texture, SkinModel model, String label) throws SkinException {
        String url = texture.skinUrl()
                .orElseThrow(() -> new SkinException(SkinException.Reason.NO_SKIN, label));
        String key = "url:" + texture.skinHash().orElse(url) + ":" + model.id();
        Optional<SkinTexture> cached = generated.get(key);
        if (cached.isPresent()) {
            return new Resolved(cached.get(), label + " (" + model.id() + ")", List.of());
        }
        SkinTexture result = mineSkin.generateFromUrl(url, model);
        generated.put(key, result);
        List<String> warnings = result.model() == model ? List.of() : List.of("skin-warning.model-not-applied");
        return new Resolved(result, label + " (" + model.id() + ")", warnings);
    }

    private Resolved resolveImage(SkinSource source, byte[] data, SkinModel requestedModel) throws SkinException {
        SkinImage.Validated image = SkinImage.validate(data, settings.maxUploadBytes(), settings.allowLegacySkins());
        SkinModel model = requestedModel != null ? requestedModel : switch (settings.defaultModel()) {
            case AUTO -> image.detectedModel();
            case CLASSIC -> SkinModel.CLASSIC;
            case SLIM -> SkinModel.SLIM;
        };
        List<String> warnings = new ArrayList<>();
        if (image.convertedLegacy()) {
            warnings.add("skin-warning.legacy-converted");
        }
        if (requestedModel != null && requestedModel != image.detectedModel()) {
            warnings.add(requestedModel == SkinModel.SLIM
                    ? "skin-warning.looks-classic" : "skin-warning.looks-slim");
        }
        String key = "png:" + sha256(image.png()) + ":" + model.id();
        Optional<SkinTexture> cached = generated.get(key);
        SkinTexture texture;
        if (cached.isPresent()) {
            debug("Generated skin cache hit for " + source.describe());
            texture = cached.get();
        } else {
            texture = mineSkin.generate(image.png(), model, null);
            generated.put(key, texture);
            debug("Signed " + source.describe() + " through MineSkin");
        }
        if (texture.model() != model) {
            warnings.add("skin-warning.model-not-applied");
        }
        return new Resolved(texture, source.describe(), List.copyOf(warnings));
    }

    private byte[] readUpload(String fileName) throws SkinException {
        Path file = uploadsDirectory.resolve(fileName).normalize();
        if (!file.startsWith(uploadsDirectory) || !Files.isRegularFile(file)) {
            throw new SkinException(SkinException.Reason.FILE_NOT_FOUND, fileName);
        }
        try {
            long size = Files.size(file);
            if (size > settings.maxUploadBytes()) {
                throw new SkinException(SkinException.Reason.TOO_LARGE, (size / 1024) + " KB");
            }
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new SkinException(SkinException.Reason.FILE_NOT_FOUND, fileName + " (" + e.getMessage() + ")", e);
        }
    }

    /** Lists PNG files in the uploads directory (for tab completion). */
    public List<String> listUploads() {
        try (var stream = Files.list(uploadsDirectory)) {
            return stream.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.toLowerCase(Locale.ROOT).endsWith(".png"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    @FunctionalInterface
    private interface Task {
        Resolved run() throws SkinException;
    }

    /** Runs a task on the worker pool, sharing the result between identical concurrent requests. */
    private CompletableFuture<Resolved> dedupe(String key, Task task) {
        return inFlight.computeIfAbsent(key, k -> {
            CompletableFuture<Resolved> future = CompletableFuture.supplyAsync(() -> {
                try {
                    return task.run();
                } catch (SkinException e) {
                    throw new CompletionException(e);
                } catch (RuntimeException e) {
                    throw new CompletionException(new SkinException(SkinException.Reason.NETWORK,
                            e.getClass().getSimpleName() + ": " + e.getMessage(), e));
                }
            }, workers);
            future.whenComplete((r, t) -> inFlight.remove(k));
            return future;
        });
    }

    /** Unwraps the {@link SkinException} from a failed future. */
    public static SkinException unwrap(Throwable throwable) {
        Throwable current = throwable;
        while (current instanceof CompletionException || current instanceof java.util.concurrent.ExecutionException) {
            if (current.getCause() == null) {
                break;
            }
            current = current.getCause();
        }
        if (current instanceof SkinException skinException) {
            return skinException;
        }
        return new SkinException(SkinException.Reason.NETWORK, String.valueOf(current.getMessage()), current);
    }

    public void clearCaches() {
        profiles.clear();
        generated.clear();
    }

    public int cachedProfiles() {
        return profiles.size();
    }

    public int cachedGenerated() {
        return generated.size();
    }

    private void loadCache() {
        if (!persistCache) {
            return;
        }
        try {
            CacheFile file = JsonFiles.read(cacheFile, CACHE_TYPE);
            if (file == null) {
                return;
            }
            if (file.profiles() != null) {
                file.profiles().forEach(e -> profiles.restore(e.key(), e.value(), e.expiresAt()));
            }
            if (file.generated() != null) {
                file.generated().forEach(e -> generated.restore(e.key(), e.value(), e.expiresAt()));
            }
        } catch (IOException | RuntimeException e) {
            logger.log(Level.WARNING, "Ignoring unreadable skin cache " + cacheFile, e);
        }
    }

    private void saveCache() {
        if (!persistCache) {
            return;
        }
        List<CacheFile.Entry<ProfileEntry>> profileEntries = profiles.snapshot().stream()
                .map(s -> new CacheFile.Entry<>(s.key(), s.value(), s.expiresAt())).toList();
        List<CacheFile.Entry<SkinTexture>> generatedEntries = generated.snapshot().stream()
                .map(s -> new CacheFile.Entry<>(s.key(), s.value(), s.expiresAt())).toList();
        try {
            JsonFiles.write(cacheFile, new CacheFile(profileEntries, generatedEntries), false);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not save skin cache", e);
        }
    }

    /** Stops the worker threads and persists the caches. */
    public void shutdown() {
        workers.shutdown();
        try {
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException e) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
        saveCache();
    }

    private void debug(String message) {
        if (debug) {
            logger.info("[debug] " + message);
        }
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
