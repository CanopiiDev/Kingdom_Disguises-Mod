package dev.canopii.kingdomnpcs.sequence;

import dev.canopii.kingdomnpcs.movement.MoveDriver;
import dev.canopii.kingdomnpcs.movement.Pathfinder;
import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.npc.NpcPose;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.npc.RenderState;
import dev.canopii.kingdomnpcs.playback.PlaybackDriver;
import dev.canopii.kingdomnpcs.playback.PlaybackOptions;
import dev.canopii.kingdomnpcs.playback.WorldMode;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.scene.SceneManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Executes a parsed sequence on one NPC, a few statements per tick until something waits. */
public final class SequenceRunner {

    private interface Wait {
        boolean done();
    }

    private static final class Frame {
        final List<Node> body;
        int pc;
        int remaining;
        final boolean loop;
        int waitMark;

        Frame(List<Node> body, int remaining, boolean loop) {
            this.body = body;
            this.remaining = remaining;
            this.loop = loop;
        }
    }

    private static final int MAX_STEPS_PER_TICK = 256;
    private static final int MAX_DEPTH = 48;

    private final SequenceManager manager;
    private final LiveNpc npc;
    private final String label;
    private final UUID player;
    private final Deque<Frame> stack = new ArrayDeque<>();
    private Wait waiting;
    private NpcDriver ownDriver;
    private boolean done;
    private int waitCount;
    private int currentLine;

    SequenceRunner(SequenceManager manager, LiveNpc npc, String label, List<Node> body, Player player) {
        this.manager = manager;
        this.npc = npc;
        this.label = label;
        this.player = player == null ? null : player.getUniqueId();
        stack.push(new Frame(body, 0, false));
    }

    public LiveNpc npc() {
        return npc;
    }

    public String label() {
        return label;
    }

    public boolean done() {
        return done;
    }

    public int line() {
        return currentLine;
    }

    Player player() {
        return player == null ? null : Bukkit.getPlayer(player);
    }

    /** Stops the sequence and whatever driver it started. */
    public void stop() {
        if (done) {
            return;
        }
        done = true;
        stack.clear();
        waiting = null;
        if (ownDriver != null && npc.driver() == ownDriver) {
            npc.stopDriver(NpcDriver.StopReason.STOPPED);
        }
    }

    void tick() {
        if (done) {
            return;
        }
        if (npc.removed()) {
            stop();
            return;
        }
        if (waiting != null) {
            if (!waiting.done()) {
                return;
            }
            waiting = null;
        }
        int steps = 0;
        while (!done && waiting == null && steps++ < MAX_STEPS_PER_TICK) {
            Node node = next();
            if (node == null) {
                done = true;
                break;
            }
            currentLine = node.line();
            execute(node);
        }
    }

    private Node next() {
        while (!stack.isEmpty()) {
            Frame frame = stack.peek();
            if (frame.pc < frame.body.size()) {
                return frame.body.get(frame.pc++);
            }
            if (frame.loop && frame.remaining != 0) {
                if (frame.remaining > 0) {
                    frame.remaining--;
                }
                frame.pc = 0;
                if (frame.waitMark == waitCount) {
                    // An iteration without any wait: continue next tick so a loop never hangs the server.
                    waitFor(ticks(1));
                    frame.waitMark = waitCount;
                    return YIELD;
                }
                frame.waitMark = waitCount;
                continue;
            }
            stack.pop();
        }
        return null;
    }

    /** Placeholder node returned while yielding: executing it does nothing. */
    private static final Node YIELD = new Node.Command(0, "yield", List.of());

    private void push(List<Node> body, int remaining, boolean loop) {
        if (stack.size() >= MAX_DEPTH) {
            throw new SequenceException(currentLine, "too deeply nested (more than " + MAX_DEPTH + " levels)");
        }
        if (body.isEmpty()) {
            return;
        }
        Frame frame = new Frame(body, remaining, loop);
        frame.waitMark = waitCount;
        stack.push(frame);
    }

    private void waitFor(Wait wait) {
        waiting = wait;
        waitCount++;
    }

    private static Wait ticks(int n) {
        long until = Bukkit.getCurrentTick() + (long) n;
        return () -> Bukkit.getCurrentTick() >= until;
    }

    // ------------------------------------------------------------------ execution

