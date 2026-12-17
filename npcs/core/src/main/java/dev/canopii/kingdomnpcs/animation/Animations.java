package dev.canopii.kingdomnpcs.animation;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.npc.NpcPose;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.npc.RenderState;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * Built-in animations. Each is an overlay that runs for a fixed number of ticks on top of the
 * NPC's current activity. What each one really does on the client:
 * <ul>
 *   <li>punch, sword: one arm swing (the held item is shown as held);</li>
 *   <li>wave: repeated arm swings while looking slightly up (an approximation: vanilla player
 *       models have no wave pose);</li>
 *   <li>point: turns to the target and swings once, then holds the gaze (approximation: there is
 *       no pointing pose);</li>
 *   <li>bow, crossbow, eat, drink, block (shield): the real "using item" animation. If the NPC
 *       does not hold a suitable item, one is put in its hand for the duration;</li>
 *   <li>nod, shake, lookaround: head rotation only;</li>
 *   <li>jump: vanilla jump physics (0.42 up, gravity 0.08, drag 0.98);</li>
 *   <li>sneak, sit, lie: hold that pose for the duration.</li>
 * </ul>
 */
public final class Animations {

    public static final List<String> BUILT_IN = List.of("wave", "point", "punch", "sword", "bow", "crossbow", "eat",
            "drink", "block", "nod", "shake", "lookaround", "jump", "sneak", "sit", "lie", "hurt");

    private volatile double sitOffset;

    public Animations(double sitOffset) {
        this.sitOffset = sitOffset;
    }

    public void sitOffset(double value) {
        this.sitOffset = value;
    }

