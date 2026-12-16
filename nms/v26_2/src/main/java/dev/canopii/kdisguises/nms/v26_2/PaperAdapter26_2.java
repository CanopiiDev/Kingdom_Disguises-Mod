package dev.canopii.kdisguises.nms.v26_2;

import com.mojang.authlib.GameProfile;
import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import dev.canopii.kdisguises.model.SkinTexture;
import dev.canopii.kdisguises.nms.ProfileOverride;
import dev.canopii.kdisguises.nms.ProfileOverrideProvider;
import dev.canopii.kdisguises.nms.VersionAdapter;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Version adapter for Paper 26.2 (authlib 9: immutable {@link GameProfile} record).
 */
public final class PaperAdapter26_2 implements VersionAdapter {

    private static final String HANDLER_NAME = "kdisguises_profile";
    private static final String PACKET_HANDLER = "packet_handler";

    private final Plugin plugin;
    private final ProfileOverrideProvider provider;
    private final AtomicBoolean rewriteErrorLogged = new AtomicBoolean();
    private final Method refreshPlayer;

    public PaperAdapter26_2(Plugin plugin, ProfileOverrideProvider provider) {
        this.plugin = plugin;
        this.provider = provider;
        this.refreshPlayer = findRefreshMethod(plugin);
    }

    @Override
    public String id() {
        return "26.2";
    }

    @Override
    public boolean supportsProfileRewriting() {
        return true;
    }

    @Override
    public void inject(Player viewer) {
        Channel channel = channel(viewer);
        if (channel == null) {
            return;
        }
        UUID viewerId = viewer.getUniqueId();
        channel.eventLoop().execute(() -> {
            ChannelPipeline pipeline = channel.pipeline();
            if (!channel.isOpen() || pipeline.get(HANDLER_NAME) != null) {
                return;
            }
            Handler handler = new Handler(viewerId);
            if (pipeline.get(PACKET_HANDLER) != null) {
                pipeline.addBefore(PACKET_HANDLER, HANDLER_NAME, handler);
            } else {
                pipeline.addLast(HANDLER_NAME, handler);
            }
        });
    }

    @Override
    public void uninject(Player viewer) {
        Channel channel = channel(viewer);
        if (channel == null) {
            return;
        }
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(HANDLER_NAME) != null) {
                channel.pipeline().remove(HANDLER_NAME);
            }
        });
    }

    @Override
    public boolean refreshSelf(Player player) {
        if (refreshPlayer == null || !player.isOnline()) {
            return false;
        }
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        if (handle.connection == null) {
            return false;
        }
        handle.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(handle.getUUID())));
        handle.connection.send(ClientboundPlayerInfoUpdatePacket.createSinglePlayerInitializing(handle, true));
        try {
            refreshPlayer.invoke(player);
            return true;
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().log(Level.WARNING, "Could not refresh " + player.getName() + "'s own view", e);
            return false;
        }
    }

    private static Method findRefreshMethod(Plugin plugin) {
        try {
            Method method = CraftPlayer.class.getDeclaredMethod("refreshPlayer");
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("CraftPlayer#refreshPlayer is unavailable; players will not see their own "
                    + "disguised skin until they respawn or change worlds.");
            return null;
        }
    }

    private static Channel channel(Player player) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        if (handle.connection == null || handle.connection.connection == null) {
            return null;
        }
        return handle.connection.connection.channel;
    }

    /** Rewrites a packet for one viewer. Returns the original instance when nothing changed. */
    Object rewrite(Object msg, UUID viewer) {
        if (msg instanceof ClientboundPlayerInfoUpdatePacket packet) {
            return rewriteInfo(packet, viewer);
        }
        if (msg instanceof ClientboundBundlePacket bundle) {
            List<Packet<? super ClientGamePacketListener>> rewritten = new ArrayList<>();
            boolean changed = false;
            for (Packet<? super ClientGamePacketListener> sub : bundle.subPackets()) {
                if (sub instanceof ClientboundPlayerInfoUpdatePacket info) {
                    ClientboundPlayerInfoUpdatePacket result = rewriteInfo(info, viewer);
                    changed |= result != info;
                    rewritten.add(result);
                } else {
                    rewritten.add(sub);
                }
            }
            return changed ? new ClientboundBundlePacket(rewritten) : bundle;
        }
        return msg;
    }

    private ClientboundPlayerInfoUpdatePacket rewriteInfo(ClientboundPlayerInfoUpdatePacket packet, UUID viewer) {
        if (!packet.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) {
            return packet;
        }
        List<ClientboundPlayerInfoUpdatePacket.Entry> entries = packet.entries();
        List<ClientboundPlayerInfoUpdatePacket.Entry> rewritten = null;
        for (int i = 0; i < entries.size(); i++) {
            ClientboundPlayerInfoUpdatePacket.Entry entry = entries.get(i);
            ProfileOverride override = entry.profile() == null ? null : provider.lookup(entry.profileId(), viewer);
            if (override == null) {
                continue;
            }
            if (rewritten == null) {
                rewritten = new ArrayList<>(entries);
            }
            rewritten.set(i, new ClientboundPlayerInfoUpdatePacket.Entry(entry.profileId(),
                    rewriteProfile(entry.profile(), override), entry.listed(), entry.latency(), entry.gameMode(),
                    entry.displayName(), entry.showHat(), entry.listOrder(), entry.chatSession()));
        }
        return rewritten == null ? packet : new ClientboundPlayerInfoUpdatePacket(packet.actions(), rewritten);
    }

    static GameProfile rewriteProfile(GameProfile original, ProfileOverride override) {
        Multimap<String, Property> properties = LinkedHashMultimap.create();
        for (Map.Entry<String, Property> property : original.properties().entries()) {
            if (override.replaceTextures() && property.getKey().equals("textures")) {
                continue;
            }
            properties.put(property.getKey(), property.getValue());
        }
        if (override.replaceTextures() && override.texture() != null) {
            SkinTexture texture = override.texture();
            properties.put("textures", new Property("textures", texture.value(), texture.signature()));
        }
        return new GameProfile(original.id(), override.name(), new PropertyMap(properties));
    }

    private final class Handler extends ChannelDuplexHandler {
        private final UUID viewer;

        private Handler(UUID viewer) {
            this.viewer = viewer;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            Object out = msg;
            try {
                out = rewrite(msg, viewer);
            } catch (Throwable t) {
                if (rewriteErrorLogged.compareAndSet(false, true)) {
                    plugin.getLogger().log(Level.SEVERE, "Failed to rewrite a player-info packet; sending it "
                            + "unmodified (further errors are suppressed)", t);
                }
            }
            super.write(ctx, out, promise);
        }
    }
}