    private void execute(Node node) {
        try {
            switch (node) {
                case Node.Command command -> command(command);
                case Node.Repeat repeat -> {
                    if (repeat.count() != 0) {
                        push(repeat.body(), repeat.count() < 0 ? -1 : repeat.count() - 1, true);
                    }
                }
                case Node.If branch -> {
                    boolean value = Conditions.evaluate(branch.line(), branch.condition(), manager.env(this));
                    push(value ? branch.then() : branch.otherwise(), 0, false);
                }
                case Node.OnNpc on -> {
                    LiveNpc other = manager.npcs().get(on.npc());
                    if (other == null) {
                        throw new SequenceException(on.line(), "no NPC named " + on.npc());
                    }
                    if (other == npc) {
                        push(on.body(), 0, false);
                    } else {
                        manager.start(other, on.body(), player(), label + "/" + npc.name());
                    }
                }
            }
        } catch (SequenceException e) {
            fail(e.getMessage());
        } catch (RuntimeException e) {
            fail("line " + node.line() + ": " + e.getMessage());
        }
    }

    private void fail(String message) {
        manager.logger().warning("Sequence '" + label + "' on NPC " + npc.name() + " stopped: " + message);
        Player p = player();
        if (p != null && p.hasPermission("kingdomnpcs.admin")) {
            p.sendMessage(Component.text("[KNPC] Sequence '" + label + "' stopped: " + message,
                    net.kyori.adventure.text.format.NamedTextColor.RED));
        }
        stop();
    }

    private static String arg(Node.Command c, int i, String usage) {
        if (i >= c.args().size()) {
            throw new SequenceException(c.line(), "use: " + usage);
        }
        return c.args().get(i);
    }

