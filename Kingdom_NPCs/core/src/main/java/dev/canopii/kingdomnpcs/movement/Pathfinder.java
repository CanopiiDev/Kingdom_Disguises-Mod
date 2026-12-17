package dev.canopii.kingdomnpcs.movement;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * A* over the block grid for a player-sized walker: 1x2 blocks of free space, steps up one block,
 * drops up to three, climbs ladders and vines, swims through water. Never loads chunks: unloaded
 * chunks count as blocked. Runs on the main thread with a node budget.
 */
public final class Pathfinder {

    /** A point to walk through: feet position (x, z at the block centre, y on the surface). */
    public record Point(double x, double y, double z, boolean climb) {
    }

    public static final int DEFAULT_MAX_NODES = 6000;
    private static final int MAX_DROP = 3;

    private final World world;
    private final int maxNodes;
    private final Map<Long, Boolean> passCache = new HashMap<>();

    public Pathfinder(World world, int maxNodes) {
        this.world = world;
        this.maxNodes = maxNodes;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private boolean loaded(int x, int z) {
        return world.isChunkLoaded(x >> 4, z >> 4);
    }

    private Block block(int x, int y, int z) {
        return world.getBlockAt(x, y, z);
    }

    /** Free space for a body part (air, flowers, open doors, water...). */
    boolean passable(int x, int y, int z) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return false;
        }
        long k = key(x, y, z);
        Boolean cached = passCache.get(k);
        if (cached != null) {
            return cached;
        }
        boolean result;
        if (!loaded(x, z)) {
            result = false;
        } else {
            Block b = block(x, y, z);
            Material type = b.getType();
            result = b.isPassable() && type != Material.LAVA && type != Material.FIRE && type != Material.SOUL_FIRE
                    && type != Material.SWEET_BERRY_BUSH && type != Material.POWDER_SNOW && type != Material.COBWEB;
        }
        passCache.put(k, result);
        return result;
    }

    private boolean climbable(int x, int y, int z) {
        return loaded(x, z) && Tag.CLIMBABLE.isTagged(block(x, y, z).getType());
    }

    private boolean water(int x, int y, int z) {
        return loaded(x, z) && block(x, y, z).getType() == Material.WATER;
    }

    /** Height of the walkable surface of block (x,y,z) above y, or NaN if it cannot be stood on. */
    private double surface(int x, int y, int z) {
        if (!loaded(x, z)) {
            return Double.NaN;
        }
        Block b = block(x, y, z);
        if (b.isPassable()) {
            return Double.NaN;
        }
        Material type = b.getType();
        if (type == Material.LAVA || type == Material.MAGMA_BLOCK || type == Material.CAMPFIRE
                || type == Material.SOUL_CAMPFIRE || type == Material.CACTUS) {
            return Double.NaN;
        }
        BoundingBox box = b.getBoundingBox();
        double height = box.getMaxY() - y;
        if (height > 1.0001 || height <= 0) {
            return height > 1.0001 ? Double.NaN : 1.0;
        }
        return height;
    }

    /** Can a walker stand with its feet in block (x,y,z)? */
    boolean standable(int x, int y, int z) {
        if (!passable(x, y, z) || !passable(x, y + 1, z)) {
            return false;
        }
        return climbable(x, y, z) || water(x, y, z) || !Double.isNaN(surface(x, y - 1, z));
    }

    /** Feet y when standing in block (x,y,z). */
    private double feetY(int x, int y, int z) {
        double s = surface(x, y - 1, z);
        return Double.isNaN(s) ? y : y - 1 + s;
    }

    private static final class Node implements Comparable<Node> {
        final int x;
        final int y;
        final int z;
        final double g;
        final double f;
        final Node parent;

        Node(int x, int y, int z, double g, double f, Node parent) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.g = g;
            this.f = f;
            this.parent = parent;
        }

        @Override
        public int compareTo(Node o) {
            return Double.compare(f, o.f);
        }
    }

    private static double heuristic(int x, int y, int z, int gx, int gy, int gz) {
        int dx = Math.abs(x - gx);
        int dz = Math.abs(z - gz);
        int min = Math.min(dx, dz);
        int max = Math.max(dx, dz);
        return min * 1.4142 + (max - min) + Math.abs(y - gy) * 0.5;
    }

    /**
     * Finds a path from the block containing {@code (sx,sy,sz)} to the one containing the goal.
     *
     * @return the points to walk through (starting after the start block), or null if none found
     */
    public List<Point> find(double sx, double sy, double sz, double gx, double gy, double gz) {
        int ax = (int) Math.floor(sx);
        int ay = (int) Math.floor(sy + 0.01);
        int az = (int) Math.floor(sz);
        int bx = (int) Math.floor(gx);
        int by = (int) Math.floor(gy + 0.01);
        int bz = (int) Math.floor(gz);
        if (!standable(bx, by, bz)) {
            // Allow targets given at the block below the feet (clicked ground).
            if (standable(bx, by + 1, bz)) {
                by++;
            } else {
                return null;
            }
        }
        PriorityQueue<Node> open = new PriorityQueue<>();
        Map<Long, Double> best = new HashMap<>();
        Node start = new Node(ax, ay, az, 0, heuristic(ax, ay, az, bx, by, bz), null);
        open.add(start);
        best.put(key(ax, ay, az), 0.0);
        int expanded = 0;
        Node closest = start;
        double closestH = start.f;
        while (!open.isEmpty() && expanded < maxNodes) {
            Node node = open.poll();
            if (node.g > best.getOrDefault(key(node.x, node.y, node.z), Double.MAX_VALUE)) {
                continue;
            }
            expanded++;
            if (node.x == bx && node.y == by && node.z == bz) {
                return toPoints(node);
            }
            double h = heuristic(node.x, node.y, node.z, bx, by, bz);
            if (h < closestH) {
                closestH = h;
                closest = node;
            }
            for (int[] dir : DIRECTIONS) {
                expand(node, dir[0], dir[1], open, best, bx, by, bz);
            }
            // Climbing.
            if (climbable(node.x, node.y, node.z) || water(node.x, node.y, node.z)) {
                if (passable(node.x, node.y + 2, node.z) && passable(node.x, node.y + 1, node.z)) {
                    push(node, node.x, node.y + 1, node.z, 1.2, open, best, bx, by, bz);
                }
            }
            if (passable(node.x, node.y - 1, node.z)
                    && (climbable(node.x, node.y - 1, node.z) || water(node.x, node.y - 1, node.z))) {
                push(node, node.x, node.y - 1, node.z, 1.0, open, best, bx, by, bz);
            }
        }
        // No full path: walk as close as possible if that gets us noticeably nearer.
        return closest != start && closestH < 2.0 ? toPoints(closest) : null;
    }

    private static final int[][] DIRECTIONS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private void expand(Node node, int dx, int dz, PriorityQueue<Node> open, Map<Long, Double> best,
                        int bx, int by, int bz) {
        int nx = node.x + dx;
        int nz = node.z + dz;
        boolean diagonal = dx != 0 && dz != 0;
        double base = diagonal ? 1.4142 : 1.0;
        if (diagonal) {
            // No corner cutting: both orthogonal neighbours must be free at body height.
            if (!passable(node.x + dx, node.y, node.z) || !passable(node.x + dx, node.y + 1, node.z)
                    || !passable(node.x, node.y, node.z + dz) || !passable(node.x, node.y + 1, node.z + dz)) {
                return;
            }
        }
        double cost = base + (water(nx, node.y, nz) ? 1.5 : 0);
        if (standable(nx, node.y, nz)) {
            push(node, nx, node.y, nz, cost, open, best, bx, by, bz);
            return;
        }
        if (diagonal) {
            return; // only straight steps up and down
        }
        // Step or jump up one block.
        if (passable(node.x, node.y + 2, node.z) && standable(nx, node.y + 1, nz)) {
            push(node, nx, node.y + 1, nz, cost + 0.8, open, best, bx, by, bz);
            return;
        }
        // Drop down.
        if (passable(nx, node.y, nz) && passable(nx, node.y + 1, nz)) {
            for (int drop = 1; drop <= MAX_DROP; drop++) {
                int ny = node.y - drop;
                if (standable(nx, ny, nz)) {
                    push(node, nx, ny, nz, cost + 0.3 * drop, open, best, bx, by, bz);
                    return;
                }
                if (!passable(nx, ny, nz)) {
                    return;
                }
            }
        }
    }

    private void push(Node parent, int x, int y, int z, double cost, PriorityQueue<Node> open, Map<Long, Double> best,
                      int bx, int by, int bz) {
        double g = parent.g + cost;
        long k = key(x, y, z);
        if (g >= best.getOrDefault(k, Double.MAX_VALUE)) {
            return;
        }
        best.put(k, g);
        open.add(new Node(x, y, z, g, g + heuristic(x, y, z, bx, by, bz), parent));
    }

    private List<Point> toPoints(Node end) {
        List<Point> points = new ArrayList<>();
        for (Node n = end; n.parent != null; n = n.parent) {
            boolean climb = n.parent.x == n.x && n.parent.z == n.z;
            points.add(new Point(n.x + 0.5, feetY(n.x, n.y, n.z), n.z + 0.5, climb));
        }
        Collections.reverse(points);
        return smooth(points);
    }

    /** Removes intermediate points on straight flat runs so the walker does not zig-zag. */
    private static List<Point> smooth(List<Point> points) {
        if (points.size() < 3) {
            return points;
        }
        List<Point> out = new ArrayList<>();
        out.add(points.get(0));
        for (int i = 1; i < points.size() - 1; i++) {
            Point prev = out.get(out.size() - 1);
            Point cur = points.get(i);
            Point next = points.get(i + 1);
            boolean flat = prev.y() == cur.y() && cur.y() == next.y() && !cur.climb() && !next.climb();
            double d1x = cur.x() - prev.x();
            double d1z = cur.z() - prev.z();
            double d2x = next.x() - cur.x();
            double d2z = next.z() - cur.z();
            boolean straight = Math.abs(d1x * d2z - d1z * d2x) < 1e-6 && d1x * d2x + d1z * d2z > 0;
            if (!(flat && straight)) {
                out.add(cur);
            }
        }
        out.add(points.get(points.size() - 1));
        return out;
    }
}
