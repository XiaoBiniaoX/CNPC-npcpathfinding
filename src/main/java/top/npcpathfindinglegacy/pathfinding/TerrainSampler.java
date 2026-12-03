package top.npcpathfindinglegacy.pathfinding;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraft.init.Blocks;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import top.npcpathfindinglegacy.compat.LegacyCollision;
import top.npcpathfindinglegacy.compat.LegacyCollision.Shape;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.NpcPathfindingConfig;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.attachment.SupportDirection;
import top.npcpathfindinglegacy.attachment.SurfaceSnapshot;
import top.npcpathfindinglegacy.attachment.SupportGeometry;

/** All world queries live here and must run on the logical server thread. */
final class TerrainSampler {
    private final EntityNPCInterface npc;
    private final World level;

    TerrainSampler(EntityNPCInterface npc, World level) { this.npc = npc; this.level = level; }

    private AxisAlignedBB planningBody() {
        return ((IDataAIPathfinding)npc.ais).npcpathfindinglegacy$getMode() == 2
            ? AttachmentState.of(npc).localBox() : npc.getEntityBoundingBox();
    }

    boolean loaded(BlockPos pos) {
        return pos != null && pos.getY() >= 0
            && pos.getY() < 256 && level.isBlockLoaded(pos);
    }

    int classify(BlockPos pos) {
        if (!loaded(pos)) return 0;
        IBlockState state = level.getBlockState(pos);
        if (NpcPathfindingConfig.isBlacklisted(state.getBlock())
            || state.getMaterial() == net.minecraft.block.material.Material.LAVA
            || state.getBlock() == Blocks.FIRE || state.getBlock() == Blocks.CACTUS || state.getBlock() == Blocks.MAGMA
            ) return 0;
        boolean ladder = state.getBlock().isLadder(state,level,pos,npc);
        boolean water = state.getMaterial() == net.minecraft.block.material.Material.WATER;
        Shape shape = LegacyCollision.shape(state,level,pos,npc);
        int flags = ladder ? TerrainSnapshot.LADDER : 0;
        if (water) {
            if (npc.ais != null && npc.ais.canSwim) flags |= TerrainSnapshot.BODY | TerrainSnapshot.WATER;
            return flags;
        }
        boolean snow = GroundSurface.snowHeight(level,pos) >= 0;
        if (shape.isEmpty() || snow || ladder || interactableDoor(state)
            || NpcPathfindingConfig.isWhitelisted(state.getBlock())) flags |= TerrainSnapshot.BODY;
        if (!shape.isEmpty() && (flags & TerrainSnapshot.BODY) == 0) {
            AxisAlignedBB bounds = shape.bounds();
            if (!ladder && bounds.maxY >= 0.4 && bounds.maxY <= 1.01) flags |= TerrainSnapshot.SUPPORT;
            if (!ladder) {
                if (state.isSideSolid(level, pos, EnumFacing.NORTH)) flags |= TerrainSnapshot.WALL_NORTH;
                if (state.isSideSolid(level, pos, EnumFacing.SOUTH)) flags |= TerrainSnapshot.WALL_SOUTH;
                if (state.isSideSolid(level, pos, EnumFacing.WEST)) flags |= TerrainSnapshot.WALL_WEST;
                if (state.isSideSolid(level, pos, EnumFacing.EAST)) flags |= TerrainSnapshot.WALL_EAST;
            }
        }
        // A fence, wall, or closed gate can extend into this air cell from below.
        if ((flags & TerrainSnapshot.BODY) != 0) {
            BlockPos below = pos.down();
            if (loaded(below)) {
                Shape lowerShape = LegacyCollision.shape(level.getBlockState(below),level,below,npc);
                if (!lowerShape.isEmpty() && lowerShape.bounds().maxY > 1.0
                    && lowerShape.bounds().minY < 2.0) flags &= ~TerrainSnapshot.BODY;
            }
        }
        return flags;
    }

