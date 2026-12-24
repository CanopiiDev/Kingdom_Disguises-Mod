package dev.canopii.kingdomnpcs.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import dev.canopii.kingdomnpcs.storage.AtomicFiles;
import dev.canopii.kingdomnpcs.storage.IoExecutor;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Stores NPC definitions in {@code npcs.json} (atomic writes, previous version kept as .bak). */
public final class NpcStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type LIST = new TypeToken<List<Dto>>() { }.getType();

    private final Path file;
    private final IoExecutor io;
    private final Logger logger;

    public NpcStore(Path file, IoExecutor io, Logger logger) {
        this.file = file;
        this.io = io;
        this.logger = logger;
    }

    public List<Npc> load() {
        List<Npc> result = new ArrayList<>();
        Path source = file;
        for (int attempt = 0; attempt < 2; attempt++) {
            if (!Files.exists(source)) {
                source = AtomicFiles.backupOf(file);
                continue;
            }
            try {
                List<Dto> dtos = GSON.fromJson(Files.readString(source, StandardCharsets.UTF_8), LIST);
                if (dtos != null) {
                    for (Dto dto : dtos) {
                        try {
                            result.add(dto.toNpc());
                        } catch (RuntimeException e) {
                            logger.warning("Skipping invalid NPC entry " + dto.name + ": " + e.getMessage());
                        }
                    }
                }
                return result;
            } catch (IOException | JsonParseException e) {
                logger.log(Level.SEVERE, "Could not read " + source + "; trying the backup", e);
                source = AtomicFiles.backupOf(file);
            }
        }
        return result;
    }

    public void saveAsync(List<Npc> npcs) {
        String json = serialise(npcs);
        io.run(() -> AtomicFiles.write(file, json.getBytes(StandardCharsets.UTF_8), true));
    }

    public void saveSync(List<Npc> npcs) {
        try {
            AtomicFiles.write(file, serialise(npcs).getBytes(StandardCharsets.UTF_8), true);
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not save NPCs", e);
        }
    }

    static String serialise(List<Npc> npcs) {
        List<Dto> dtos = new ArrayList<>();
        for (Npc npc : npcs) {
            dtos.add(Dto.of(npc));
        }
        return GSON.toJson(dtos, LIST);
    }

    static List<Npc> parse(String json) {
        List<Dto> dtos = GSON.fromJson(json, LIST);
        List<Npc> list = new ArrayList<>();
        if (dtos != null) {
            for (Dto dto : dtos) {
                list.add(dto.toNpc());
            }
        }
        return list;
    }

    /** JSON shape of one NPC. */
    static final class Dto {
        String name;
        String profileId;
        String skinType;
        String skinSource;
        String skinValue;
        String skinSignature;
        String world;
        double x;
        double y;
        double z;
        float yaw;
        float pitch;
        Map<String, String> equipment;
        boolean nametag;
        boolean lookClose;
        String pose;
        boolean sitting;
        boolean leftHanded;
        String clickSequence;
        boolean hidden;

        static Dto of(Npc npc) {
            Dto dto = new Dto();
            dto.name = npc.name();
            dto.profileId = npc.profileId().toString();
            dto.skinType = npc.skin().type().name();
            dto.skinSource = npc.skin().source();
            dto.skinValue = npc.skin().value();
            dto.skinSignature = npc.skin().signature();
            dto.world = npc.world();
            dto.x = npc.x();
            dto.y = npc.y();
            dto.z = npc.z();
            dto.yaw = npc.yaw();
            dto.pitch = npc.pitch();
            dto.equipment = new LinkedHashMap<>();
            npc.equipment().forEach((slot, bytes) -> {
                if (!Items.isEmpty(bytes)) {
                    dto.equipment.put(slot.name(), Items.toBase64(bytes));
                }
            });
            dto.nametag = npc.nametag();
            dto.lookClose = npc.lookClose();
            dto.pose = npc.pose().name();
            dto.sitting = npc.sitting();
            dto.leftHanded = npc.leftHanded();
            dto.clickSequence = npc.clickSequence();
            dto.hidden = npc.hidden();
            return dto;
        }

        Npc toNpc() {
            NpcSkin.Type type = NpcSkin.Type.valueOf(skinType == null ? "STEVE" : skinType);
            NpcSkin skin = switch (type) {
                case STEVE -> NpcSkin.STEVE;
                case ALEX -> NpcSkin.ALEX;
                case DEFAULT -> NpcSkin.defaultSkin(new NpcSkin(type, skinSource, null, null).defaultIndex());
                case TEXTURE -> NpcSkin.texture(skinSource, skinValue, skinSignature);
            };
            UUID uuid = profileId == null ? DefaultSkins.uuidFor(skin) : UUID.fromString(profileId);
            if (!DefaultSkins.matches(uuid, skin)) {
                uuid = DefaultSkins.uuidFor(skin);
            }
            Npc npc = new Npc(name, uuid, skin, world, x, y, z, yaw, pitch);
            if (equipment != null) {
                equipment.forEach((slot, data) -> npc.equipment().put(NpcSlot.valueOf(slot), Items.fromBase64(data)));
            }
            npc.nametag(nametag);
            npc.lookClose(lookClose);
            npc.pose(pose == null ? NpcPose.STANDING : NpcPose.valueOf(pose));
            npc.sitting(sitting);
            npc.leftHanded(leftHanded);
            npc.clickSequence(clickSequence);
            npc.hidden(hidden);
            return npc;
        }
    }
}
