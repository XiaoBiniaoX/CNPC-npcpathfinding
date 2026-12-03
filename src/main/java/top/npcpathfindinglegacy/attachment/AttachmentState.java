package top.npcpathfindinglegacy.attachment;

import bin.cnpcplus.api.hitbox.NpcHitboxApi;
import bin.cnpcplus.api.hitbox.NpcHitboxSize;
import net.minecraft.entity.MoverType;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.*;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.*;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.NpcPathfindingConfig;
import top.npcpathfindinglegacy.api.Quaternionf;
import top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator;
import top.npcpathfindinglegacy.pathfinding.IDataAIPathfinding;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Server-authoritative support frame, replicated by vanilla metadata, including late trackers. */
public final class AttachmentState {
    public static final DataParameter<Byte> FRAME=EntityDataManager.createKey(EntityNPCInterface.class,DataSerializers.BYTE);
    public interface Host { AttachmentState npcpathfindinglegacy$attachment(); }
    private final EntityNPCInterface npc;
    private SupportDirection up=SupportDirection.UP,previous=SupportDirection.UP;
    private boolean attached;
    private Vec3d wanted=Vec3d.ZERO;
    private Vec3d impulse=Vec3d.ZERO;
    private int changedAt;
    public AttachmentState(EntityNPCInterface npc) { this.npc=npc; }
    public static AttachmentState of(EntityNPCInterface npc) { return ((Host)npc).npcpathfindinglegacy$attachment(); }
    public SupportDirection up() { return up; }
    public boolean attached() { return attached; }
    public boolean sideways() { return attached && up!=SupportDirection.UP; }
    public static boolean enabled(EntityNPCInterface npc) {
        return NpcPathfindingConfig.enabled && npc.ais instanceof IDataAIPathfinding
            && ((IDataAIPathfinding)npc.ais).npcpathfindinglegacy$getMode()==2 && npc.ais.movementType==0
            && npc.isEntityAlive() && !npc.isRiding() && !npc.isInWater();
    }
    public AxisAlignedBB localBox() {
        NpcHitboxSize size=NpcHitboxApi.getEffectiveHitboxSize(npc);
        return SupportGeometry.box(new Point(0,0,0),SupportDirection.UP,size.x(),size.y(),size.z());
    }
    public boolean contact(Vec3d foot,SupportDirection normal) {
        AxisAlignedBB local=localBox();
        AxisAlignedBB pad=SupportGeometry.box(new Point(foot.x-normal.x*0.065,foot.y-normal.y*0.065,foot.z-normal.z*0.065),
            normal,(local.maxX-local.minX)*0.85,0.07,(local.maxZ-local.minZ)*0.85);
        for (BlockPos block:BlockPos.getAllInBox(new BlockPos(pad.minX,pad.minY,pad.minZ),new BlockPos(pad.maxX,pad.maxY,pad.maxZ))) {
            if (!npc.world.isBlockLoaded(block)) continue;
            net.minecraft.block.state.IBlockState state=npc.world.getBlockState(block);
            if (!state.isSideSolid(npc.world,block,EnumFacing.values()[normal.ordinal()])
                || NpcPathfindingConfig.isBlacklisted(state.getBlock())
                || state.getBlock()==net.minecraft.init.Blocks.MAGMA || state.getBlock()==net.minecraft.init.Blocks.CACTUS) continue;
            java.util.List<AxisAlignedBB> shapes=new java.util.ArrayList<>();
            state.addCollisionBoxToList(npc.world,block,pad,shapes,npc,false);
            if (!shapes.isEmpty()) return true;
        }
        return false;
    }
    public boolean valid(Vec3d foot,SupportDirection normal) {
        AxisAlignedBB local=localBox();
        AxisAlignedBB body=SupportGeometry.box(new Point(foot.x,foot.y,foot.z),normal,
            local.maxX-local.minX,local.maxY-local.minY,local.maxZ-local.minZ);
        if (body.minY<0 || body.maxY>256 || !top.npcpathfindinglegacy.compat.LegacyCollision.loaded(npc.world,body)) return false;
        return contact(foot,normal) && npc.world.getCollisionBoxes(npc,body.grow(-1.0E-5)).isEmpty();
    }
    public boolean line(Vec3d from,Vec3d to,SupportDirection normal) {
        int samples=Math.max(1,(int)Math.ceil(from.distanceTo(to)*10));
        for (int i=0;i<=samples;i++) if (!valid(top.npcpathfindinglegacy.compat.LegacyMath.lerp(from,to,i/(double)samples),normal)) return false;
        return true;
    }
    public boolean canTurn(Vec3d from,SupportDirection old,Vec3d to,SupportDirection next) {
        if (old.dot(next)!=0 || !valid(from,old) || !valid(to,next)) return false;
        AxisAlignedBB local=localBox(); double h=SupportGeometry.turnRadius(old,next,local.maxX-local.minX,local.maxY-local.minY,local.maxZ-local.minZ);
        if (from.addVector(old.x*h,old.y*h,old.z*h).distanceTo(to.addVector(next.x*h,next.y*h,next.z*h))<=0.03
            || from.distanceTo(to)<=0.03) return true;
        double fromSpan=SupportGeometry.turnClearance(old,next,local.maxX-local.minX,local.maxY-local.minY,local.maxZ-local.minZ);
        double toSpan=SupportGeometry.turnClearance(next,old,local.maxX-local.minX,local.maxY-local.minY,local.maxZ-local.minZ);
        return from.addVector(-next.x*fromSpan,-next.y*fromSpan,-next.z*fromSpan)
            .distanceTo(to.addVector(-old.x*toSpan,-old.y*toSpan,-old.z*toSpan))<=0.03;
    }
    public boolean attach(SupportDirection normal,Vec3d foot) {
        if (!enabled(npc) || !valid(foot,normal)) return false;
        set(normal,true); npc.setPosition(foot.x,foot.y,foot.z); npc.fallDistance=0; return true;
    }
    public void setMotion(Vec3d world) { wanted=world; }
    public Vec3d motion() { return wanted; }
    public void beforeTick() {
        if (npc.world.isRemote) return;
        if (attached && (!enabled(npc) || !valid(npc.getPositionVector(),up))) detach();
        wanted=Vec3d.ZERO;
    }
    public void addKnockback(Vec3d motion) { impulse=impulse.addVector(motion.x,motion.y,motion.z); }
    public void detach() {
        if (!attached && up==SupportDirection.UP) return;
        AxisAlignedBB box=npc.getEntityBoundingBox();
        set(SupportDirection.UP,false);
        AxisAlignedBB local=localBox();
        npc.setPosition((box.minX+box.maxX)/2,(box.minY+box.maxY-local.maxY+local.minY)/2,(box.minZ+box.maxZ)/2);
        wanted=Vec3d.ZERO;
        boolean displaced=impulse.lengthSquared()>0;
        impulse=Vec3d.ZERO;
        if (displaced && npc.getNavigator() instanceof EnhancedPathNavigator)
            ((EnhancedPathNavigator)npc.getNavigator()).onExternalKnockback();
    }
    private void set(SupportDirection normal,boolean attached) {
        if (up==normal && this.attached==attached) return;
        previous=up; changedAt=npc.ticksExisted; up=normal; this.attached=attached;
        npc.getDataManager().set(FRAME,(byte)(attached?normal.ordinal()+1:0));
        NpcHitboxApi.refreshDimensions(npc);
    }
    public void readTracked() {
        int value=npc.getDataManager().get(FRAME);
        SupportDirection next=value>=1 && value<=6?SupportDirection.values()[value-1]:SupportDirection.UP;
        boolean nextAttached=value>=1 && value<=6;
        if (up==next && attached==nextAttached) return;
        previous=up; changedAt=npc.ticksExisted; up=next; attached=nextAttached;
        NpcHitboxApi.refreshDimensions(npc);
    }
    public Quaternionf renderRotation(float partial) {
        float tick=Float.isFinite(partial)?Math.max(0,Math.min(1,partial)):0;
        float t=Math.max(0,Math.min(1,(npc.ticksExisted-changedAt+tick)/5.0F));
        return SupportGeometry.interpolate(previous,up,t);
    }
    public boolean travel() {
        if (!attached) return false;
        if (npc.world.isRemote) return true;
        if (!enabled(npc) || !contact(npc.getPositionVector(),up)) { detach(); return false; }
        npc.setSprinting(sprinting()); npc.setJumping(false); npc.fallDistance=0;
        Point local=up.toLocal(wanted.x,wanted.y,wanted.z);
        Point world=up.toWorld(local.x(),Math.min(0,local.y())-0.08,local.z());
        Vec3d external=impulse;
        impulse=impulse.scale(0.5);
        if (impulse.lengthSquared()<1.0E-5) impulse=Vec3d.ZERO;
        Vec3d before=npc.getPositionVector(); float step=npc.stepHeight;
        npc.stepHeight=0; npc.onGround=false;
        npc.move(MoverType.SELF,world.x()+external.x,world.y()+external.y,world.z()+external.z);
        npc.stepHeight=step;
        Vec3d moved=npc.getPositionVector().subtract(before);
        npc.motionX=moved.x*0.91; npc.motionY=moved.y*0.91; npc.motionZ=moved.z*0.91;
        npc.onGround=up==SupportDirection.UP && npc.collidedVertically;
        npc.prevLimbSwingAmount=npc.limbSwingAmount;
        npc.limbSwingAmount+=((float)Math.min(1,Math.hypot(local.x(),local.z())*4)-npc.limbSwingAmount)*0.4F;
        npc.limbSwing+=npc.limbSwingAmount;
        if (wanted.lengthSquared()>1.0E-6) {
            float yaw=(float)(Math.atan2(-local.x(),local.z())*180/Math.PI);
            npc.rotationYaw=yaw; npc.renderYawOffset=yaw;
        }
        if (npc.getAttackTarget()!=null) {
            Vec3d delta=npc.getAttackTarget().getPositionEyes(1).subtract(eyePosition());
            Point aim=up.toLocal(delta.x,delta.y,delta.z);
            npc.rotationYawHead=(float)(Math.atan2(-aim.x(),aim.z())*180/Math.PI);
            npc.rotationPitch=(float)(-Math.atan2(aim.y(),Math.hypot(aim.x(),aim.z()))*180/Math.PI);
        }
        if (!contact(npc.getPositionVector(),up)) detach();
        return true;
    }
    public void releaseGround() { if (up==SupportDirection.UP) { set(SupportDirection.UP,false); wanted=Vec3d.ZERO; } }
    public boolean drive(Vec3d target,SupportDirection normal,double speed) {
        if (up!=normal || !valid(npc.getPositionVector(),normal)) return false;
        if (!attached && !attach(normal,npc.getPositionVector())) return false;
        Vec3d delta=target.subtract(npc.getPositionVector()); double length=delta.lengthVector();
        boolean sprint=npc.getNavigator() instanceof EnhancedPathNavigator && ((EnhancedPathNavigator)npc.getNavigator()).maySprint();
        double maxStep=sprint?0.20:0.16;
        wanted=length<1.0E-6?Vec3d.ZERO:delta.scale(Math.min(0.5,Math.min(maxStep,speed*0.14*(sprint?1.25:1))/length));
        npc.motionX=wanted.x; npc.motionY=wanted.y; npc.motionZ=wanted.z; npc.velocityChanged=true;
        npc.getMoveHelper().setMoveTo(npc.posX,npc.posY,npc.posZ,0);
        npc.setMoveForward(0); npc.setMoveStrafing(0); npc.setJumping(false); npc.setSprinting(sprinting()); return true;
    }
    private boolean sprinting() {
        return wanted.lengthSquared()>1.0E-6 && npc.getNavigator() instanceof EnhancedPathNavigator
            && ((EnhancedPathNavigator)npc.getNavigator()).maySprint();
    }
    public Vec3d eyePosition() {
        AxisAlignedBB local=localBox(); double h=(local.maxY-local.minY)*0.85;
        return npc.getPositionVector().addVector(up.x*h,up.y*h,up.z*h);
    }
    public float turnBody() {
        Point local=up.toLocal(npc.posX-npc.prevPosX,npc.posY-npc.prevPosY,npc.posZ-npc.prevPosZ);
        double distance=Math.hypot(local.x(),local.z());
        if (distance>0.01) npc.renderYawOffset=(float)(Math.atan2(-local.x(),local.z())*180/Math.PI);
        return (float)(distance*3);
    }
    public void save(NBTTagCompound tag) { tag.setByte("NPC_SurfaceFrame",(byte)(attached?up.ordinal()+1:0)); }
    public void load(NBTTagCompound tag) {
        int value=tag.getByte("NPC_SurfaceFrame");
        set(value>=1 && value<=6?SupportDirection.values()[value-1]:SupportDirection.UP,value>=1 && value<=6);
    }
}
