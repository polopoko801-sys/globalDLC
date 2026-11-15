package thunder.hack.utility.player;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;
import java.util.function.Predicate;

/**
 * A small Baritone-style A* over the positions a player can stand in. Moves: walk to a neighbour, step up one block
 * (jump), drop down up to three blocks, pillar straight up (with filler blocks), dig straight down - and any of them
 * may break the blocks in the way first, priced by how hard they are. Lava, unbreakable blocks and long falls are
 * never part of a path, so a bot that fell into a hole digs or builds its way out instead of walking into a wall.
 */
public final class BotPathfinder {
    private BotPathfinder() {
    }

    public enum Move {Start, Traverse, Ascend, Descend, Pillar, DigDown, Bridge}

    public record Step(BlockPos pos, Move move) {
    }

    /** What the search may do and where it has to get. */
    public static final class Request {
        public BlockPos start;
        /** Reached when the eyes standing at a position are this close to {@link #target}'s centre. */
        public BlockPos target;
        public double reach = 4.5;
        public boolean canPillar;
        /** Place filler blocks to cross a gap, then (if removeBridges) dig them out again. */
        public boolean canBridge;
        public boolean canBreak = true;
        public boolean avoidLava = true;
        /** Blocks the path must not break (e.g. the target itself when it should be dug from a distance). */
        public Predicate<BlockPos> protectedBlock = p -> false;
        public int maxNodes = 50_000;
        public int maxRange = 160;
        /** Weighted A*: >1 finds a route much faster (digs toward the goal sooner), at a little extra length. */
        public double heuristicWeight = 2.6;
    }

    private static final double INF = Double.POSITIVE_INFINITY;
    private static final double EYE = 1.62;

    private static final class Node {
        final BlockPos pos;
        final Move move;
        double g, f;
        Node parent;
        boolean closed;

        Node(BlockPos pos, Move move) {
            this.pos = pos;
            this.move = move;
        }
    }

    /** @return the steps from the start (exclusive) to a position the target can be reached from; null when none. */
    public static List<Step> find(Request r) {
        World w = MinecraftClient.getInstance().world;
        if (w == null || r.start == null || r.target == null) return null;
        Map<BlockPos, Node> nodes = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        Node start = new Node(r.start, Move.Start);
        start.g = 0;
        start.f = h(r, r.start);
        nodes.put(r.start, start);
        open.add(start);
        Node bestPartial = start;
        int expanded = 0;
        while (!open.isEmpty() && expanded < r.maxNodes) {
            Node cur = open.poll();
            if (cur.closed || nodes.get(cur.pos) != cur) continue; // stale entry: a cheaper way here was found
            cur.closed = true;
            expanded++;
            if (goal(r, cur.pos)) return build(cur);
            if (h(r, cur.pos) < h(r, bestPartial.pos)) bestPartial = cur;
            for (Node next : neighbours(w, r, cur.pos)) {
                if (Math.abs(next.pos.getX() - r.start.getX()) > r.maxRange || Math.abs(next.pos.getZ() - r.start.getZ()) > r.maxRange)
                    continue;
                double g = cur.g + next.g; // next.g carries the move cost here
                Node known = nodes.get(next.pos);
                if (known != null && (known.closed || known.g <= g)) continue;
                next.g = g;
                next.f = g + h(r, next.pos);
                next.parent = cur;
                nodes.put(next.pos, next);
                open.add(next);
            }
        }
        // no full path within the budget: go as close as it got (the caller re-plans from there)
        return bestPartial == start ? null : build(bestPartial);
    }

    private static List<Step> build(Node end) {
        LinkedList<Step> out = new LinkedList<>();
        for (Node n = end; n != null && n.move != Move.Start; n = n.parent) out.addFirst(new Step(n.pos, n.move));
        return new ArrayList<>(out);
    }

    public static boolean goal(Request r, BlockPos feet) {
        Vec3d eyes = new Vec3d(feet.getX() + 0.5, feet.getY() + EYE, feet.getZ() + 0.5);
        return eyes.squaredDistanceTo(r.target.toCenterPos()) <= (r.reach - 0.4) * (r.reach - 0.4)
                && !feet.equals(r.target) && !feet.up().equals(r.target);
    }