    boolean bodyClear(BlockPos feet) {
        double floor=GroundSurface.bodyY(level,feet);
        AxisAlignedBB body = planningBody();
        TerrainSnapshot.LadderOffset offset = nodeOffset(feet);
        double halfX = (body.maxX - body.minX) / 2, halfZ = (body.maxZ - body.minZ) / 2;
        for (int y = feet.getY(); y <= (int)Math.floor(floor + body.maxY - body.minY - 1.0E-6); y++) {
            for (int x = (int)Math.floor(feet.getX() + 0.5 + offset.x() - halfX + 1.0E-6); x <= (int)Math.floor(feet.getX() + 0.5 + offset.x() + halfX - 1.0E-6); x++) {
                for (int z = (int)Math.floor(feet.getZ() + 0.5 + offset.z() - halfZ + 1.0E-6); z <= (int)Math.floor(feet.getZ() + 0.5 + offset.z() + halfZ - 1.0E-6); z++) {
                    BlockPos cell=new BlockPos(x,y,z);
                    double snow=GroundSurface.snowHeight(level,cell);
                    if ((classify(cell)&TerrainSnapshot.BODY)==0 || snow>0 && cell.getY()+snow>floor+1.0E-6) return false;
                }
            }
        }
        return true;
    }

    boolean standable(BlockPos feet, boolean ladders) {
        if (!bodyClear(feet)) return false;
        int flags = classify(feet), support = classify(feet.down());
        return (support & TerrainSnapshot.SUPPORT) != 0
            || (flags & TerrainSnapshot.WATER) != 0
            || (ladders && ((flags | support) & TerrainSnapshot.LADDER) != 0);
    }

    boolean ladder(BlockPos feet) {
        return ((classify(feet) | classify(feet.down())) & TerrainSnapshot.LADDER) != 0;
    }

    private TerrainSnapshot.LadderOffset nodeOffset(BlockPos feet) {
        BlockPos rung = (classify(feet) & TerrainSnapshot.LADDER) != 0 ? feet : feet.down();
        boolean ladder = (classify(rung) & TerrainSnapshot.LADDER) != 0;
        boolean wallMode = ((IDataAIPathfinding) npc.ais).npcpathfindinglegacy$getMode() == 2;
        if (!ladder && !wallMode) return TerrainSnapshot.LadderOffset.ZERO;
        AxisAlignedBB body = planningBody();
        EnumFacing wall = null;
        double surface = 0;
        Shape shape = ladder ? LegacyCollision.shape(level.getBlockState(rung),level,rung,npc) : null;
        if (ladder && !shape.isEmpty()) {
            AxisAlignedBB bounds = shape.bounds();
            if (bounds.maxX - bounds.minX < 0.5 && bounds.maxZ - bounds.minZ >= 0.5) {
                wall = bounds.minX < 0.5 ? EnumFacing.WEST : EnumFacing.EAST;
                surface = wall == EnumFacing.WEST ? bounds.maxX : 1 - bounds.minX;
            } else if (bounds.maxZ - bounds.minZ < 0.5 && bounds.maxX - bounds.minX >= 0.5) {
                wall = bounds.minZ < 0.5 ? EnumFacing.NORTH : EnumFacing.SOUTH;
                surface = wall == EnumFacing.NORTH ? bounds.maxZ : 1 - bounds.minZ;
            }
        } else wall = wallDirection(ladder ? rung : feet); // Vines have no collision plate.
        if (wall == null) return TerrainSnapshot.LadderOffset.ZERO;
        double half = (wall == EnumFacing.WEST || wall == EnumFacing.EAST
            ? body.maxX - body.minX : body.maxZ - body.minZ) / 2;
        double distance = Math.max(0, surface + half + 0.001 - 0.5);
        return new TerrainSnapshot.LadderOffset(-wall.getFrontOffsetX() * distance,-wall.getFrontOffsetZ() * distance);
    }

