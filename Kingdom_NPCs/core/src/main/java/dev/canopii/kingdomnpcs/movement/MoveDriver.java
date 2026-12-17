package dev.canopii.kingdomnpcs.movement;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.npc.NpcPose;
import dev.canopii.kingdomnpcs.npc.RenderState;
import dev.canopii.kingdomnpcs.recording.FrameSample;

import java.util.List;
import java.util.Locale;

/**
 * Walks an NPC along a path at vanilla player speeds. The client animates arms and legs from the
 * movement itself, so only position, rotation and the sprint/sneak flags are synthesised.
 */
public final class MoveDriver implements NpcDriver {

    public enum Gait {
        WALK(0.21585), SPRINT(0.2806), SNEAK(0.06475);

        /** Blocks per tick (vanilla on flat ground without effects). */
        final double speed;

        Gait(double speed) {
            this.speed = speed;
        }

        public static Gait parse(String text) {
            return switch (text.toLowerCase(Locale.ROOT)) {
                case "walk" -> WALK;
                case "run", "sprint" -> SPRINT;
                case "sneak", "crouch" -> SNEAK;
                default -> throw new IllegalArgumentException("Unknown gait '" + text + "' (walk, run, sneak)");
            };
        }
    }

    private static final double CLIMB_SPEED = 0.1176;
    private static final float MAX_TURN = 25f;

    private final List<Pathfinder.Point> path;
    private final Gait gait;
    private final Float finalYaw;
    private int index;
    private double segmentProgress;
    private double startX;
    private double startY;
    private double startZ;
    private boolean begun;
    private boolean reachedEnd;
    private int settle;

    /**
     * @param finalYaw direction to face after arriving, or null to keep the walking direction
     */
    public MoveDriver(List<Pathfinder.Point> path, Gait gait, Float finalYaw) {
        if (path.isEmpty()) {
            throw new IllegalArgumentException("Empty path");
        }
        this.path = List.copyOf(path);
        this.gait = gait;
        this.finalYaw = finalYaw;
    }

    public int remainingPoints() {
        return path.size() - index;
    }

    @Override
    public boolean tick(LiveNpc npc) {
        RenderState s = npc.state();
        if (!begun) {
            begun = true;
            startX = s.x;
            startY = s.y;
            startZ = s.z;
            s.riding = false;
            s.pose = gait == Gait.SNEAK ? NpcPose.CROUCHING : NpcPose.STANDING;
            s.sleepingPos = null;
        }
        if (reachedEnd) {
            s.sprinting = false;
            if (finalYaw != null) {
                s.yaw = turn(s.yaw, finalYaw);
                s.headYaw = s.yaw;
            }
            s.pitch = approach(s.pitch, 0f, 6f);
            return settle-- > 0;
        }
        double budget = gait.speed;
        while (budget > 0 && index < path.size()) {
            Pathfinder.Point target = path.get(index);
            double dx = target.x() - startX;
            double dy = target.y() - startY;
            double dz = target.z() - startZ;
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            double length = target.climb() || horizontal < 1e-6 ? Math.abs(dy) : horizontal;
            double speedScale = target.climb() ? CLIMB_SPEED / gait.speed : 1.0;
            double remaining = (1.0 - segmentProgress) * length;
            double step = budget * speedScale;
            if (length < 1e-6 || step >= remaining) {
                budget -= length < 1e-6 ? 0 : remaining / speedScale;
                startX = target.x();
                startY = target.y();
                startZ = target.z();
                segmentProgress = 0;
                index++;
                continue;
            }
            segmentProgress += step / length;
            budget = 0;
        }
        double x;
        double y;
        double z;
        boolean airborne = false;
        if (index >= path.size()) {
            Pathfinder.Point last = path.get(path.size() - 1);
            x = last.x();
            y = last.y();
            z = last.z();
            reachedEnd = true;
            settle = finalYaw != null ? 8 : 0;
        } else {
            Pathfinder.Point target = path.get(index);
            double a = segmentProgress;
            x = startX + (target.x() - startX) * a;
            z = startZ + (target.z() - startZ) * a;
            double rise = target.y() - startY;
            if (target.climb()) {
                y = startY + rise * a;
            } else if (rise > 0.6) {
                // Jump up: rise early in the segment with a small arc.
                double up = Math.min(1.0, a * 1.8);
                y = startY + rise * up + Math.sin(Math.PI * Math.min(1.0, a * 1.2)) * 0.25;
                airborne = a < 0.8;
            } else if (rise < -0.6) {
                // Walk off the edge, then fall.
                double fall = Math.max(0, (a - 0.3) / 0.7);
                y = startY + rise * fall * fall;
                airborne = a > 0.3;
            } else {
                y = startY + rise * a;
            }
            float desired = (float) Math.toDegrees(Math.atan2(-(target.x() - startX), target.z() - startZ));
            if (!target.climb() && Math.abs(target.x() - startX) + Math.abs(target.z() - startZ) > 1e-6) {
                s.yaw = turn(s.yaw, desired);
                s.headYaw = s.yaw;
            }
        }
        s.x = x;
        s.y = y;
        s.z = z;
        s.onGround = !airborne;
        s.sprinting = gait == Gait.SPRINT && !reachedEnd;
        s.sneaking = gait == Gait.SNEAK;
        s.pitch = approach(s.pitch, 0f, 6f);
        return true;
    }

    private static float turn(float from, float to) {
        float diff = FrameSample.wrapDegrees(to - from);
        if (Math.abs(diff) <= MAX_TURN) {
            return FrameSample.wrapDegrees(to);
        }
        return FrameSample.wrapDegrees(from + Math.signum(diff) * MAX_TURN);
    }

    private static float approach(float from, float to, float max) {
        float diff = to - from;
        return Math.abs(diff) <= max ? to : from + Math.signum(diff) * max;
    }

    @Override
    public void stopped(LiveNpc npc, StopReason reason) {
        RenderState s = npc.state();
        s.sprinting = false;
        if (gait == Gait.SNEAK) {
            s.sneaking = false;
            s.pose = NpcPose.STANDING;
        }
        s.onGround = true;
    }

    @Override
    public String describe() {
        return gait.name().toLowerCase(Locale.ROOT) + " (" + remainingPoints() + " points left)";
    }
}