    private static double number(Node.Command c, String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new SequenceException(c.line(), "'" + text + "' is not a number");
        }
    }

    private void command(Node.Command c) {
        switch (c.name()) {
            case "yield" -> {
            }
            case "wait" -> waitFor(ticks(Durations.parseTicks(arg(c, 0, "wait <time>"))));
            case "play" -> play(c);
            case "animate", "anim" -> animate(c);
            case "move" -> move(c);
            case "look" -> look(c);
            case "face" -> {
                RenderState s = npc.state();
                s.yaw = (float) number(c, arg(c, 0, "face <yaw> [pitch]"));
                s.headYaw = s.yaw;
                if (c.args().size() > 1) {
                    s.pitch = (float) number(c, c.args().get(1));
                }
            }
            case "teleport", "tp" -> teleport(c);
            case "equip" -> equip(c);
            case "pose" -> pose(c);
            case "swing" -> npc.swing(!c.args().isEmpty() && c.args().get(0).toLowerCase(Locale.ROOT).startsWith("off"));
            case "say" -> say(String.join(" ", c.args()));
            case "command" -> {
                String text = placeholders(String.join(" ", c.args()));
                if (text.startsWith("/")) {
                    text = text.substring(1);
                }
                if (text.isBlank()) {
                    throw new SequenceException(c.line(), "use: command <console command>");
                }
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), text);
            }
            case "set" -> manager.flags().add(arg(c, 0, "set <flag>").toLowerCase(Locale.ROOT));
            case "unset" -> manager.flags().remove(arg(c, 0, "unset <flag>").toLowerCase(Locale.ROOT));
            case "await" -> {
                String other = arg(c, 0, "await <npc>").toLowerCase(Locale.ROOT);
                waitFor(() -> manager.runner(other) == null);
            }
            case "scene" -> scene(c);
            case "stop" -> stop();
            case "reset" -> {
                npc.stopDriver(NpcDriver.StopReason.STOPPED);
                npc.stopOverlays(NpcDriver.StopReason.STOPPED);
                npc.resetToIdle();
            }
            case "sequence", "run" -> {
                String name = arg(c, 0, "sequence <name>");
                List<Node> body = manager.definition(name);
                if (body == null) {
                    throw new SequenceException(c.line(), "no sequence named " + name);
                }
                push(body, 0, false);
            }
            default -> throw new SequenceException(c.line(), "unknown command " + c.name());
        }
    }

    // ------------------------------------------------------------------ commands

    private void play(Node.Command c) {
        String recordingName = arg(c, 0, "play <recording> [speed x] [from t] [to t] [world real|visual|none] [loop] [offset dx dy dz] [async]");
        PlaybackOptions options = PlaybackOptions.defaults();
        boolean async = false;
        List<String> a = c.args();
        for (int i = 1; i < a.size(); i++) {
            String key = a.get(i).toLowerCase(Locale.ROOT);
            switch (key) {
                case "speed" -> options = options.withSpeed(number(c, arg(c, ++i, "speed <x>")));
                case "from" -> options = options.withRange(Durations.parseTicks(arg(c, ++i, "from <time>")), options.to());
                case "to" -> options = options.withRange(options.from(), Durations.parseTicks(arg(c, ++i, "to <time>")));
                case "world" -> options = options.withWorldMode(WorldMode.parse(arg(c, ++i, "world real|visual|none")));
                case "loop" -> options = options.withLoop(true);
                case "return" -> options = options.withReturnToIdle(true);
                case "drops" -> options = options.withBlockDrops(true);
                case "offset" -> {
                    double x = number(c, arg(c, ++i, "offset dx dy dz"));
                    double y = number(c, arg(c, ++i, "offset dx dy dz"));
                    double z = number(c, arg(c, ++i, "offset dx dy dz"));
                    options = options.withOffset(x, y, z);
                }
                case "async" -> async = true;
                default -> throw new SequenceException(c.line(), "unknown play option '" + key + "'");
            }
        }
        PlaybackOptions finalOptions = options;
        CompletableFuture<Recording> future = manager.recordings().load(recordingName);
        boolean finalAsync = async;
        PlaybackDriver[] started = new PlaybackDriver[1];
        Wait wait = () -> {
            if (started[0] == null) {
                if (!future.isDone()) {
                    return false;
                }
                Recording recording;
                try {
                    recording = future.join();
                } catch (RuntimeException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    fail("line " + c.line() + ": " + cause.getMessage());
                    return true;
                }
                if (done) {
                    return true;
                }
                try {
                    started[0] = manager.playback().play(npc, recording, finalOptions);
                } catch (RuntimeException e) {
                    fail("line " + c.line() + ": " + e.getMessage());
                    return true;
                }
                ownDriver = started[0];
                if (finalAsync) {
                    return true;
                }
            }
            return npc.driver() != started[0];
        };
        waitFor(wait);
    }

    private void animate(Node.Command c) {
        String name = arg(c, 0, "animate <name> [ticks|times] [async]").toLowerCase(Locale.ROOT);
        List<Node> custom = manager.animation(name);
        if (custom != null) {
            push(custom, 0, false);
            return;
        }
        int ticks = 0;
        boolean async = false;
        for (int i = 1; i < c.args().size(); i++) {
            String a = c.args().get(i);
            if (a.equalsIgnoreCase("async")) {
                async = true;
            } else {
                ticks = Durations.parseTicks(a);
            }
        }
        Location target = null;
        if (name.equals("point")) {
            Player p = player();
            target = p != null ? p.getEyeLocation() : nearestPlayerEye();
        }
        NpcDriver overlay = manager.animations().create(name, ticks, target);
        npc.addOverlay(overlay);
        if (!async) {
            waitFor(() -> !npc.overlays().contains(overlay));
        }
    }

    private Location nearestPlayerEye() {
        Location here = npc.location();
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player p : npc.viewerPlayers()) {
            if (p.getWorld().equals(here.getWorld())) {
                double d = p.getLocation().distanceSquared(here);
                if (d < bestDist) {
                    bestDist = d;
                    best = p;
                }
            }
        }
        return best == null ? null : best.getEyeLocation();
    }

    /** Parses x y z with ~ relative coordinates, starting at args[i]. */
    private double[] coords(Node.Command c, int i) {
        RenderState s = npc.state();
        double[] base = {s.x, s.y, s.z};
        double[] out = new double[3];
        for (int k = 0; k < 3; k++) {
            String t = arg(c, i + k, c.name() + " <x> <y> <z>");
            if (t.startsWith("~")) {
                out[k] = base[k] + (t.length() > 1 ? number(c, t.substring(1)) : 0);
            } else {
                out[k] = number(c, t);
            }
        }
        return out;
    }

    private Location target(Node.Command c, String spec) {
        String lower = spec.toLowerCase(Locale.ROOT);
        if (lower.equals("@player")) {
            Player p = player();
            if (p == null) {
                Location eye = nearestPlayerEye();
                if (eye == null) {
                    throw new SequenceException(c.line(), "no player to go to");
                }
                return eye.subtract(0, 1.62, 0);
            }
            return p.getLocation();
        }
        if (lower.equals("home")) {
            return new Location(Bukkit.getWorld(npc.definition().world()), npc.definition().x(), npc.definition().y(),
                    npc.definition().z(), npc.definition().yaw(), npc.definition().pitch());
        }
        if (lower.startsWith("@")) {
            LiveNpc other = manager.npcs().get(lower.substring(1));
            if (other == null) {
                throw new SequenceException(c.line(), "no NPC named " + lower.substring(1));
            }
            return other.location();
        }
        return null;
    }

    private void move(Node.Command c) {
        Location to;
        int next;
        if (!c.args().isEmpty() && (c.args().get(0).startsWith("@") || c.args().get(0).equalsIgnoreCase("home"))) {
            to = target(c, c.args().get(0));
            next = 1;
        } else {
            double[] xyz = coords(c, 0);
            to = new Location(npc.state().world, xyz[0], xyz[1], xyz[2]);
            next = 3;
        }
        MoveDriver.Gait gait = MoveDriver.Gait.WALK;
        Float finalYaw = null;
        boolean async = false;
        for (int i = next; i < c.args().size(); i++) {
            String a = c.args().get(i).toLowerCase(Locale.ROOT);
            switch (a) {
                case "walk", "run", "sprint", "sneak" -> gait = MoveDriver.Gait.parse(a);
                case "face" -> finalYaw = (float) number(c, arg(c, ++i, "face <yaw>"));
                case "async" -> async = true;
                default -> throw new SequenceException(c.line(), "unknown move option '" + a + "'");
            }
        }
        if (to.getWorld() == null || !to.getWorld().equals(npc.state().world)) {
            throw new SequenceException(c.line(), "the target is in another world");
        }
        if (to.distanceSquared(npc.location()) > 128 * 128) {
            throw new SequenceException(c.line(), "the target is more than 128 blocks away");
        }
        if (to.distanceSquared(npc.location()) < 0.04) {
            return;
        }
        World world = npc.state().world;
        List<Pathfinder.Point> path = new Pathfinder(world, manager.pathNodes()).find(npc.state().x, npc.state().y,
                npc.state().z, to.getX(), to.getY(), to.getZ());
        if (path == null || path.isEmpty()) {
            throw new SequenceException(c.line(), "no path from " + fmt(npc.location()) + " to " + fmt(to));
        }
        MoveDriver driver = new MoveDriver(path, gait, finalYaw);
        npc.drive(driver);
        ownDriver = driver;
        if (!async) {
            waitFor(() -> npc.driver() != driver);
        }
    }

    private static String fmt(Location l) {
        return String.format(Locale.ROOT, "%.1f %.1f %.1f", l.getX(), l.getY(), l.getZ());
    }

    private void look(Node.Command c) {
        RenderState s = npc.state();
        Location target;
        String first = arg(c, 0, "look <x y z|@player|@npc|reset>");
        if (first.equalsIgnoreCase("reset")) {
            s.yaw = npc.definition().yaw();
            s.headYaw = s.yaw;
            s.pitch = npc.definition().pitch();
            return;
        }
        if (first.startsWith("@")) {
            target = target(c, first);
            target = target.clone().add(0, 1.62, 0);
        } else {
            double[] xyz = coords(c, 0);
            target = new Location(s.world, xyz[0], xyz[1], xyz[2]);
        }
        double dx = target.getX() - s.x;
        double dy = target.getY() - (s.y + 1.62);
        double dz = target.getZ() - s.z;
        s.yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        s.headYaw = s.yaw;
        s.pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    private void teleport(Node.Command c) {
        RenderState s = npc.state();
        double[] xyz = coords(c, 0);
        World world = s.world;
        int i = 3;
        if (c.args().size() > 4) {
            s.yaw = (float) number(c, c.args().get(3));
            s.pitch = (float) number(c, c.args().get(4));
            s.headYaw = s.yaw;
            i = 5;
        }
        if (c.args().size() > i) {
            world = Bukkit.getWorld(c.args().get(i));
            if (world == null) {
                throw new SequenceException(c.line(), "no world named " + c.args().get(i));
            }
        }
        if (npc.driver() != null) {
            npc.stopDriver(NpcDriver.StopReason.STOPPED);
        }
        s.world = world;
        s.x = xyz[0];
        s.y = xyz[1];
        s.z = xyz[2];
        s.forceSync = true;
    }

    private void equip(Node.Command c) {
        NpcSlot slot = NpcSlot.parse(arg(c, 0, "equip <slot> <item|none|hand>"));
        if (slot == null) {
            throw new SequenceException(c.line(), "unknown slot (hand, offhand, head, chest, legs, feet)");
        }
        String what = arg(c, 1, "equip <slot> <item|none|hand>");
        ItemStack item;
        if (what.equalsIgnoreCase("none") || what.equalsIgnoreCase("air")) {
            item = ItemStack.empty();
        } else if (what.equalsIgnoreCase("hand")) {
            Player p = player();
            if (p == null) {
                throw new SequenceException(c.line(), "'hand' needs a player (click sequences)");
            }
            item = p.getInventory().getItemInMainHand().clone();
        } else {
            Material material = Material.matchMaterial(what);
            if (material == null || !material.isItem()) {
                throw new SequenceException(c.line(), "unknown item " + what);
            }
            int count = c.args().size() > 2 ? (int) number(c, c.args().get(2)) : 1;
            item = new ItemStack(material, Math.max(1, Math.min(count, material.getMaxStackSize())));
        }
        npc.state().setEquipment(slot, item);
    }

    private void pose(Node.Command c) {
        RenderState s = npc.state();
        String p = arg(c, 0, "pose <standing|crouching|sleeping|swimming>").toLowerCase(Locale.ROOT);
        switch (p) {
            case "standing", "stand" -> {
                s.pose = NpcPose.STANDING;
                s.sneaking = false;
                s.swimming = false;
            }
            case "crouching", "sneaking" -> {
                s.pose = NpcPose.CROUCHING;
                s.sneaking = true;
            }
            case "sleeping", "lying" -> s.pose = NpcPose.SLEEPING;
            case "swimming" -> {
                s.pose = NpcPose.SWIMMING;
                s.swimming = true;
            }
            default -> throw new SequenceException(c.line(), "unknown pose " + p
                    + " (use 'animate sit <time>' to sit)");
        }
    }

    private String placeholders(String text) {
        Player p = player();
        RenderState s = npc.state();
        return text.replace("{npc}", npc.name())
                .replace("{player}", p == null ? "" : p.getName())
                .replace("{x}", String.format(Locale.ROOT, "%.2f", s.x))
                .replace("{y}", String.format(Locale.ROOT, "%.2f", s.y))
                .replace("{z}", String.format(Locale.ROOT, "%.2f", s.z))
                .replace("{world}", s.world == null ? "" : s.world.getName());
    }

    private void say(String text) {
        Player p = player();
        Component message = MiniMessage.miniMessage().deserialize(manager.sayFormat(),
                Placeholder.unparsed("npc", npc.name()),
                Placeholder.component("message", MiniMessage.miniMessage().deserialize(text,
                        Placeholder.unparsed("player", p == null ? "" : p.getName()),
                        Placeholder.unparsed("npc", npc.name()))));
        Location here = npc.location();
        double range = manager.sayRange();
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.getWorld().equals(here.getWorld()) && viewer.getLocation().distanceSquared(here) <= range * range) {
                viewer.sendMessage(message);
            }
        }
    }

    private void scene(Node.Command c) {
        String name = arg(c, 0, "scene <name> [async]");
        boolean async = c.args().size() > 1 && c.args().get(1).equalsIgnoreCase("async");
        CompletableFuture<SceneManager.Run> future = manager.scenes().play(name);
        waitFor(() -> {
            if (!future.isDone()) {
                return false;
            }
            if (future.isCompletedExceptionally()) {
                try {
                    future.join();
                } catch (RuntimeException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    fail("line " + c.line() + ": " + cause.getMessage());
                }
                return true;
            }
            return async || !future.join().running();
        });
    }

    @Override
    public String toString() {
        return label + " on " + npc.name() + (done ? " (done)" : " at line " + currentLine);
    }
}