    Vec3d nodePosition(BlockPos feet) {
        TerrainSnapshot.LadderOffset offset = nodeOffset(feet);
        return new Vec3d(feet.getX() + 0.5 + offset.x(),standY(feet),feet.getZ() + 0.5 + offset.z());
    }

    double standY(BlockPos feet) {
        if (GroundSurface.snowHeight(level,feet) >= 0) return GroundSurface.bodyY(level,feet);
        BlockPos support = feet.down();
        if (!loaded(support) || (classify(support) & TerrainSnapshot.SUPPORT) == 0) return feet.getY();
        Shape shape = LegacyCollision.shape(level.getBlockState(support),level,support,npc);
        return shape.isEmpty() ? feet.getY() : support.getY() + shape.max(EnumFacing.Axis.Y);
    }

    BlockPos feetPosition() {
        return feetPosition(npc);
    }

    BlockPos feetPosition(Entity entity) {
        if (entity == npc && ((IDataAIPathfinding)npc.ais).npcpathfindinglegacy$getMode() == 2 && AttachmentState.of(npc).attached()) {
            SupportDirection up = AttachmentState.of(npc).up();
            BlockPos cell=new BlockPos(npc.posX+up.x*0.05,npc.posY+up.y*0.05,npc.posZ+up.z*0.05);
            if (surfaceValid(cell,up)) return cell;
            BlockPos closest=cell; double distance=Double.MAX_VALUE;
            for (int dx=-1;dx<=1;dx++) for (int dy=-1;dy<=1;dy++) for (int dz=-1;dz<=1;dz++) {
                BlockPos candidate=cell.add(dx,dy,dz);
                if (!surfaceValid(candidate,up)) continue;
                double cost=surfaceFoot(candidate,up).squareDistanceTo(npc.getPositionVector());
                if (cost<distance) { closest=candidate; distance=cost; }
            }
            return closest;
        }
        double actualY = entity.getEntityBoundingBox().minY;
        BlockPos pos = new BlockPos(entity.posX, actualY + 0.05, entity.posZ);
        // Wide bodies can have their centers outside the logical ladder/wall column.
        if (entity == npc) {
            boolean wallMode = ((IDataAIPathfinding) npc.ais).npcpathfindinglegacy$getMode() == 2;
            AxisAlignedBB body = entity.getEntityBoundingBox();
            BlockPos closest = pos;
            double distance = wallMode ? Double.MAX_VALUE : 0.09;
            for (int x = (int)Math.floor(body.minX); x <= (int)Math.floor(body.maxX); x++) {
                for (int z = (int)Math.floor(body.minZ); z <= (int)Math.floor(body.maxZ); z++) {
                    BlockPos candidate = new BlockPos(x,pos.getY(),z);
                    BlockPos attachment = candidate;
                    if (wallMode && !ladder(candidate)) {
                        if (wallDirection(attachment) == null) attachment = candidate.down();
                        if (wallDirection(attachment) == null || !bodyClear(candidate)) continue;
                    } else if (!ladder(candidate)) continue;
                    Vec3d target = nodePosition(attachment);
                    double dx = target.x - entity.posX,dz = target.z - entity.posZ;
                    if (dx * dx + dz * dz <= distance) { distance = dx * dx + dz * dz; closest = candidate; }
                }
            }
            if (!closest.equals(pos)) return closest;
        }
        if (entity.onGround && (classify(pos) & TerrainSnapshot.SUPPORT) != 0) {
            pos = pos.up();
        }
        // The body can still be supported by a pad when its center is just beyond that pad's edge.
        if (entity.onGround && !standable(pos, true)) {
            BlockPos best = pos;
            double limit = Double.MAX_VALUE;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos side = pos.add(dx, 0, dz);
                    if (!standable(side, true) || Math.abs(standY(side) - actualY) > 0.1) continue;
                    AxisAlignedBB body = entity.getEntityBoundingBox();
                    if (body.maxX <= side.getX() || body.minX >= side.getX() + 1
                        || body.maxZ <= side.getZ() || body.minZ >= side.getZ() + 1) continue;
                    double x = side.getX() + 0.5 - entity.posX, z = side.getZ() + 0.5 - entity.posZ;
                    double distance = x * x + z * z;
                    if (distance < limit) { limit = distance; best = side; }
                }
            }
            pos = best;
        }
        return pos;
    }

    private boolean interactableDoor(IBlockState state) {
        return state.getBlock() instanceof net.minecraft.block.BlockDoor && state.getMaterial() == net.minecraft.block.material.Material.WOOD && npc.ais != null
            && (npc.ais.doorInteract == 0 || npc.ais.doorInteract == 1);
    }

    boolean interactableDoor(BlockPos pos) {
        return loaded(pos) && interactableDoor(level.getBlockState(pos))
            && !level.getBlockState(pos).getValue(net.minecraft.block.BlockDoor.OPEN);
    }

    EnumFacing wallDirection(BlockPos feet) {
        EnumFacing[] directions = {EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.WEST, EnumFacing.EAST};
        int[] faces = {TerrainSnapshot.WALL_SOUTH, TerrainSnapshot.WALL_NORTH,
                       TerrainSnapshot.WALL_EAST, TerrainSnapshot.WALL_WEST};
        for (int i = 0; i < directions.length; i++) {
            BlockPos side = feet.offset(directions[i]);
            if (((classify(side) | classify(side.up())) & faces[i]) != 0) return directions[i];
        }
        return null;
    }

    BlockPos resolveTarget(BlockPos requested, boolean wallMode) {
        if (wallMode) for (SupportDirection up : SupportDirection.values()) if (surfaceValid(requested,up)) return requested;
        if (!loaded(requested) || standable(requested, true)
            || wallMode && bodyClear(requested) && wallDirection(requested) != null) return requested;
        BlockPos best = null;
        double score = Double.MAX_VALUE, approach = Double.MAX_VALUE;
        for (int radius = 0; radius <= 2; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (radius > 0 && Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = -3; dy <= 3; dy++) {
                        BlockPos candidate = requested.add(dx, dy, dz);
                        if (!standable(candidate, true) && !(wallMode && java.util.Arrays.stream(SupportDirection.values())
                            .anyMatch(up -> surfaceValid(candidate,up)))) continue;
                        double cost = candidate.distanceSq(requested) + Math.abs(dy) * 0.35;
                        double near=candidate.distanceSq(npc.posX,npc.posY,npc.posZ);
                        if (cost < score || wallMode && cost == score && near < approach) {
                            score = cost; approach = near; best = candidate;
                        }
                    }
                }
            }
            if (best != null) return best;
        }
        return requested;
    }

    int bodyHeight() {
        AxisAlignedBB body = npc.getEntityBoundingBox();
        return Math.max(1, (int)Math.ceil(body.maxY - body.minY));
    }

    boolean groundLineClear(Vec3d from, Vec3d to) {
        if (Math.abs(from.y - to.y) > 0.05) return false;
        int samples = Math.max(1, (int) Math.ceil(from.distanceTo(to) * 5));
        for (int i = 0; i <= samples; i++) {
            Vec3d point = top.npcpathfindinglegacy.compat.LegacyMath.lerp(from,to, i / (double) samples);
            BlockPos feet = new BlockPos(point.x, point.y + 0.05, point.z);
            if (!standable(feet, false) || Math.abs(standY(feet) - point.y) > 0.05) return false;
            AxisAlignedBB body = npc.getEntityBoundingBox().offset(point.x - npc.posX,
                point.y - npc.getEntityBoundingBox().minY, point.z - npc.posZ).grow(-1.0E-5);
            for (int x = (int) Math.floor(body.minX); x <= (int) Math.floor(body.maxX); x++) {
                for (int z = (int) Math.floor(body.minZ); z <= (int) Math.floor(body.maxZ); z++) {
                    if (!loaded(new BlockPos(x, feet.getY(), z))) return false;
                }
            }
            if (!level.getCollisionBoxes(npc,body).isEmpty()) return false;
        }
        return true;
    }

    Builder begin(BlockPos start, BlockPos goal) { return new Builder(start, goal); }

    private boolean surfaceValid(BlockPos cell,SupportDirection up) {
        return AttachmentState.of(npc).valid(surfaceFoot(cell,up),up);
    }

    Vec3d surfaceFoot(BlockPos cell,SupportDirection up) {
        Vec3d base=up==SupportDirection.UP ? nodePosition(cell).addVector(0,0.001,0)
            : new Vec3d(cell.getX()+0.5-up.x*0.499,cell.getY()+0.5-up.y*0.499,cell.getZ()+0.5-up.z*0.499);
        AxisAlignedBB local=AttachmentState.of(npc).localBox();
        TerrainSnapshot.Point foot=SupportGeometry.fitSurfacePoint(new TerrainSnapshot.Point(base.x,base.y,base.z),up,
            local.maxX-local.minX,local.maxZ-local.minZ,p->AttachmentState.of(npc).valid(new Vec3d(p.x(),p.y(),p.z()),up));
        return new Vec3d(foot.x(),foot.y(),foot.z());
    }

    boolean climbLineClear(BlockPos from, BlockPos to, boolean ladder) {
        EnumFacing wall = wallDirection(from);
        if (!ladder && (wall == null || wall != wallDirection(to))) return false;
        Vec3d a = nodePosition(from), b = nodePosition(to);
        int samples = Math.max(1, (int)Math.ceil(a.distanceTo(b) * 10));
        for (int i = 0; i <= samples; i++) {
            double t = i / (double)samples;
            BlockPos cell = new BlockPos(from.getX() + 0.5 + (to.getX() - from.getX()) * t,
                from.getY() + (to.getY() - from.getY()) * t + 1.0E-6,
                from.getZ() + 0.5 + (to.getZ() - from.getZ()) * t);
            if (!bodyClear(cell) || (ladder ? !ladder(cell) : wallDirection(cell) != wall)) return false;
            Vec3d point = top.npcpathfindinglegacy.compat.LegacyMath.lerp(a,b,t);
            if (!level.getCollisionBoxes(npc, npc.getEntityBoundingBox().offset(point.x - npc.posX,
                point.y - npc.getEntityBoundingBox().minY, point.z - npc.posZ).grow(-1.0E-5)).isEmpty()) return false;
        }
        return true;
    }

    final class Builder {
        private final GridPos minimum;
        private final int sizeX, sizeY, sizeZ;
        private final boolean swimming, wallMode;
        private final byte[] blocks;
        private final byte[] sightBlocked;
        private final short[] supportHeights;
        private final Map<GridPos,TerrainSnapshot.LadderOffset> ladderOffsets = new HashMap<>();
        private final Map<GridPos,SurfaceSnapshot.Cell> surfaceCells = new HashMap<>();
        private final SupportDirection startUp;
        private final double width, actualHeight, depth;
        private int cursor;

        Builder(BlockPos start, BlockPos goal) {
            // ponytail: local snapshots reach 32 blocks/24 vertical; partial routes extend long trips.
            int minX = Math.max(start.getX() - 32, Math.min(start.getX(), goal.getX()) - 8);
            int maxX = Math.min(start.getX() + 32, Math.max(start.getX(), goal.getX()) + 8);
            int minZ = Math.max(start.getZ() - 32, Math.min(start.getZ(), goal.getZ()) - 8);
            int maxZ = Math.min(start.getZ() + 32, Math.max(start.getZ(), goal.getZ()) + 8);
            int minY = Math.max(0, Math.max(start.getY() - 26,
                Math.min(start.getY(), goal.getY()) - NpcPathfindingConfig.maxDropHeight - 2));
            int maxY = Math.min(256 - 1, Math.min(start.getY() + 30,
                Math.max(start.getY(), goal.getY()) + 5 + bodyHeight()));
            minimum = new GridPos(minX, minY, minZ);
            sizeX = maxX - minX + 1; sizeY = Math.max(1, maxY - minY + 1); sizeZ = maxZ - minZ + 1;
            swimming = npc.ais != null && npc.ais.canSwim;
            blocks = new byte[sizeX * sizeY * sizeZ];
            AxisAlignedBB body = ((IDataAIPathfinding)npc.ais).npcpathfindinglegacy$getMode() == 2
                ? AttachmentState.of(npc).localBox() : npc.getEntityBoundingBox();
            width = body.maxX - body.minX; actualHeight = body.maxY - body.minY; depth = body.maxZ - body.minZ;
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
                pos.setPos(minimum.x() + x, minimum.y() + y, minimum.z() + z);
                blocks[cursor] = (byte) classify(pos);
                if (wallMode && loaded(pos)) {
                    IBlockState state = level.getBlockState(pos);
                    int faces = 0;
                    if (Byte.toUnsignedInt(blocks[cursor]) != 0)
                        for (EnumFacing direction : EnumFacing.values()) if (state.isSideSolid(level,pos,direction)) faces |= 1 << direction.ordinal();
                    java.util.List<AxisAlignedBB> boxes = new java.util.ArrayList<>();
                    if (Byte.toUnsignedInt(blocks[cursor]) == 0) boxes.add(new AxisAlignedBB(pos));
                    else if (!interactableDoor(state)) state.addCollisionBoxToList(level,pos,
                        new AxisAlignedBB(pos).grow(1),boxes,npc,false);
                    surfaceCells.put(new GridPos(pos.getX(),pos.getY(),pos.getZ()),new SurfaceSnapshot.Cell(boxes,faces));
                }
                int below = cursor - sizeX * sizeZ;
                if ((blocks[cursor] & TerrainSnapshot.LADDER) != 0
                    || below >= 0 && (blocks[below] & TerrainSnapshot.LADDER) != 0
                    || wallMode && (blocks[cursor] & TerrainSnapshot.BODY) != 0 && (width > 0.998 || depth > 0.998)) {
                    TerrainSnapshot.LadderOffset offset = nodeOffset(pos);
                    if (offset.x() != 0 || offset.z() != 0) ladderOffsets.put(new GridPos(pos.getX(),pos.getY(),pos.getZ()),offset);
                }
                if (sightBlocked != null) sightBlocked[cursor] = (byte) (!loaded(pos)
                    || !LegacyCollision.shape(level.getBlockState(pos),level,pos,npc).isEmpty() ? 1 : 0);
                double snow = GroundSurface.snowHeight(level,pos);
                // Negative entries encode a partial floor within this BODY cell (including zero-height snow).
                if (snow >= 0) supportHeights[cursor] = (short)(-1-Math.round(snow*1000));
                if (supportHeights != null && (blocks[cursor] & TerrainSnapshot.SUPPORT) != 0) {
                    supportHeights[cursor] = (short) Math.round(LegacyCollision.shape(level.getBlockState(pos),level,pos,npc).max(EnumFacing.Axis.Y) * 1000);
                }
                cursor++;
            }
            return cursor == blocks.length;
        }

        TerrainSnapshot freeze() {
            if (cursor != blocks.length) throw new IllegalStateException("Incomplete snapshot");
            TerrainSnapshot result = new TerrainSnapshot(minimum, sizeX, sizeY, sizeZ, swimming, blocks,
                width, actualHeight, depth, sightBlocked, supportHeights, ladderOffsets);
            if (wallMode) result.setSurfaces(new SurfaceSnapshot(surfaceCells,width,actualHeight,depth,startUp));
            return result;
        }
    }
}