    /**
     * Creates a built-in animation.
     *
     * @param ticks  duration or repeat count where it applies; values below 1 mean the default
     * @param target where to point or look (point), or null
     */
    public NpcDriver create(String name, int ticks, Location target) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "punch", "sword" -> swings(name, 1, 6, 0f);
            case "wave" -> swings("wave", ticks > 0 ? ticks : 4, 5, -20f);
            case "point" -> point(target, ticks > 0 ? ticks : 30);
            case "bow" -> use("bow", ticks > 0 ? ticks : 22, Material.BOW, m -> m == Material.BOW);
            case "crossbow" -> use("crossbow", ticks > 0 ? ticks : 27, Material.CROSSBOW, m -> m == Material.CROSSBOW);
            case "eat" -> use("eat", ticks > 0 ? ticks : 32, Material.BREAD, Material::isEdible);
            case "drink" -> use("drink", ticks > 0 ? ticks : 32, Material.POTION,
                    m -> m == Material.POTION || m == Material.MILK_BUCKET || m == Material.HONEY_BOTTLE);
            case "block" -> use("block", ticks > 0 ? ticks : 40, Material.SHIELD, m -> m == Material.SHIELD);
            case "nod" -> nod(ticks > 0 ? ticks : 2);
            case "shake" -> shake(ticks > 0 ? ticks : 2);
            case "lookaround" -> lookAround(ticks > 0 ? ticks : 80);
            case "jump" -> jump();
            case "sneak" -> hold("sneak", ticks > 0 ? ticks : 40, s -> {
                s.sneaking = true;
                s.pose = NpcPose.CROUCHING;
            });
            case "sit" -> sit(ticks > 0 ? ticks : 100);
            case "lie" -> hold("lie", ticks > 0 ? ticks : 100, s -> s.pose = NpcPose.SLEEPING);
            case "hurt" -> new Overlay("hurt", 1) {
                @Override
                protected void apply(LiveNpc npc, int t) {
                    npc.hurt();
                }
            };
            default -> throw new IllegalArgumentException("Unknown animation '" + name + "'");
        };
    }

    public static boolean isBuiltIn(String name) {
        return BUILT_IN.contains(name.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------ implementations

    private static Overlay swings(String name, int count, int interval, float pitch) {
        return new Overlay(name, count * interval) {
            @Override
            protected void apply(LiveNpc npc, int t) {
                if (t % interval == 0) {
                    npc.swing(false);
                }
                if (pitch != 0f) {
                    npc.state().pitch = basePitch + pitch * (float) Math.sin(Math.PI * Math.min(1.0, (t + 1) / 6.0));
                }
            }
        };
    }

    private static Overlay point(Location target, int duration) {
        return new Overlay("point", duration) {
            @Override
            protected void apply(LiveNpc npc, int t) {
                RenderState s = npc.state();
                if (target != null && target.getWorld() == s.world) {
                    double dx = target.getX() - s.x;
                    double dy = target.getY() - (s.y + 1.62);
                    double dz = target.getZ() - s.z;
                    s.yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                    s.headYaw = s.yaw;
                    s.pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                }
                if (t == 2) {
                    npc.swing(false);
                }
            }

            @Override
            protected void restore(LiveNpc npc) {
                super.restore(npc);
                npc.state().yaw = baseYaw;
            }
        };
    }

    private static Overlay use(String name, int duration, Material fallback,
                               java.util.function.Predicate<Material> suitable) {
        return new Overlay(name, duration) {
            private ItemStack previous;
            private ItemStack placed;

            @Override
            protected void start(LiveNpc npc) {
                ItemStack held = npc.state().equipment.get(NpcSlot.MAIN_HAND);
                if (held == null || held.isEmpty() || !suitable.test(held.getType())) {
                    previous = held;
                    placed = new ItemStack(fallback);
                    npc.state().setEquipment(NpcSlot.MAIN_HAND, placed);
                }
            }

            @Override
            protected void apply(LiveNpc npc, int t) {
                npc.state().hand = 1;
            }

            @Override
            public void stopped(LiveNpc npc, StopReason reason) {
                npc.state().hand = 0;
                if (placed != null && npc.state().equipment.get(NpcSlot.MAIN_HAND) == placed) {
                    npc.state().setEquipment(NpcSlot.MAIN_HAND, previous == null ? ItemStack.empty() : previous);
                }
            }
        };
    }

    private static Overlay nod(int times) {
        return new Overlay("nod", times * 10) {
            @Override
            protected void apply(LiveNpc npc, int t) {
                npc.state().pitch = basePitch + 22f * (float) Math.sin(Math.PI * (t % 10) / 5.0) * (t % 10 < 5 ? 1 : 0.4f);
            }
        };
    }

    private static Overlay shake(int times) {
        return new Overlay("shake", times * 12) {
            @Override
            protected void apply(LiveNpc npc, int t) {
                npc.state().headYaw = baseHead + 35f * (float) Math.sin(2 * Math.PI * t / 12.0);
            }
        };
    }

    private static Overlay lookAround(int duration) {
        return new Overlay("lookaround", duration) {
            @Override
            protected void apply(LiveNpc npc, int t) {
                double phase = 2 * Math.PI * t / duration;
                npc.state().headYaw = baseHead + 60f * (float) Math.sin(phase);
                npc.state().pitch = basePitch - 8f * (float) Math.sin(phase * 2);
            }
        };
    }

    private static Overlay jump() {
        // Vanilla jump physics, precomputed.
        double[] heights = new double[40];
        double y = 0;
        double vy = 0.42;
        int n = 0;
        while (n < heights.length) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
            if (y <= 0) {
                heights[n++] = 0;
                break;
            }
            heights[n++] = y;
        }
        int length = n;
        return new Overlay("jump", length) {
            @Override
            protected void apply(LiveNpc npc, int t) {
                RenderState s = npc.state();
                s.y = baseY + heights[t];
                s.onGround = heights[t] <= 0;
            }

            @Override
            protected void restore(LiveNpc npc) {
                super.restore(npc);
                npc.state().onGround = true;
            }
        };
    }

    private interface StateEdit {
        void apply(RenderState state);
    }

    private static Overlay hold(String name, int duration, StateEdit edit) {
        return new Overlay(name, duration) {
            private boolean sneaking;
            private NpcPose pose;

            @Override
            protected void start(LiveNpc npc) {
                sneaking = npc.state().sneaking;
                pose = npc.state().pose;
            }

            @Override
            protected void apply(LiveNpc npc, int t) {
                edit.apply(npc.state());
            }

            @Override
            protected void restore(LiveNpc npc) {
                super.restore(npc);
                npc.state().sneaking = sneaking;
                npc.state().pose = pose;
            }
        };
    }

    private Overlay sit(int duration) {
        return new Overlay("sit", duration) {
            private boolean riding;

            @Override
            protected void start(LiveNpc npc) {
                riding = npc.state().riding;
            }

            @Override
            protected void apply(LiveNpc npc, int t) {
                RenderState s = npc.state();
                s.riding = true;
                s.y = baseY + sitOffset;
            }

            @Override
            protected void restore(LiveNpc npc) {
                super.restore(npc);
                npc.state().riding = riding;
            }
        };
    }
}