    private static double h(Request r, BlockPos p) {
        Vec3d eyes = new Vec3d(p.getX() + 0.5, p.getY() + EYE, p.getZ() + 0.5);
        double d = Math.sqrt(eyes.squaredDistanceTo(r.target.toCenterPos())) - (r.reach - 0.4);
        return Math.max(0, d) * r.heuristicWeight;
    }

    private static List<Node> neighbours(World w, Request r, BlockPos cur) {
        List<Node> out = new ArrayList<>(12);
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = cur.offset(d);
            // walk: floor under the neighbour, room for the body (breaking what is in the way)
            if (floor(w, n.down())) {
                double c = 1 + breakCost(w, r, n) + breakCost(w, r, n.up());
                if (c < INF) out.add(node(n, Move.Traverse, c));
            }
            // step up: the neighbour is the new floor; head room above us for the jump
            if (floor(w, n) && !passable(w, n)) {
                BlockPos up = n.up();
                double c = 2 + breakCost(w, r, cur.up(2)) + breakCost(w, r, up) + breakCost(w, r, up.up());
                if (c < INF) out.add(node(up, Move.Ascend, c));
            }
            // bridge: the neighbour is a gap (no floor) - place a block and step onto it
            if (r.canBridge && passable(w, n) && passable(w, n.up()) && !floor(w, n.down())
                    && breakCost(w, r, n) == 0 && breakCost(w, r, n.up()) == 0 && floor(w, cur.down())) {
                out.add(node(n, Move.Bridge, 4));
            }
            // drop: step off into an open column and land within three blocks
            if (passable(w, n) && passable(w, n.up()) && !floor(w, n.down())) {
                for (int k = 1; k <= 3; k++) {
                    BlockPos land = n.down(k);
                    if (!passable(w, land)) break;
                    if (lava(w, land)) break;
                    if (floor(w, land.down())) {
                        out.add(node(land, Move.Descend, 1 + k * 0.6));
                        break;
                    }
                }
            }
        }
        // build up under ourselves
        if (r.canPillar) {
            double c = 7 + breakCost(w, r, cur.up(2));
            if (c < INF) out.add(node(cur.up(), Move.Pillar, c));
        }
        // dig straight down onto the block below that
        BlockPos below = cur.down();
        if (r.canBreak && !passable(w, below) && floor(w, below.down()) && !lava(w, below.down())) {
            double c = 2 + breakCost(w, r, below);
            if (c < INF) out.add(node(below, Move.DigDown, c));
        }
        return out;
    }

    private static Node node(BlockPos p, Move m, double cost) {
        Node n = new Node(p.toImmutable(), m);
        n.g = cost;
        return n;
    }

    public static boolean passable(World w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        return s.getCollisionShape(w, p).isEmpty() && !s.getFluidState().isIn(FluidTags.LAVA);
    }

    public static boolean floor(World w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        return !s.getCollisionShape(w, p).isEmpty() && !s.isOf(Blocks.MAGMA_BLOCK) && !s.isOf(Blocks.CACTUS)
                && !s.getFluidState().isIn(FluidTags.LAVA);
    }

    private static boolean lava(World w, BlockPos p) {
        return w.getFluidState(p).isIn(FluidTags.LAVA);
    }

    /** 0 when there is nothing to break, INF when it must not or cannot be broken. */
    public static double breakCost(World w, Request r, BlockPos p) {
        if (passable(w, p)) return w.getFluidState(p).isEmpty() ? 0 : 3; // water: allowed, but slow
        if (!r.canBreak || r.protectedBlock.test(p)) return INF;
        BlockState s = w.getBlockState(p);
        float hardness = s.getHardness(w, p);
        if (hardness < 0 || s.isOf(Blocks.BEDROCK) || !s.getFluidState().isEmpty()) return INF;
        if (r.avoidLava)
            for (Direction d : Direction.values()) if (lava(w, p.offset(d))) return INF;
        // sand / gravel above would fall into the gap: still possible, just dearer
        double falling = w.getBlockState(p.up()).getBlock() instanceof net.minecraft.block.FallingBlock ? 4 : 0;
        return 1.0 + hardness * 1.1 + falling;
    }
}
