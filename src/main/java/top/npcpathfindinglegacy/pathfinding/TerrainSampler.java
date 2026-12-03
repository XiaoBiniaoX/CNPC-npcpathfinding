package top.npcpathfindinglegacy.pathfinding;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.NpcPathfindingConfig;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.attachment.SupportDirection;
import top.npcpathfindinglegacy.attachment.SupportGeometry;
import top.npcpathfindinglegacy.attachment.SurfaceSnapshot;

/** All world queries live here and must run on the logical server thread. */
final class TerrainSampler {
    private final EntityNPCInterface npc;
    private final Level level;

    TerrainSampler(EntityNPCInterface npc, Level level) { this.npc = npc; this.level = level; }

    private AABB planningBody() {
        return npc.ais instanceof IDataAIPathfinding data && data.npcpathfindinglegacy$getMode() == 2
            ? AttachmentState.of(npc).localBox() : npc.getBoundingBox();
    }

    boolean loaded(BlockPos pos) {
        return pos != null && pos.getY() >= level.getMinBuildHeight()
            && pos.getY() < level.getMaxBuildHeight() && level.hasChunkAt(pos);
    }

    int classify(BlockPos pos) {
        if (!loaded(pos)) return 0;
        BlockState state = level.getBlockState(pos);
        if (NpcPathfindingConfig.isBlacklisted(state.getBlock())
            || state.getFluidState().is(FluidTags.LAVA)
            || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
            || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
            || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
            || (state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE))
                && state.getValue(net.minecraft.world.level.block.CampfireBlock.LIT)) return 0;
        boolean ladder = state.is(BlockTags.CLIMBABLE) || state.isLadder(level, pos, npc);
        boolean water = state.getFluidState().is(FluidTags.WATER);
        VoxelShape shape = state.getCollisionShape(level, pos);
        int flags = ladder ? TerrainSnapshot.LADDER : 0;
        if (water) {
            if (npc.ais != null && npc.ais.canSwim) flags |= TerrainSnapshot.BODY | TerrainSnapshot.WATER;
            return flags;
        }
        boolean snow = GroundSurface.snowHeight(level,pos) >= 0;
        if (shape.isEmpty() || snow || ladder || interactableDoor(state)
            || NpcPathfindingConfig.isWhitelisted(state.getBlock())) flags |= TerrainSnapshot.BODY;
        if (!shape.isEmpty() && (flags & TerrainSnapshot.BODY) == 0) {
            if (TerrainSnapshot.hasSupportTop(shape.bounds().maxY)) flags |= TerrainSnapshot.SUPPORT;
            if (!ladder) {
                if (state.isFaceSturdy(level, pos, Direction.NORTH)) flags |= TerrainSnapshot.WALL_NORTH;
                if (state.isFaceSturdy(level, pos, Direction.SOUTH)) flags |= TerrainSnapshot.WALL_SOUTH;
                if (state.isFaceSturdy(level, pos, Direction.WEST)) flags |= TerrainSnapshot.WALL_WEST;
                if (state.isFaceSturdy(level, pos, Direction.EAST)) flags |= TerrainSnapshot.WALL_EAST;
            }
        }
        // Fences and closed gates protrude into the cell above their block.
        BlockPos below = pos.below();
        if ((flags & TerrainSnapshot.BODY) != 0 && loaded(below)) {
            VoxelShape lowerShape = level.getBlockState(below).getCollisionShape(level, below);
            if (!lowerShape.isEmpty() && lowerShape.bounds().maxY > 1.0
                && lowerShape.bounds().minY < 2.0) flags &= ~TerrainSnapshot.BODY;
        }
        return flags;
    }

    boolean bodyClear(BlockPos feet) {
        double floor = GroundSurface.bodyY(level, feet);
        AABB body = planningBody();
        TerrainSnapshot.NodeOffset offset = nodeOffset(feet);
        double halfX = body.getXsize() / 2, halfZ = body.getZsize() / 2;
        for (int y = feet.getY(); y <= (int)Math.floor(floor + body.getYsize() - 1.0E-6); y++) {
            for (int x = (int)Math.floor(feet.getX() + 0.5 + offset.x() - halfX + 1.0E-6); x <= (int)Math.floor(feet.getX() + 0.5 + offset.x() + halfX - 1.0E-6); x++) {
                for (int z = (int)Math.floor(feet.getZ() + 0.5 + offset.z() - halfZ + 1.0E-6); z <= (int)Math.floor(feet.getZ() + 0.5 + offset.z() + halfZ - 1.0E-6); z++) {
                    BlockPos cell = new BlockPos(x, y, z);
                    double snow=GroundSurface.snowHeight(level,cell);
                    if ((classify(cell)&TerrainSnapshot.BODY)==0 || snow>0 && cell.getY()+snow>floor+1.0E-6) return false;
                }
            }
        }
        return true;
    }

    boolean standable(BlockPos feet, boolean ladders) {
        if (!bodyClear(feet)) return false;
        int flags = classify(feet), support = classify(feet.below());
        return (support & TerrainSnapshot.SUPPORT) != 0
            || (flags & TerrainSnapshot.WATER) != 0
            || (ladders && ((flags | support) & TerrainSnapshot.LADDER) != 0);
    }

    boolean ladder(BlockPos feet) {
        return ((classify(feet) | classify(feet.below())) & TerrainSnapshot.LADDER) != 0;
    }

    private TerrainSnapshot.NodeOffset nodeOffset(BlockPos feet) {
        BlockPos rung = (classify(feet) & TerrainSnapshot.LADDER) != 0 ? feet : feet.below();
        boolean ladder = (classify(rung) & TerrainSnapshot.LADDER) != 0;
        boolean wallMode = ((IDataAIPathfinding) npc.ais).npcpathfindinglegacy$getMode() == 2;
        if (!ladder && !wallMode) return TerrainSnapshot.NodeOffset.ZERO;
        AABB body = planningBody();
        Direction wall = null;
        double surface = 0;
        if (ladder) {
            VoxelShape shape = level.getBlockState(rung).getCollisionShape(level, rung);
            if (!shape.isEmpty()) {
                AABB bounds = shape.bounds();
                if (bounds.getXsize() < 0.5 && bounds.getZsize() >= 0.5) {
                    wall = bounds.minX < 0.5 ? Direction.WEST : Direction.EAST;
                    surface = wall == Direction.WEST ? bounds.maxX : 1 - bounds.minX;
                } else if (bounds.getZsize() < 0.5 && bounds.getXsize() >= 0.5) {
                    wall = bounds.minZ < 0.5 ? Direction.NORTH : Direction.SOUTH;
                    surface = wall == Direction.NORTH ? bounds.maxZ : 1 - bounds.minZ;
                }
            } else wall = wallDirection(rung);
        } else {
            int walls = wallMask(feet);
            double x = 0, z = 0;
            for (int i = 0; i < TerrainSnapshot.HORIZONTAL.length; i++) {
                if ((walls & (1 << i)) == 0) continue;
                int[] d = TerrainSnapshot.HORIZONTAL[i];
                double half = (d[0] != 0 ? body.getXsize() : body.getZsize()) / 2;
                double distance = Math.max(0, half + 0.001 - 0.5);
                x -= d[0] * distance; z -= d[1] * distance;
            }
            return new TerrainSnapshot.NodeOffset(x, z);
        }
        if (wall == null) return TerrainSnapshot.NodeOffset.ZERO;
        double half = (wall == Direction.WEST || wall == Direction.EAST ? body.getXsize() : body.getZsize()) / 2;
        double distance = Math.max(0, surface + half + 0.001 - 0.5);
        return new TerrainSnapshot.NodeOffset(-wall.getStepX() * distance, -wall.getStepZ() * distance);
    }

    Vec3 nodePosition(BlockPos feet) {
        TerrainSnapshot.NodeOffset offset = nodeOffset(feet);
        return new Vec3(feet.getX() + 0.5 + offset.x(), standY(feet), feet.getZ() + 0.5 + offset.z());
    }

    double standY(BlockPos feet) {
        if (GroundSurface.snowHeight(level,feet) >= 0) return GroundSurface.bodyY(level,feet);
        BlockPos support = feet.below();
        if (!loaded(support) || (classify(support) & TerrainSnapshot.SUPPORT) == 0) return feet.getY();
        VoxelShape shape = level.getBlockState(support).getCollisionShape(level, support);
        return shape.isEmpty() ? feet.getY() : support.getY() + shape.max(Direction.Axis.Y);
    }

    BlockPos feetPosition() {
        return feetPosition(npc);
    }

    BlockPos feetPosition(Entity entity) {
        if (entity == npc && npc.ais instanceof IDataAIPathfinding data && data.npcpathfindinglegacy$getMode() == 2) {
            AttachmentState attachment = AttachmentState.of(npc);
            SupportDirection normal = attachment.up();
            BlockPos origin = BlockPos.containing(npc.getX() + normal.x * 0.05,
                npc.getY() + normal.y * 0.05,
                npc.getZ() + normal.z * 0.05);
            if (attachment.attached()) {
                if (surfaceValid(origin, normal)) return origin;
                BlockPos best = null;
                double distance = Double.MAX_VALUE;
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    BlockPos candidate = origin.offset(dx, dy, dz);
                    if (!surfaceValid(candidate, normal)) continue;
                    double candidateDistance = surfaceFoot(candidate, normal).distanceToSqr(npc.position());
                    if (candidateDistance < distance) { distance = candidateDistance; best = candidate; }
                }
                if (best != null) return best;
            }
            return origin;
        }
        double actualY = entity.getBoundingBox().minY;
        BlockPos pos = BlockPos.containing(entity.getX(), actualY + 0.05, entity.getZ());
        // Wide models can occupy an attachment cell while their center stays in the next cell.
        if (entity == npc) {
            boolean wallMode = ((IDataAIPathfinding) npc.ais).npcpathfindinglegacy$getMode() == 2;
            AABB body = entity.getBoundingBox();
            BlockPos closest = pos;
            double distance = wallMode ? Double.MAX_VALUE : 0.09;
            for (int x = (int)Math.floor(body.minX); x <= (int)Math.floor(body.maxX); x++) {
                for (int z = (int)Math.floor(body.minZ); z <= (int)Math.floor(body.maxZ); z++) {
                    BlockPos candidate = new BlockPos(x, pos.getY(), z);
                    BlockPos attachment = wallMode && wallDirection(candidate) == null ? candidate.below() : candidate;
                    if (!ladder(candidate) && !(wallMode && wallDirection(attachment) != null && bodyClear(candidate))) continue;
                    Vec3 target = nodePosition(wallMode ? attachment : candidate);
                    double dx = target.x - entity.getX(), dz = target.z - entity.getZ();
                    if (dx * dx + dz * dz <= distance) { distance = dx * dx + dz * dz; closest = candidate; }
                }
            }
            if (!closest.equals(pos)) return closest;
        }
        if (entity.onGround() && (classify(pos) & TerrainSnapshot.SUPPORT) != 0) {
            pos = pos.above();
        }
        // The body can still be supported by a pad when its center is just beyond that pad's edge.
        if (entity.onGround() && !standable(pos, true)) {
            BlockPos best = pos;
            double limit = Double.MAX_VALUE;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos side = pos.offset(dx, 0, dz);
                    if (!standable(side, true) || Math.abs(standY(side) - actualY) > 0.1) continue;
                    AABB body = entity.getBoundingBox();
                    if (body.maxX <= side.getX() || body.minX >= side.getX() + 1
                        || body.maxZ <= side.getZ() || body.minZ >= side.getZ() + 1) continue;
                    double x = side.getX() + 0.5 - entity.getX(), z = side.getZ() + 0.5 - entity.getZ();
                    double distance = x * x + z * z;
                    if (distance < limit) { limit = distance; best = side; }
                }
            }
            pos = best;
        }
        return pos;
    }

    private boolean interactableDoor(BlockState state) {
        return state.is(BlockTags.WOODEN_DOORS) && npc.ais != null
            && (npc.ais.doorInteract == 0 || npc.ais.doorInteract == 1);
    }

    boolean interactableDoor(BlockPos pos) {
        return loaded(pos) && interactableDoor(level.getBlockState(pos))
            && !level.getBlockState(pos).getValue(net.minecraft.world.level.block.DoorBlock.OPEN);
    }

    Direction wallDirection(BlockPos feet) {
        int mask = wallMask(feet);
        return mask == 0 ? null : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}[Integer.numberOfTrailingZeros(mask)];
    }

    private int wallMask(BlockPos feet) {
        Direction[] directions = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
        int[] faces = {TerrainSnapshot.WALL_SOUTH, TerrainSnapshot.WALL_NORTH,
                       TerrainSnapshot.WALL_EAST, TerrainSnapshot.WALL_WEST};
        int mask = 0;
        for (int i = 0; i < directions.length; i++) {
            BlockPos side = feet.relative(directions[i]);
            if (((classify(side) | classify(side.above())) & faces[i]) != 0) mask |= 1 << i;
        }
        if (Integer.bitCount(mask) > 1) {
            int first = Integer.numberOfTrailingZeros(mask);
            for (int i = first + 1; i < directions.length; i++) {
                if ((mask & (1 << i)) == 0) continue;
                BlockPos corner = feet.relative(directions[first]).relative(directions[i]);
                int required = faces[first] | faces[i];
                if (i == (first ^ 1) || ((classify(corner) | classify(corner.above())) & required) != required) mask &= ~(1 << i);
            }
        }
        return mask;
    }

    BlockPos wallSupportBlock(BlockPos feet, Direction wall) {
        BlockPos side = feet.relative(wall);
        Direction face = wall.getOpposite();
        if (loaded(side) && level.getBlockState(side).isFaceSturdy(level, side, face)) return side;
        BlockPos above = side.above();
        return loaded(above) && level.getBlockState(above).isFaceSturdy(level, above, face) ? above : side;
    }

    BlockPos resolveTarget(BlockPos requested, boolean wallMode) {
        if (wallMode) {
            for (SupportDirection up : SupportDirection.values()) if (surfaceValid(requested, up)) return requested;
        }
        if (!loaded(requested) || standable(requested, true)
            || wallMode && bodyClear(requested) && wallDirection(requested) != null) return requested;
        BlockPos best = null;
        BlockPos origin = wallMode ? feetPosition() : requested;
        double score = Double.MAX_VALUE;
        for (int radius = 0; radius <= 2; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (radius > 0 && Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = -3; dy <= 3; dy++) {
                        BlockPos candidate = requested.offset(dx, dy, dz);
                        if (!standable(candidate, true) && !(wallMode && java.util.Arrays.stream(SupportDirection.values())
                            .anyMatch(up -> surfaceValid(candidate, up)))) continue;
                        double cost = candidate.distSqr(requested) + Math.abs(dy) * 0.35;
                        if (cost < score || wallMode && best != null && cost == score
                            && candidate.distSqr(origin) < best.distSqr(origin)) { score = cost; best = candidate; }
                    }
                }
            }
            if (best != null) return best;
        }
        return requested;
    }

    int bodyHeight() { return Math.max(1, (int)Math.ceil(planningBody().getYsize())); }

    boolean groundLineClear(Vec3 from, Vec3 to) {
        if (Math.abs(from.y - to.y) > 0.05) return false;
        int samples = Math.max(1, (int) Math.ceil(from.distanceTo(to) * 5));
        for (int i = 0; i <= samples; i++) {
            Vec3 point = from.lerp(to, i / (double) samples);
            BlockPos feet = BlockPos.containing(point.x, point.y + 0.05, point.z);
            if (!standable(feet, false) || Math.abs(standY(feet) - point.y) > 0.05) return false;
            AABB bounds = planningBody();
            double halfX = bounds.getXsize() / 2, halfZ = bounds.getZsize() / 2;
            AABB body = new AABB(point.x - halfX, point.y + 1.0E-5,
                point.z - halfZ, point.x + halfX,
                point.y + bounds.getYsize(), point.z + halfZ);
            for (int x = (int) Math.floor(body.minX); x <= (int) Math.floor(body.maxX); x++) {
                for (int z = (int) Math.floor(body.minZ); z <= (int) Math.floor(body.maxZ); z++) {
                    if (!loaded(new BlockPos(x, feet.getY(), z))) return false;
                }
            }
            if (!level.noCollision(npc, body)) return false;
        }
        return true;
    }

    boolean lineOfSight(Vec3 from, Vec3 to) {
        int samples = Math.max(1, (int)Math.ceil(from.distanceTo(to)));
        for (int i = 0; i <= samples; i++)
            if (!loaded(BlockPos.containing(from.lerp(to, i / (double)samples)))) return false;
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc))
            .getType() == HitResult.Type.MISS;
    }

    Builder begin(BlockPos start, BlockPos goal) {
        return new Builder(start, goal);
    }

    boolean surfaceValid(BlockPos cell, SupportDirection up) {
        return AttachmentState.of(npc).valid(surfaceFoot(cell, up), up);
    }

    Vec3 surfaceFoot(BlockPos cell, SupportDirection up) {
        Vec3 base = up == SupportDirection.UP ? nodePosition(cell).add(0, 0.001, 0)
            : new Vec3(cell.getX() + 0.5 - up.x * 0.499, cell.getY() + 0.5 - up.y * 0.499,
                cell.getZ() + 0.5 - up.z * 0.499);
        AABB local = AttachmentState.of(npc).localBox();
        var point = SupportGeometry.fitSurfacePoint(new TerrainSnapshot.Point(base.x, base.y, base.z),
            up, local.getXsize(), local.getZsize(), candidate ->
                AttachmentState.of(npc).valid(new Vec3(candidate.x(), candidate.y(), candidate.z()), up));
        return new Vec3(point.x(), point.y(), point.z());
    }

    boolean climbLineClear(BlockPos from, BlockPos to, boolean ladder) {
        Direction wall = wallDirection(from);
        if (!ladder && (wall == null || wall != wallDirection(to))) return false;
        Vec3 a = nodePosition(from), b = nodePosition(to);
        int samples = Math.max(1, (int)Math.ceil(a.distanceTo(b) * 10));
        for (int i = 0; i <= samples; i++) {
            double t = i / (double)samples;
            BlockPos cell = BlockPos.containing(from.getX() + 0.5 + (to.getX() - from.getX()) * t,
                from.getY() + (to.getY() - from.getY()) * t + 1.0E-6,
                from.getZ() + 0.5 + (to.getZ() - from.getZ()) * t);
            if (!bodyClear(cell) || (ladder ? !ladder(cell) : wallDirection(cell) != wall)) return false;
            Vec3 point = a.lerp(b, t);
            if (!level.noCollision(npc, npc.getBoundingBox().move(point.x - npc.getX(),
                point.y - npc.getBoundingBox().minY, point.z - npc.getZ()).deflate(1.0E-5))) return false;
        }
        return true;
    }

    final class Builder {
        private final GridPos minimum;
        private final int sizeX, sizeY, sizeZ;
        private final boolean swimming;
        private final byte[] blocks;
        private final byte[] sightBlocked;
        private final short[] supportHeights;
        private final double widthX, widthZ, actualHeight;
        private final Map<GridPos, TerrainSnapshot.NodeOffset> nodeOffsets = new HashMap<>();
        private final Map<GridPos, SurfaceSnapshot.Cell> surfaceCells = new HashMap<>();
        private final boolean wallMode;
        private final SupportDirection startUp;
        private int cursor;

        Builder(BlockPos start, BlockPos goal) {
            // ponytail: local snapshots reach 32 blocks/24 vertical; partial routes extend long trips.
            int minX = Math.max(start.getX() - 32, Math.min(start.getX(), goal.getX()) - 8);
            int maxX = Math.min(start.getX() + 32, Math.max(start.getX(), goal.getX()) + 8);
            int minZ = Math.max(start.getZ() - 32, Math.min(start.getZ(), goal.getZ()) - 8);
            int maxZ = Math.min(start.getZ() + 32, Math.max(start.getZ(), goal.getZ()) + 8);
            int minY = Math.max(level.getMinBuildHeight(), Math.max(start.getY() - 26,
                Math.min(start.getY(), goal.getY()) - NpcPathfindingConfig.maxDropHeight - 2));
            int maxY = Math.min(level.getMaxBuildHeight() - 1, Math.min(start.getY() + 30,
                Math.max(start.getY(), goal.getY()) + 5 + bodyHeight()));
            minimum = new GridPos(minX, minY, minZ);
            sizeX = maxX - minX + 1; sizeY = Math.max(1, maxY - minY + 1); sizeZ = maxZ - minZ + 1;
            AABB bounds = planningBody();
            actualHeight = bounds.getYsize(); widthX = bounds.getXsize(); widthZ = bounds.getZsize();
            swimming = npc.ais != null && npc.ais.canSwim;
            blocks = new byte[sizeX * sizeY * sizeZ];
            int mode = ((IDataAIPathfinding) npc.ais).npcpathfindinglegacy$getMode();
            wallMode = mode == 2;
            startUp = wallMode ? AttachmentState.of(npc).up() : SupportDirection.UP;
            sightBlocked = mode == 2 || mode == 4 || mode == 5 ? new byte[blocks.length] : null;
            supportHeights = new short[blocks.length];
        }

        boolean capture(int count) {
            int end = Math.min(blocks.length, cursor + count);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            while (cursor < end) {
                int x = cursor % sizeX, z = cursor / sizeX % sizeZ, y = cursor / (sizeX * sizeZ);
                pos.set(minimum.x() + x, minimum.y() + y, minimum.z() + z);
                blocks[cursor] = (byte) classify(pos);
                if (wallMode && loaded(pos)) {
                    var state = level.getBlockState(pos);
                    int faces = 0;
                    if (Byte.toUnsignedInt(blocks[cursor]) != 0)
                        for (SupportDirection up : SupportDirection.values())
                            if (state.isFaceSturdy(level, pos, up.direction())) faces |= 1 << up.ordinal();
                    java.util.List<AABB> boxes = Byte.toUnsignedInt(blocks[cursor]) == 0
                        ? java.util.List.of(new AABB(pos))
                        : interactableDoor(state) ? java.util.List.of()
                        : state.getCollisionShape(level, pos).toAabbs().stream().map(box -> box.move(pos)).toList();
                    surfaceCells.put(new GridPos(pos.getX(), pos.getY(), pos.getZ()), new SurfaceSnapshot.Cell(boxes, faces));
                }
                int below = cursor - sizeX * sizeZ;
                if ((blocks[cursor] & TerrainSnapshot.LADDER) != 0
                    || below >= 0 && (blocks[below] & TerrainSnapshot.LADDER) != 0
                    || wallMode && (blocks[cursor] & TerrainSnapshot.BODY) != 0 && (widthX > 0.998 || widthZ > 0.998)) {
                    TerrainSnapshot.NodeOffset offset = nodeOffset(pos);
                    if (offset.x() != 0 || offset.z() != 0) nodeOffsets.put(new GridPos(pos.getX(), pos.getY(), pos.getZ()), offset);
                }
                if (sightBlocked != null) sightBlocked[cursor] = (byte) (!loaded(pos)
                    || !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() ? 1 : 0);
                double snow = GroundSurface.snowHeight(level,pos);
                // Negative entries encode a partial floor within this BODY cell (including zero-height snow).
                if (snow >= 0) supportHeights[cursor] = (short)(-1-Math.round(snow*1000));
                if (supportHeights != null && (blocks[cursor] & TerrainSnapshot.SUPPORT) != 0) {
                    supportHeights[cursor] = (short) Math.round(level.getBlockState(pos).getCollisionShape(level, pos).max(Direction.Axis.Y) * 1000);
                }
                cursor++;
            }
            return cursor == blocks.length;
        }

        TerrainSnapshot freeze() {
            if (cursor != blocks.length) throw new IllegalStateException("Incomplete snapshot");
            TerrainSnapshot result = new TerrainSnapshot(minimum, sizeX, sizeY, sizeZ, swimming, blocks,
                widthX, actualHeight, widthZ, sightBlocked, supportHeights, nodeOffsets);
            if (wallMode) result.setSurfaces(new SurfaceSnapshot(surfaceCells, widthX, actualHeight, widthZ, startUp));
            return result;
        }
    }
}
