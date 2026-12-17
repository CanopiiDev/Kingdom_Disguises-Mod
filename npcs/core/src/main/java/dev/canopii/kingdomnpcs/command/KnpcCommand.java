package dev.canopii.kingdomnpcs.command;

import dev.canopii.kingdomnpcs.KingdomNPCsPlugin;
import dev.canopii.kingdomnpcs.animation.Animations;
import dev.canopii.kingdomnpcs.capture.RecordingSession;
import dev.canopii.kingdomnpcs.editor.EditorSession;
import dev.canopii.kingdomnpcs.editor.RecordingEdits;
import dev.canopii.kingdomnpcs.movement.MoveDriver;
import dev.canopii.kingdomnpcs.movement.Pathfinder;
import dev.canopii.kingdomnpcs.npc.Items;
import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.Npc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.npc.NpcPose;
import dev.canopii.kingdomnpcs.npc.NpcSkin;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.playback.PlaybackDriver;
import dev.canopii.kingdomnpcs.playback.PlaybackOptions;
import dev.canopii.kingdomnpcs.playback.PlaybackReport;
import dev.canopii.kingdomnpcs.playback.WorldMode;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.scene.Scene;
import dev.canopii.kingdomnpcs.scene.SceneManager;
import dev.canopii.kingdomnpcs.sequence.Durations;
import dev.canopii.kingdomnpcs.sequence.SequenceException;
import dev.canopii.kingdomnpcs.sequence.SequenceRunner;
import dev.canopii.kingdomnpcs.storage.RecordingStore;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** /knpc: every KingdomNPCs command. */
public final class KnpcCommand implements BasicCommand {

    private static final String P_NPC = "kingdomnpcs.npc";
    private static final String P_RECORD = "kingdomnpcs.record";
    private static final String P_RECORDINGS = "kingdomnpcs.recordings";
    private static final String P_PLAY = "kingdomnpcs.play";
    private static final String P_EDIT = "kingdomnpcs.edit";
    private static final String P_SCENE = "kingdomnpcs.scene";
    private static final String P_SEQUENCE = "kingdomnpcs.sequence";
    private static final String P_ADMIN = "kingdomnpcs.admin";

    /** Thrown to end a command with an error message. */
    private static final class Fail extends RuntimeException {
        Fail(String message) {
            super(message, null, false, false);
        }
    }

    private final KingdomNPCsPlugin plugin;
    private final Executor main;

    public KnpcCommand(KingdomNPCsPlugin plugin, Executor main) {
        this.plugin = plugin;
        this.main = main;
    }

    // ------------------------------------------------------------------ output

    private static void info(CommandSender to, String text) {
        to.sendMessage(Component.text("[KNPC] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.GRAY)));
    }

    private static void ok(CommandSender to, String text) {
        to.sendMessage(Component.text("[KNPC] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.GREEN)));
    }

    private static void error(CommandSender to, String text) {
        to.sendMessage(Component.text("[KNPC] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.RED)));
    }

    private static void line(CommandSender to, String text) {
        to.sendMessage(Component.text("  " + text, NamedTextColor.WHITE));
    }

    // ------------------------------------------------------------------ argument helpers

    private static String arg(String[] a, int i, String usage) {
        if (i >= a.length) {
            throw new Fail("Usage: /knpc " + usage);
        }
        return a[i];
    }

    private static int ticks(String text) {
        try {
            return Durations.parseTicks(text);
        } catch (IllegalArgumentException e) {
            throw new Fail(e.getMessage());
        }
    }

    private static double number(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new Fail("'" + text + "' is not a number");
        }
    }

    private static boolean onOff(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "on", "true", "yes" -> true;
            case "off", "false", "no" -> false;
            default -> throw new Fail("Use on or off");
        };
    }

    private static Player player(CommandSender sender) {
        if (sender instanceof Player p) {
            return p;
        }
        throw new Fail("Only players can use this");
    }

    private static void need(CommandSender sender, String permission) {
        if (!sender.hasPermission(permission) && !sender.hasPermission(P_ADMIN)) {
            throw new Fail("You do not have permission (" + permission + ")");
        }
    }

    private LiveNpc npc(String name) {
        LiveNpc npc = plugin.npcs().get(name);
        if (npc == null) {
            throw new Fail("No NPC named '" + name + "'");
        }
        return npc;
    }

    private static String recordingName(String name) {
        String key = RecordingStore.normalise(name);
        if (!RecordingStore.validName(key)) {
            throw new Fail("Recording names use a-z, 0-9, _ and - (max 48)");
        }
        return key;
    }

    /** Runs {@code then} on the main thread with the result, reporting failures to the sender. */
    private <T> void async(CommandSender sender, CompletableFuture<T> future, Consumer<T> then) {
        future.whenCompleteAsync((value, failure) -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                error(sender, cause.getMessage() == null ? cause.toString() : cause.getMessage());
                return;
            }
            try {
                then.accept(value);
            } catch (Fail e) {
                error(sender, e.getMessage());
            } catch (RuntimeException e) {
                error(sender, e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, main);
    }

    // ------------------------------------------------------------------ dispatch

    @Override
    public boolean canUse(CommandSender sender) {
        return sender.hasPermission(P_ADMIN) || sender.hasPermission(P_NPC) || sender.hasPermission(P_RECORD)
                || sender.hasPermission(P_PLAY) || sender.hasPermission(P_EDIT) || sender.hasPermission(P_SCENE)
                || sender.hasPermission(P_SEQUENCE) || sender.hasPermission(P_RECORDINGS);
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        try {
            if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
                help(sender, args.length > 1 ? args[1] : "");
                return;
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            String[] rest = Arrays.copyOfRange(args, 1, args.length);
            switch (sub) {
                case "create" -> create(sender, rest);
                case "remove", "delete" -> remove(sender, rest);
                case "list" -> list(sender);
                case "info" -> npcInfo(sender, rest);
                case "tphere", "movehere" -> tphere(sender, rest);
                case "tp", "goto" -> tp(sender, rest);
                case "skin" -> skin(sender, rest);
                case "equip" -> equip(sender, rest);
                case "nametag" -> toggle(sender, rest, "nametag", (n, v) -> n.definition().nametag(v), true);
                case "lookclose" -> toggle(sender, rest, "lookclose", (n, v) -> n.definition().lookClose(v), false);
                case "lefthanded" -> toggle(sender, rest, "lefthanded", (n, v) -> n.definition().leftHanded(v), true);
                case "pose" -> pose(sender, rest);
                case "click" -> click(sender, rest);
                case "reset" -> reset(sender, rest);
                case "move", "walk" -> move(sender, rest);
                case "anim", "animate" -> anim(sender, rest);
                case "look" -> look(sender, rest);
                case "rec", "record", "recording" -> rec(sender, rest);
                case "play" -> play(sender, rest);
                case "pause" -> pauseResume(sender, rest, true);
                case "resume" -> pauseResume(sender, rest, false);
                case "stop" -> stop(sender, rest);
                case "report" -> report(sender, rest);
                case "edit" -> edit(sender, rest);
                case "scene" -> scene(sender, rest);
                case "seq", "sequence" -> sequence(sender, rest);
                case "flag" -> flag(sender, rest);
                case "reload" -> {
                    need(sender, P_ADMIN);
                    List<String> problems = plugin.reload();
                    ok(sender, "Reloaded config.yml, sequences.yml, animations.yml and scenes.yml"
                            + (problems.isEmpty() ? "" : " with " + problems.size() + " problem(s):"));
                    problems.forEach(p -> line(sender, p));
                }
                default -> throw new Fail("Unknown subcommand '" + sub + "'. Try /knpc help");
            }
        } catch (Fail e) {
            error(sender, e.getMessage());
        } catch (SequenceException | IllegalArgumentException | IllegalStateException e) {
            error(sender, e.getMessage());
        }
    }

    private void help(CommandSender sender, String topic) {
        info(sender, "KingdomNPCs commands (times: 40 = ticks, 2s, 1.5s, 1m)");
        switch (topic.toLowerCase(Locale.ROOT)) {
            case "rec", "record" -> {
                line(sender, "/knpc rec start <name> [interval] [notes...]  - record yourself");
                line(sender, "/knpc rec pause | resume | stop | cancel");
                line(sender, "/knpc rec list | info <name> | delete <name> | rename <old> <new> | duplicate <src> <new>");
                line(sender, "/knpc rec preview <name> [speed] | rec stoppreview");
            }
            case "play" -> {
                line(sender, "/knpc play <npc> <recording> [speed x] [from t] [to t] [world real|visual|none]");
                line(sender, "      [loop] [return] [drops] [offset dx dy dz] [here]");
                line(sender, "/knpc pause|resume|stop <npc|all>   /knpc report <npc>");
            }
            case "edit" -> {
                line(sender, "/knpc edit open <recording> | info | close | undo | redo | save [name]");
                line(sender, "/knpc edit trim <from> <to> | cut <from> <to> | pause <at> <length>");
                line(sender, "/knpc edit speed <factor> [from to] | shift <from> <to> <delta> [action type]");
                line(sender, "/knpc edit split <at> <second-name> | merge <other> [gap] | replace <from> <to> <other>");
                line(sender, "/knpc edit preview [speed] [from]");
            }
            case "scene" -> {
                line(sender, "/knpc scene create|delete|info <name> | list");
                line(sender, "/knpc scene add <scene> <npc> <recording> [offset t] [speed x] [world mode]");
                line(sender, "/knpc scene removetrack <scene> <number> | loop <scene> on|off");
                line(sender, "/knpc scene play|pause|resume|stop <name>");
            }
            case "seq", "sequence" -> {
                line(sender, "/knpc seq list | run <npc> <sequence> | exec <npc> <script> | stop <npc> | status");
                line(sender, "/knpc flag set|unset <name> | flag list");
            }
            default -> {
                line(sender, "/knpc create <name> [skin]   skins: steve, alex, kdis:<id>, player:<name>, mojang:<name>, recording:<name>");
                line(sender, "/knpc remove|info|tphere|tp|reset <npc>   /knpc list");
                line(sender, "/knpc skin <npc> <skin> | equip <npc> <slot|all> [item|hand|none]");
                line(sender, "/knpc nametag|lookclose|lefthanded <npc> on|off | pose <npc> <pose>");
                line(sender, "/knpc click <npc> <sequence|script|none>");
                line(sender, "/knpc move <npc> <x y z|here|@npc> [walk|run|sneak] | anim <npc> <name> [time] | look <npc> here|reset");
                line(sender, "/knpc help rec|play|edit|scene|seq   /knpc reload");
            }
        }
    }

    // ------------------------------------------------------------------ NPCs

    private void create(CommandSender sender, String[] a) {
        need(sender, P_NPC);
        Player player = player(sender);
        String name = Npc.normalise(arg(a, 0, "create <name> [skin]"));
        if (!Npc.validName(name)) {
            throw new Fail("NPC names use a-z, 0-9, _ and - (max 32)");
        }
        if (plugin.npcs().get(name) != null) {
            throw new Fail("NPC " + name + " already exists");
        }
        Location location = player.getLocation();
        if (a.length < 2) {
            plugin.npcs().create(name, location, NpcSkin.STEVE);
            ok(sender, "Created NPC " + name + " (Steve skin)");
            return;
        }
        String spec = a[1];
        info(sender, "Resolving skin " + spec + "...");
        async(sender, plugin.skins().resolve(spec), skin -> {
            if (plugin.npcs().get(name) != null) {
                throw new Fail("NPC " + name + " already exists");
            }
            plugin.npcs().create(name, location, skin);
            ok(sender, "Created NPC " + name + " with skin " + skin.source());
        });
    }

    private void remove(CommandSender sender, String[] a) {
        need(sender, P_NPC);
        LiveNpc npc = npc(arg(a, 0, "remove <npc>"));
        plugin.sequences().stop(npc.name());
        plugin.npcs().remove(npc);
        ok(sender, "Removed NPC " + npc.name());
    }

    private void list(CommandSender sender) {
        List<String> names = plugin.npcs().names();
        info(sender, names.size() + " NPC(s)");
        for (String name : names) {
            LiveNpc npc = plugin.npcs().get(name);
            line(sender, name + " @ " + npc.definition().world() + " " + fmt(npc.definition().x()) + " "
                    + fmt(npc.definition().y()) + " " + fmt(npc.definition().z())
                    + (npc.driver() != null ? "  [" + npc.driver().describe() + "]" : ""));
        }
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private void npcInfo(CommandSender sender, String[] a) {
        LiveNpc npc = npc(arg(a, 0, "info <npc>"));
        Npc d = npc.definition();
        info(sender, "NPC " + d.name());
        line(sender, "Skin: " + d.skin().source() + "   Nametag: " + d.nametag() + "   Look close: " + d.lookClose()
                + "   Left-handed: " + d.leftHanded());
        line(sender, "Home: " + d.world() + " " + fmt(d.x()) + " " + fmt(d.y()) + " " + fmt(d.z()) + "  pose "
                + d.pose().name().toLowerCase(Locale.ROOT) + (d.sitting() ? " (sitting)" : ""));
        Location now = npc.location();
        line(sender, "Now: " + (now.getWorld() == null ? "?" : now.getWorld().getName()) + " " + fmt(now.getX()) + " "
                + fmt(now.getY()) + " " + fmt(now.getZ()) + "   viewers: " + npc.viewerCount());
        line(sender, "Equipment: " + d.equipment().entrySet().stream()
                .filter(e -> !Items.isEmpty(e.getValue()))
                .map(e -> e.getKey().name().toLowerCase(Locale.ROOT) + "=" + Items.describe(e.getValue()))
                .collect(Collectors.joining(", ")));
        line(sender, "Click: " + (d.clickSequence() == null ? "none" : d.clickSequence()));
        line(sender, "Activity: " + (npc.driver() == null ? "idle" : npc.driver().describe())
                + npc.overlays().stream().map(o -> " + " + o.describe()).collect(Collectors.joining()));
        SequenceRunner runner = plugin.sequences().runner(npc.name());
        if (runner != null) {
            line(sender, "Sequence: " + runner);
        }
    }

    private void tphere(CommandSender sender, String[] a) {
        need(sender, P_NPC);
        Player player = player(sender);
        LiveNpc npc = npc(arg(a, 0, "tphere <npc>"));
        Location l = player.getLocation();
        npc.stopDriver(NpcDriver.StopReason.STOPPED);
        npc.definition().location(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
        npc.resetToIdle();
        plugin.npcs().save();
        plugin.npcs().updateVisibility(npc);
        ok(sender, "Moved " + npc.name() + " to you");
    }

    private void tp(CommandSender sender, String[] a) {
        Player player = player(sender);
        LiveNpc npc = npc(arg(a, 0, "tp <npc>"));
        Location l = npc.location();
        if (l.getWorld() == null) {
            throw new Fail("The NPC's world is not loaded");
        }
        player.teleportAsync(l);
    }

    private void skin(CommandSender sender, String[] a) {
        need(sender, P_NPC);
        LiveNpc npc = npc(arg(a, 0, "skin <npc> <skin>"));
        String spec = arg(a, 1, "skin <npc> <steve|alex|kdis:<id>|player:<name>|mojang:<name>|recording:<name>>");
        info(sender, "Resolving skin " + spec + "...");
        async(sender, plugin.skins().resolve(spec), skin -> {
            if (npc.removed()) {
                throw new Fail("The NPC was removed");
            }
            plugin.npcs().changeSkin(npc, skin);
            ok(sender, "Skin of " + npc.name() + " set to " + skin.source());
        });
    }

    private void equip(CommandSender sender, String[] a) {
        need(sender, P_NPC);
        LiveNpc npc = npc(arg(a, 0, "equip <npc> <slot|all> [item|hand|none]"));
        String slotName = arg(a, 1, "equip <npc> <slot|all> [item|hand|none]");
        Npc d = npc.definition();
        if (slotName.equalsIgnoreCase("all") || slotName.equalsIgnoreCase("copy")) {
            Player player = player(sender);
            PlayerInventory inv = player.getInventory();
            d.equipment().put(NpcSlot.MAIN_HAND, Items.toBytes(inv.getItemInMainHand()));
            d.equipment().put(NpcSlot.OFF_HAND, Items.toBytes(inv.getItemInOffHand()));
            d.equipment().put(NpcSlot.HEAD, Items.toBytes(inv.getHelmet()));
            d.equipment().put(NpcSlot.CHEST, Items.toBytes(inv.getChestplate()));
            d.equipment().put(NpcSlot.LEGS, Items.toBytes(inv.getLeggings()));
            d.equipment().put(NpcSlot.FEET, Items.toBytes(inv.getBoots()));
        } else {
            NpcSlot slot = NpcSlot.parse(slotName);
            if (slot == null) {
                throw new Fail("Unknown slot (hand, offhand, head, chest, legs, feet, all)");
            }
            String what = a.length > 2 ? a[2] : "hand";
            ItemStack item;
            if (what.equalsIgnoreCase("hand")) {
                item = player(sender).getInventory().getItemInMainHand();
            } else if (what.equalsIgnoreCase("none") || what.equalsIgnoreCase("air")) {
                item = ItemStack.empty();
            } else {
                Material material = Material.matchMaterial(what);
                if (material == null || !material.isItem()) {
                    throw new Fail("Unknown item " + what);
                }
                item = new ItemStack(material);
            }
            d.equipment().put(slot, Items.toBytes(item));
        }
        if (npc.idle()) {
            npc.resetToIdle();
        }
        plugin.npcs().save();
        ok(sender, "Equipment of " + npc.name() + " updated");
    }

    private interface Setter {
        void set(LiveNpc npc, boolean value);
    }

    private void toggle(CommandSender sender, String[] a, String what, Setter setter, boolean respawn) {
        need(sender, P_NPC);
        LiveNpc npc = npc(arg(a, 0, what + " <npc> on|off"));
        boolean value = onOff(arg(a, 1, what + " <npc> on|off"));
        setter.set(npc, value);
        if (respawn) {
            npc.respawn();
            plugin.npcs().refreshVisibility();
        }
        plugin.npcs().save();
        ok(sender, what + " of " + npc.name() + " " + (value ? "on" : "off"));
    }

    private void pose(CommandSender sender, String[] a) {
        need(sender, P_NPC);
        LiveNpc npc = npc(arg(a, 0, "pose <npc> <standing|crouching|sleeping|swimming|sitting>"));
        String pose = arg(a, 1, "pose <npc> <standing|crouching|sleeping|swimming|sitting>").toLowerCase(Locale.ROOT);
        Npc d = npc.definition();
        switch (pose) {
            case "sitting", "sit" -> {
                d.pose(NpcPose.STANDING);
                d.sitting(true);
            }
            case "standing", "stand" -> {
                d.pose(NpcPose.STANDING);
                d.sitting(false);
            }
            case "crouching", "sneaking" -> {
                d.pose(NpcPose.CROUCHING);
                d.sitting(false);
            }
            case "sleeping", "lying" -> {
                d.pose(NpcPose.SLEEPING);
                d.sitting(false);
            }
            case "swimming" -> {
                d.pose(NpcPose.SWIMMING);
                d.sitting(false);
            }
            default -> throw new Fail("Unknown pose " + pose);
        }
        if (npc.idle()) {
            npc.resetToIdle();
        }
        plugin.npcs().save();
        ok(sender, "Pose of " + npc.name() + " set to " + pose);
    }

    private void click(CommandSender sender, String[] a) {
        need(sender, P_NPC);
        need(sender, P_SEQUENCE);
        LiveNpc npc = npc(arg(a, 0, "click <npc> <sequence|script|none>"));
        String action = String.join(" ", Arrays.copyOfRange(a, 1, a.length)).trim();
        if (action.isEmpty() || action.equalsIgnoreCase("none")) {
            npc.definition().clickSequence(null);
            ok(sender, "Click action of " + npc.name() + " removed");
        } else {
            if (plugin.sequences().sequenceNames().stream().noneMatch(action::equalsIgnoreCase)) {
                dev.canopii.kingdomnpcs.sequence.SequenceParser.parse(action); // validate inline scripts
            }
            npc.definition().clickSequence(action);
            ok(sender, "Click action of " + npc.name() + " set");
        }
        plugin.npcs().save();
    }

    private void reset(CommandSender sender, String[] a) {
        need(sender, P_PLAY);
        LiveNpc npc = npc(arg(a, 0, "reset <npc>"));
        plugin.sequences().stop(npc.name());
        npc.stopDriver(NpcDriver.StopReason.STOPPED);
        npc.stopOverlays(NpcDriver.StopReason.STOPPED);
        npc.resetToIdle();
        ok(sender, npc.name() + " is back at its home position");
    }

    private void move(CommandSender sender, String[] a) {
        need(sender, P_PLAY);
        LiveNpc npc = npc(arg(a, 0, "move <npc> <x y z|here|@npc> [walk|run|sneak]"));
        String first = arg(a, 1, "move <npc> <x y z|here|@npc> [walk|run|sneak]");
        Location target;
        int next;
        if (first.equalsIgnoreCase("here")) {
            target = player(sender).getLocation();
            next = 2;
        } else if (first.startsWith("@")) {
            target = npc(first.substring(1)).location();
            next = 2;
        } else {
            target = new Location(npc.state().world, number(first), number(arg(a, 2, "move <npc> <x> <y> <z>")),
                    number(arg(a, 3, "move <npc> <x> <y> <z>")));
            next = 4;
        }
        MoveDriver.Gait gait = a.length > next ? MoveDriver.Gait.parse(a[next]) : MoveDriver.Gait.WALK;
        if (target.getWorld() == null || !target.getWorld().equals(npc.state().world)) {
            throw new Fail("The target is in another world");
        }
        if (target.distanceSquared(npc.location()) > 128 * 128) {
            throw new Fail("The target is more than 128 blocks away");
        }
        List<Pathfinder.Point> path = new Pathfinder(npc.state().world, plugin.settings().sequences().pathNodes())
                .find(npc.state().x, npc.state().y, npc.state().z, target.getX(), target.getY(), target.getZ());
        if (path == null || path.isEmpty()) {
            throw new Fail("No path found");
        }
        npc.drive(new MoveDriver(path, gait, null));
        ok(sender, npc.name() + " is walking (" + path.size() + " waypoints)");
    }

    private void anim(CommandSender sender, String[] a) {
        need(sender, P_PLAY);
        LiveNpc npc = npc(arg(a, 0, "anim <npc> <name> [time]"));
        String name = arg(a, 1, "anim <npc> <" + String.join("|", Animations.BUILT_IN) + ">").toLowerCase(Locale.ROOT);
        if (!Animations.isBuiltIn(name) || plugin.sequences().animationNames().indexOf(name) >= Animations.BUILT_IN.size()) {
            // Custom animation (animations.yml): run it as a sequence.
            if (plugin.sequences().animationNames().contains(name) && !Animations.isBuiltIn(name)) {
                plugin.sequences().runScript(npc, "animate " + name, sender instanceof Player p ? p : null);
                ok(sender, npc.name() + ": " + name);
                return;
            }
        }
        int t = a.length > 2 ? ticks(a[2]) : 0;
        Location target = sender instanceof Player p ? p.getEyeLocation() : null;
        npc.addOverlay(plugin.animations().create(name, t, target));
        ok(sender, npc.name() + ": " + name);
    }

    private void look(CommandSender sender, String[] a) {
        need(sender, P_PLAY);
        LiveNpc npc = npc(arg(a, 0, "look <npc> here|reset"));
        String what = arg(a, 1, "look <npc> here|reset");
        if (what.equalsIgnoreCase("reset")) {
            npc.state().yaw = npc.definition().yaw();
            npc.state().headYaw = npc.state().yaw;
            npc.state().pitch = npc.definition().pitch();
        } else if (what.equalsIgnoreCase("here")) {
            Location eye = player(sender).getEyeLocation();
            double dx = eye.getX() - npc.state().x;
            double dy = eye.getY() - (npc.state().y + 1.62);
            double dz = eye.getZ() - npc.state().z;
            npc.state().yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            npc.state().headYaw = npc.state().yaw;
            npc.state().pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        } else {
            throw new Fail("Usage: /knpc look <npc> here|reset");
        }
        ok(sender, npc.name() + " turned");
    }

    // ------------------------------------------------------------------ recordings

    private void rec(CommandSender sender, String[] a) {
        String sub = arg(a, 0, "rec start|pause|resume|stop|cancel|list|info|delete|rename|duplicate|preview").toLowerCase(Locale.ROOT);
        switch (sub) {
            case "start" -> {
                need(sender, P_RECORD);
                Player player = player(sender);
                String name = recordingName(arg(a, 1, "rec start <name> [interval] [notes...]"));
                int interval = plugin.recorder().settings().defaultInterval();
                int notesFrom = 2;
                if (a.length > 2 && a[2].matches("\\d+")) {
                    interval = Integer.parseInt(a[2]);
                    notesFrom = 3;
                    if (interval < 1 || interval > 20) {
                        throw new Fail("Interval must be 1..20 ticks");
                    }
                }
                if (plugin.recordings().exists(name)) {
                    throw new Fail("A recording named " + name + " already exists (delete or rename it first)");
                }
                String notes = String.join(" ", Arrays.copyOfRange(a, Math.min(notesFrom, a.length), a.length));
                plugin.recorder().start(player, name, interval, notes);
                ok(sender, "Recording " + name + " started (every " + interval + " tick" + (interval == 1 ? "" : "s")
                        + "). /knpc rec stop to save");
            }
            case "pause" -> {
                plugin.recorder().pause(player(sender));
                ok(sender, "Recording paused");
            }
            case "resume" -> {
                plugin.recorder().resume(player(sender));
                ok(sender, "Recording resumed (the jump is marked as a cut)");
            }
            case "stop", "save" -> {
                Player player = player(sender);
                if (plugin.recorder().session(player) == null) {
                    throw new Fail("You are not recording");
                }
                async(sender, plugin.recorder().stop(player.getUniqueId()), recording -> ok(sender, "Saved recording "
                        + recording.name() + ": " + Durations.format(recording.durationTicks()) + ", "
                        + recording.frames().size() + " frames, " + recording.actions().size() + " actions"));
            }
            case "cancel" -> {
                Player player = player(sender);
                if (plugin.recorder().session(player) == null) {
                    throw new Fail("You are not recording");
                }
                plugin.recorder().cancel(player.getUniqueId());
                ok(sender, "Recording discarded");
            }
            case "list" -> {
                List<String> names = plugin.recordings().names();
                info(sender, names.size() + " recording(s)");
                for (int i = 0; i < names.size(); i += 8) {
                    line(sender, String.join(", ", names.subList(i, Math.min(names.size(), i + 8))));
                }
                for (RecordingSession session : plugin.recorder().sessions()) {
                    line(sender, "recording now: " + session);
                }
            }
            case "info" -> {
                String name = recordingName(arg(a, 1, "rec info <name>"));
                async(sender, plugin.recordings().load(name), r -> recordingInfo(sender, r));
            }
            case "delete" -> {
                need(sender, P_RECORDINGS);
                String name = recordingName(arg(a, 1, "rec delete <name>"));
                async(sender, plugin.recordings().delete(name), v -> ok(sender, "Deleted recording " + name));
            }
            case "rename" -> {
                need(sender, P_RECORDINGS);
                String from = recordingName(arg(a, 1, "rec rename <old> <new>"));
                String to = recordingName(arg(a, 2, "rec rename <old> <new>"));
                async(sender, plugin.recordings().rename(from, to), v -> ok(sender, "Renamed " + from + " to " + to));
            }
            case "duplicate", "copy" -> {
                need(sender, P_RECORDINGS);
                String from = recordingName(arg(a, 1, "rec duplicate <source> <new>"));
                String to = recordingName(arg(a, 2, "rec duplicate <source> <new>"));
                async(sender, plugin.recordings().duplicate(from, to), v -> ok(sender, "Copied " + from + " to " + to));
            }
            case "preview" -> {
                need(sender, P_RECORD);
                Player player = player(sender);
                String name = recordingName(arg(a, 1, "rec preview <name> [speed]"));
                double speed = a.length > 2 ? number(a[2]) : 1.0;
                async(sender, plugin.recordings().load(name), r -> {
                    plugin.editor().preview(player, r, speed, 0);
                    ok(sender, "Previewing " + name + " (only you see it; world changes are shown to you only)");
                });
            }
            case "stoppreview" -> {
                if (plugin.editor().stopPreview(player(sender))) {
                    ok(sender, "Preview stopped");
                } else {
                    throw new Fail("No preview running");
                }
            }
            default -> throw new Fail("Unknown rec subcommand " + sub);
        }
    }

    private static void recordingInfo(CommandSender sender, Recording r) {
        info(sender, "Recording " + r.name());
        line(sender, "Length: " + Durations.format(r.durationTicks()) + " (" + r.durationTicks() + " ticks), "
                + r.frames().size() + " frames, " + r.actions().size() + " actions, sample interval " + r.sampleInterval());
        line(sender, "By " + (r.authorName() == null ? "?" : r.authorName()) + " on Minecraft " + r.minecraftVersion()
                + ", " + new java.util.Date(r.createdAt()));
        line(sender, "Worlds: " + String.join(", ", r.worlds()) + (r.skinValue() != null ? "   skin: stored" : ""));
        Map<String, Long> counts = r.actions().stream().collect(Collectors.groupingBy(
                t -> t.action().getClass().getSimpleName(), java.util.TreeMap::new, Collectors.counting()));
        if (!counts.isEmpty()) {
            line(sender, "Actions: " + counts.entrySet().stream().map(e -> e.getKey() + " " + e.getValue())
                    .collect(Collectors.joining(", ")));
        }
        if (r.notes() != null && !r.notes().isEmpty()) {
            line(sender, "Notes: " + r.notes());
        }
    }

    // ------------------------------------------------------------------ playback

    private void play(CommandSender sender, String[] a) {
        need(sender, P_PLAY);
        String usage = "play <npc> <recording> [speed x] [from t] [to t] [world real|visual|none] [loop] [return] [drops] [offset dx dy dz] [here]";
        LiveNpc npc = npc(arg(a, 0, usage));
        String name = recordingName(arg(a, 1, usage));
        PlaybackOptions options = PlaybackOptions.defaults();
        boolean here = false;
        for (int i = 2; i < a.length; i++) {
            String key = a[i].toLowerCase(Locale.ROOT);
            switch (key) {
                case "speed" -> options = options.withSpeed(number(arg(a, ++i, usage)));
                case "from" -> options = options.withRange(ticks(arg(a, ++i, usage)), options.to());
                case "to" -> options = options.withRange(options.from(), ticks(arg(a, ++i, usage)));
                case "world" -> options = options.withWorldMode(WorldMode.parse(arg(a, ++i, usage)));
                case "loop" -> options = options.withLoop(true);
                case "return" -> options = options.withReturnToIdle(true);
                case "drops" -> options = options.withBlockDrops(true);
                case "offset" -> options = options.withOffset(number(arg(a, ++i, usage)), number(arg(a, ++i, usage)),
                        number(arg(a, ++i, usage)));
                case "here" -> here = true;
                default -> throw new Fail("Unknown option '" + key + "'. Usage: /knpc " + usage);
            }
        }
        PlaybackOptions base = options;
        boolean atPlayer = here;
        Location anchor = here ? player(sender).getLocation() : null;
        async(sender, plugin.recordings().load(name), recording -> {
            PlaybackOptions opts = base;
            if (atPlayer && !recording.frames().isEmpty()) {
                // Whole-block offset, so recorded block actions stay aligned with the motion.
                double dx = Math.floor(anchor.getX()) - Math.floor(recording.frames().x(0));
                double dy = Math.floor(anchor.getY()) - Math.floor(recording.frames().y(0));
                double dz = Math.floor(anchor.getZ()) - Math.floor(recording.frames().z(0));
                opts = opts.withOffset(dx, dy, dz);
            }
            if (npc.removed()) {
                throw new Fail("The NPC was removed");
            }
            plugin.sequences().stop(npc.name());
            PlaybackDriver driver = plugin.playback().play(npc, recording, opts);
            plugin.npcs().updateVisibility(npc);
            ok(sender, npc.name() + " plays " + recording.name() + " (" + Durations.format(driver.endTick() - opts.from())
                    + ", world " + opts.worldMode().name().toLowerCase(Locale.ROOT) + ")");
        });
    }

    private void pauseResume(CommandSender sender, String[] a, boolean pause) {
        need(sender, P_PLAY);
        LiveNpc npc = npc(arg(a, 0, (pause ? "pause" : "resume") + " <npc>"));
        PlaybackDriver driver = plugin.playback().playback(npc);
        if (driver == null) {
            throw new Fail(npc.name() + " is not playing a recording");
        }
        if (pause) {
            driver.pause();
        } else {
            driver.resume();
        }
        ok(sender, npc.name() + (pause ? " paused" : " resumed"));
    }

    private void stop(CommandSender sender, String[] a) {
        need(sender, P_PLAY);
        String target = arg(a, 0, "stop <npc|all>");
        if (target.equalsIgnoreCase("all")) {
            plugin.sequences().stopAll();
            plugin.scenes().stopAll();
            for (String name : plugin.npcs().names()) {
                plugin.playback().stop(plugin.npcs().get(name));
            }
            ok(sender, "Stopped all playbacks, scenes and sequences");
            return;
        }
        LiveNpc npc = npc(target);
        plugin.sequences().stop(npc.name());
        plugin.playback().stop(npc);
        npc.stopOverlays(NpcDriver.StopReason.STOPPED);
        ok(sender, npc.name() + " stopped");
    }

    private void report(CommandSender sender, String[] a) {
        LiveNpc npc = npc(arg(a, 0, "report <npc>"));
        PlaybackReport report = plugin.playback().report(npc);
        if (report == null) {
            throw new Fail(npc.name() + " has not played a recording since the server started");
        }
        info(sender, "Playback of " + report.recording() + " on " + npc.name() + ": " + report.summary());
        report.notes().forEach(n -> line(sender, n));
    }

    // ------------------------------------------------------------------ editor

    private EditorSession editing(Player player) {
        EditorSession session = plugin.editor().session(player);
        if (session == null) {
            throw new Fail("Open a recording first: /knpc edit open <recording>");
        }
        return session;
    }

    private void edited(CommandSender sender, EditorSession session, String what) {
        Recording r = session.working();
        ok(sender, what + " -> " + Durations.format(r.durationTicks()) + " (" + r.durationTicks() + " ticks), "
                + r.frames().size() + " frames, " + r.actions().size() + " actions. Unsaved; /knpc edit save");
    }

    private void edit(CommandSender sender, String[] a) {
        need(sender, P_EDIT);
        Player player = player(sender);
        String sub = arg(a, 0, "edit open|info|trim|cut|pause|speed|shift|split|merge|replace|undo|redo|preview|save|close")
                .toLowerCase(Locale.ROOT);
        if (sub.equals("open")) {
            String name = recordingName(arg(a, 1, "edit open <recording>"));
            async(sender, plugin.recordings().load(name), r -> {
                plugin.editor().open(player, r);
                ok(sender, "Editing " + name + " (" + Durations.format(r.durationTicks()) + "). Changes are kept in memory until /knpc edit save");
            });
            return;
        }
        EditorSession session = editing(player);
        String name = session.sourceName();
        switch (sub) {
            case "info" -> {
                recordingInfo(sender, session.working());
                line(sender, "Undo: " + session.undoCount() + "  Redo: " + session.redoCount()
                        + (session.dirty() ? "  (unsaved changes)" : ""));
            }
            case "close" -> {
                boolean dirty = session.dirty();
                plugin.editor().close(player);
                ok(sender, "Editor closed" + (dirty ? " (unsaved changes were discarded)" : ""));
            }
            case "undo" -> {
                String what = session.undo();
                if (what == null) {
                    throw new Fail("Nothing to undo");
                }
                edited(sender, session, "Undid " + what);
            }
            case "redo" -> {
                String what = session.redo();
                if (what == null) {
                    throw new Fail("Nothing to redo");
                }
                edited(sender, session, "Redid " + what);
            }
            case "trim" -> {
                int from = ticks(arg(a, 1, "edit trim <from> <to>"));
                int to = ticks(arg(a, 2, "edit trim <from> <to>"));
                session.apply("trim " + from + ".." + to, r -> RecordingEdits.trim(r, from, to, name));
                edited(sender, session, "Trimmed to " + from + ".." + to);
            }
            case "cut", "remove" -> {
                int from = ticks(arg(a, 1, "edit cut <from> <to>"));
                int to = ticks(arg(a, 2, "edit cut <from> <to>"));
                session.apply("cut " + from + ".." + to, r -> RecordingEdits.cut(r, from, to, name));
                edited(sender, session, "Removed " + from + ".." + to);
            }
            case "pause", "hold" -> {
                int at = ticks(arg(a, 1, "edit pause <at> <length>"));
                int length = ticks(arg(a, 2, "edit pause <at> <length>"));
                session.apply("pause at " + at, r -> RecordingEdits.insertPause(r, at, length, name));
                edited(sender, session, "Inserted a " + Durations.format(length) + " pause at " + at);
            }
            case "speed" -> {
                double factor = number(arg(a, 1, "edit speed <factor> [from to]"));
                int from = a.length > 3 ? ticks(a[2]) : 0;
                int to = a.length > 3 ? ticks(a[3]) : session.working().durationTicks();
                session.apply("speed x" + factor, r -> RecordingEdits.speed(r, factor, from, to, name));
                edited(sender, session, "Speed x" + factor + " for " + from + ".." + to);
            }
            case "shift" -> {
                int from = ticks(arg(a, 1, "edit shift <from> <to> <delta> [action type]"));
                int to = ticks(arg(a, 2, "edit shift <from> <to> <delta> [action type]"));
                String deltaText = arg(a, 3, "edit shift <from> <to> <delta> [action type]");
                int delta = deltaText.startsWith("-") ? -ticks(deltaText.substring(1)) : ticks(deltaText.replace("+", ""));
                Predicate<Action> filter = null;
                if (a.length > 4) {
                    String type = a[4].toLowerCase(Locale.ROOT).replace("_", "");
                    filter = action -> action.getClass().getSimpleName().toLowerCase(Locale.ROOT).equals(type);
                }
                Predicate<Action> f = filter;
                session.apply("shift actions", r -> RecordingEdits.shiftActions(r, from, to, delta, f, name));
                edited(sender, session, "Shifted actions in " + from + ".." + to + " by " + delta + " ticks");
            }
            case "split" -> {
                int at = ticks(arg(a, 1, "edit split <at> <second-name>"));
                String second = recordingName(arg(a, 2, "edit split <at> <second-name>"));
                if (plugin.recordings().exists(second)) {
                    throw new Fail("A recording named " + second + " already exists");
                }
                Recording[] parts = RecordingEdits.split(session.working(), at, name, second);
                async(sender, plugin.recordings().save(parts[1]), v -> {
                    session.apply("split at " + at, r -> parts[0]);
                    edited(sender, session, "Split at " + at + "; the second part was saved as " + second
                            + ". This recording now holds the first part");
                });
            }
            case "merge", "append" -> {
                String other = recordingName(arg(a, 1, "edit merge <other> [gap]"));
                int gap = a.length > 2 ? Math.max(1, ticks(a[2])) : 1;
                async(sender, plugin.recordings().load(other), o -> {
                    session.apply("merge " + other, r -> RecordingEdits.append(r, o, gap, name));
                    edited(sender, session, "Appended " + other);
                });
            }
            case "replace" -> {
                int from = ticks(arg(a, 1, "edit replace <from> <to> <other>"));
                int to = ticks(arg(a, 2, "edit replace <from> <to> <other>"));
                String other = recordingName(arg(a, 3, "edit replace <from> <to> <other>"));
                async(sender, plugin.recordings().load(other), o -> {
                    session.apply("replace " + from + ".." + to, r -> RecordingEdits.replace(r, from, to, o, name));
                    edited(sender, session, "Replaced " + from + ".." + to + " with " + other);
                });
            }
            case "preview" -> {
                double speed = a.length > 1 ? number(a[1]) : 1.0;
                int from = a.length > 2 ? ticks(a[2]) : 0;
                plugin.editor().preview(player, session.working(), speed, from);
                ok(sender, "Previewing the edited version (only you see it)");
            }
            case "save" -> {
                String target = a.length > 1 ? recordingName(a[1]) : name;
                Recording toSave = session.working().copy(target);
                async(sender, plugin.recordings().save(toSave), v -> {
                    session.markSaved();
                    ok(sender, "Saved as " + target);
                });
            }
            default -> throw new Fail("Unknown edit subcommand " + sub);
        }
    }

    // ------------------------------------------------------------------ scenes

    private Scene scene(String name) {
        Scene scene = plugin.scenes().store().get(name);
        if (scene == null) {
            throw new Fail("No scene named " + name);
        }
        return scene;
    }

    private void scene(CommandSender sender, String[] a) {
        need(sender, P_SCENE);
        String sub = arg(a, 0, "scene create|delete|list|info|add|removetrack|loop|play|pause|resume|stop").toLowerCase(Locale.ROOT);
        switch (sub) {
            case "create" -> {
                Scene scene = plugin.scenes().store().create(arg(a, 1, "scene create <name>"));
                ok(sender, "Created scene " + scene.name() + ". Add tracks with /knpc scene add");
            }
            case "delete" -> {
                String name = arg(a, 1, "scene delete <name>");
                SceneManager.Run run = plugin.scenes().run(name);
                if (run != null) {
                    run.stop();
                }
                if (!plugin.scenes().store().delete(name)) {
                    throw new Fail("No scene named " + name);
                }
                ok(sender, "Deleted scene " + name);
            }
            case "list" -> {
                List<String> names = plugin.scenes().store().names();
                info(sender, names.size() + " scene(s): " + String.join(", ", names));
            }
            case "info" -> {
                Scene scene = scene(arg(a, 1, "scene info <name>"));
                info(sender, "Scene " + scene.name() + (scene.loop() ? " (loops)" : ""));
                int i = 1;
                for (Scene.Track t : scene.tracks()) {
                    line(sender, i++ + ". " + t.npc() + " plays " + t.recording() + " at " + Durations.format(t.offset())
                            + " x" + t.speed() + " world " + t.worldMode().name().toLowerCase(Locale.ROOT));
                }
                SceneManager.Run run = plugin.scenes().run(scene.name());
                if (run != null) {
                    line(sender, "Running: tick " + run.tick() + (run.paused() ? " (paused)" : ""));
                }
            }
            case "add" -> {
                String usage = "scene add <scene> <npc> <recording> [offset t] [speed x] [world real|visual|none]";
                Scene scene = scene(arg(a, 1, usage));
                LiveNpc npc = npc(arg(a, 2, usage));
                String recording = recordingName(arg(a, 3, usage));
                if (!plugin.recordings().exists(recording)) {
                    throw new Fail("No recording named " + recording);
                }
                if (scene.tracks().stream().anyMatch(t -> t.npc().equals(npc.name()))) {
                    throw new Fail(npc.name() + " already has a track in this scene (one track per NPC)");
                }
                int offset = 0;
                double speed = 1.0;
                WorldMode mode = WorldMode.REAL;
                for (int i = 4; i < a.length; i++) {
                    switch (a[i].toLowerCase(Locale.ROOT)) {
                        case "offset", "at" -> offset = ticks(arg(a, ++i, usage));
                        case "speed" -> speed = number(arg(a, ++i, usage));
                        case "world" -> mode = WorldMode.parse(arg(a, ++i, usage));
                        default -> throw new Fail("Unknown option " + a[i] + ". Usage: /knpc " + usage);
                    }
                }
                scene.tracks().add(new Scene.Track(npc.name(), recording, offset, speed, mode));
                plugin.scenes().store().save();
                ok(sender, "Added track " + scene.tracks().size() + " to " + scene.name());
            }
            case "removetrack" -> {
                Scene scene = scene(arg(a, 1, "scene removetrack <scene> <number>"));
                int index = (int) number(arg(a, 2, "scene removetrack <scene> <number>")) - 1;
                if (index < 0 || index >= scene.tracks().size()) {
                    throw new Fail("Track number must be 1.." + scene.tracks().size());
                }
                scene.tracks().remove(index);
                plugin.scenes().store().save();
                ok(sender, "Removed track " + (index + 1));
            }
            case "loop" -> {
                Scene scene = scene(arg(a, 1, "scene loop <scene> on|off"));
                scene.loop(onOff(arg(a, 2, "scene loop <scene> on|off")));
                plugin.scenes().store().save();
                ok(sender, "Loop " + (scene.loop() ? "on" : "off"));
            }
            case "play", "start" -> {
                String name = arg(a, 1, "scene play <name>");
                async(sender, plugin.scenes().play(name), run -> {
                    run.drivers().keySet().forEach(n -> plugin.sequences().stop(n));
                    ok(sender, "Scene " + run.scene().name() + " started with " + run.drivers().size() + " NPC(s)");
                });
            }
            case "pause", "resume", "stop" -> {
                String name = arg(a, 1, "scene " + sub + " <name>");
                SceneManager.Run run = plugin.scenes().run(name);
                if (run == null) {
                    throw new Fail("Scene " + name + " is not running");
                }
                switch (sub) {
                    case "pause" -> run.pause();
                    case "resume" -> run.resume();
                    default -> {
                        run.stop();
                        plugin.scenes().runs().remove(run.scene().name());
                    }
                }
                ok(sender, "Scene " + run.scene().name() + " " + sub + (sub.endsWith("e") ? "d" : "ped"));
            }
            default -> throw new Fail("Unknown scene subcommand " + sub);
        }
    }

    // ------------------------------------------------------------------ sequences

    private void sequence(CommandSender sender, String[] a) {
        need(sender, P_SEQUENCE);
        String sub = arg(a, 0, "seq list|run|exec|stop|status").toLowerCase(Locale.ROOT);
        Player player = sender instanceof Player p ? p : null;
        switch (sub) {
            case "list" -> {
                info(sender, "Sequences: " + String.join(", ", plugin.sequences().sequenceNames()));
                line(sender, "Animations: " + String.join(", ", plugin.sequences().animationNames()));
            }
            case "run" -> {
                LiveNpc npc = npc(arg(a, 1, "seq run <npc> <sequence>"));
                String name = arg(a, 2, "seq run <npc> <sequence>");
                plugin.sequences().run(npc, name, player);
                ok(sender, npc.name() + " runs sequence " + name);
            }
            case "exec" -> {
                LiveNpc npc = npc(arg(a, 1, "seq exec <npc> <script>"));
                String script = String.join(" ", Arrays.copyOfRange(a, 2, a.length));
                if (script.isBlank()) {
                    throw new Fail("Usage: /knpc seq exec <npc> <script>  (separate statements with ;)");
                }
                plugin.sequences().runScript(npc, script, player);
                ok(sender, npc.name() + " runs the script");
            }
            case "stop" -> {
                String name = arg(a, 1, "seq stop <npc>");
                if (!plugin.sequences().stop(name)) {
                    throw new Fail(name + " is not running a sequence");
                }
                ok(sender, "Sequence of " + name + " stopped");
            }
            case "status" -> {
                Collection<SequenceRunner> runners = plugin.sequences().runners().values();
                info(sender, runners.size() + " sequence(s) running");
                runners.forEach(r -> line(sender, r.toString()));
            }
            default -> throw new Fail("Unknown seq subcommand " + sub);
        }
    }

    private void flag(CommandSender sender, String[] a) {
        need(sender, P_SEQUENCE);
        String sub = arg(a, 0, "flag set|unset|list [name]").toLowerCase(Locale.ROOT);
        switch (sub) {
            case "set" -> {
                String flag = arg(a, 1, "flag set <name>").toLowerCase(Locale.ROOT);
                plugin.sequences().flags().add(flag);
                ok(sender, "Flag " + flag + " set");
            }
            case "unset", "clear" -> {
                String flag = arg(a, 1, "flag unset <name>").toLowerCase(Locale.ROOT);
                plugin.sequences().flags().remove(flag);
                ok(sender, "Flag " + flag + " cleared");
            }
            case "list" -> info(sender, "Flags: " + String.join(", ", plugin.sequences().flags()));
            default -> throw new Fail("Usage: /knpc flag set|unset|list [name]");
        }
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        try {
            return filter(suggestions(args), args.length == 0 ? "" : args[args.length - 1]);
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static Collection<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).distinct().toList();
    }

    private List<String> suggestions(String[] a) {
        if (a.length <= 1) {
            return List.of("create", "remove", "list", "info", "tphere", "tp", "skin", "equip", "nametag", "lookclose",
                    "lefthanded", "pose", "click", "reset", "move", "anim", "look", "rec", "play", "pause", "resume",
                    "stop", "report", "edit", "scene", "seq", "flag", "reload", "help");
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        int i = a.length - 1;
        List<String> npcs = plugin.npcs().names();
        List<String> recs = plugin.recordings().names();
        switch (sub) {
            case "remove", "delete", "info", "tphere", "tp", "reset", "report" -> {
                return i == 1 ? npcs : List.of();
            }
            case "skin" -> {
                if (i == 1) {
                    return npcs;
                }
                if (i == 2) {
                    List<String> skins = new ArrayList<>(List.of("steve", "alex", "player:", "mojang:", "recording:"));
                    plugin.skins().kdisSkinIds().forEach(id -> skins.add("kdis:" + id));
                    recs.forEach(r -> skins.add("recording:" + r));
                    return skins;
                }
                return List.of();
            }
            case "create" -> {
                if (i == 2) {
                    List<String> skins = new ArrayList<>(List.of("steve", "alex", "player:", "mojang:", "recording:"));
                    plugin.skins().kdisSkinIds().forEach(id -> skins.add("kdis:" + id));
                    return skins;
                }
                return List.of();
            }
            case "equip" -> {
                return switch (i) {
                    case 1 -> npcs;
                    case 2 -> List.of("hand", "offhand", "head", "chest", "legs", "feet", "all");
                    case 3 -> List.of("hand", "none");
                    default -> List.of();
                };
            }
            case "nametag", "lookclose", "lefthanded" -> {
                return i == 1 ? npcs : i == 2 ? List.of("on", "off") : List.of();
            }
            case "pose" -> {
                return i == 1 ? npcs : i == 2 ? List.of("standing", "crouching", "sleeping", "swimming", "sitting") : List.of();
            }
            case "click" -> {
                return i == 1 ? npcs : i == 2 ? concat(plugin.sequences().sequenceNames(), List.of("none")) : List.of();
            }
            case "move", "walk" -> {
                if (i == 1) {
                    return npcs;
                }
                if (i == 2) {
                    return concat(List.of("here"), npcs.stream().map(n -> "@" + n).toList());
                }
                return List.of("walk", "run", "sneak");
            }
            case "anim", "animate" -> {
                return i == 1 ? npcs : i == 2 ? plugin.sequences().animationNames() : List.of();
            }
            case "look" -> {
                return i == 1 ? npcs : i == 2 ? List.of("here", "reset") : List.of();
            }
            case "pause", "resume", "stop" -> {
                return i == 1 ? (sub.equals("stop") ? concat(npcs, List.of("all")) : npcs) : List.of();
            }
            case "play" -> {
                if (i == 1) {
                    return npcs;
                }
                if (i == 2) {
                    return recs;
                }
                String prev = a[i - 1].toLowerCase(Locale.ROOT);
                if (prev.equals("world")) {
                    return List.of("real", "visual", "none");
                }
                return List.of("speed", "from", "to", "world", "loop", "return", "drops", "offset", "here");
            }
            case "rec", "record", "recording" -> {
                if (i == 1) {
                    return List.of("start", "pause", "resume", "stop", "cancel", "list", "info", "delete", "rename",
                            "duplicate", "preview", "stoppreview");
                }
                String what = a[1].toLowerCase(Locale.ROOT);
                if (i == 2 && List.of("info", "delete", "rename", "duplicate", "copy", "preview").contains(what)) {
                    return recs;
                }
                return List.of();
            }
            case "edit" -> {
                if (i == 1) {
                    return List.of("open", "info", "trim", "cut", "pause", "speed", "shift", "split", "merge", "replace",
                            "undo", "redo", "preview", "save", "close");
                }
                String what = a[1].toLowerCase(Locale.ROOT);
                if ((what.equals("open") && i == 2) || (what.equals("merge") && i == 2) || (what.equals("replace") && i == 4)) {
                    return recs;
                }
                if (what.equals("shift") && i == 5) {
                    return List.of("swing", "equip", "blockplace", "blockbreak", "blockchange", "interact", "itemdrop",
                            "itempickup", "projectile", "attack", "consume", "sound", "marker");
                }
                return List.of();
            }
            case "scene" -> {
                if (i == 1) {
                    return List.of("create", "delete", "list", "info", "add", "removetrack", "loop", "play", "pause",
                            "resume", "stop");
                }
                String what = a[1].toLowerCase(Locale.ROOT);
                if (i == 2 && !what.equals("create") && !what.equals("list")) {
                    return plugin.scenes().store().names();
                }
                if (what.equals("add")) {
                    if (i == 3) {
                        return npcs;
                    }
                    if (i == 4) {
                        return recs;
                    }
                    return a[i - 1].equalsIgnoreCase("world") ? List.of("real", "visual", "none")
                            : List.of("offset", "speed", "world");
                }
                if (what.equals("loop") && i == 3) {
                    return List.of("on", "off");
                }
                return List.of();
            }
            case "seq", "sequence" -> {
                if (i == 1) {
                    return List.of("list", "run", "exec", "stop", "status");
                }
                if (i == 2 && !a[1].equalsIgnoreCase("list") && !a[1].equalsIgnoreCase("status")) {
                    return npcs;
                }
                if (i == 3 && a[1].equalsIgnoreCase("run")) {
                    return plugin.sequences().sequenceNames();
                }
                return List.of();
            }
            case "flag" -> {
                if (i == 1) {
                    return List.of("set", "unset", "list");
                }
                return i == 2 && a[1].equalsIgnoreCase("unset") ? new ArrayList<>(plugin.sequences().flags()) : List.of();
            }
            case "help" -> {
                return i == 1 ? List.of("rec", "play", "edit", "scene", "seq") : List.of();
            }
            default -> {
                return List.of();
            }
        }
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }
}
