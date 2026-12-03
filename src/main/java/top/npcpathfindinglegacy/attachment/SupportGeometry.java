package top.npcpathfindinglegacy.attachment;

import net.minecraft.util.math.AxisAlignedBB;
import top.npcpathfindinglegacy.api.Quaternionf;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Shared numeric frame for rendering, collision and frozen planning. */
public final class SupportGeometry {
    private SupportGeometry() {}
    public static Quaternionf rotation(SupportDirection up) {
        float half=(float)Math.sqrt(0.5);
        switch (up) {
            case DOWN: return new Quaternionf(1,0,0,0);
            case EAST: return new Quaternionf(0,0,-half,half);
            case WEST: return new Quaternionf(0,0,half,half);
            case SOUTH: return new Quaternionf(half,0,0,half);
            case NORTH: return new Quaternionf(-half,0,0,half);
            default: return new Quaternionf(0,0,0,1);
        }
    }
    public static Quaternionf interpolate(SupportDirection from,SupportDirection to,float t) {
        Quaternionf a=rotation(from),b=rotation(to);
        double dot=a.x()*b.x()+a.y()*b.y()+a.z()*b.z()+a.w()*b.w(),sign=dot<0?-1:1;
        dot=Math.min(1,Math.abs(dot));
        double first=1-t,second=t;
        if (dot<0.9995) {
            double angle=Math.acos(dot),sine=Math.sin(angle);
            first=Math.sin((1-t)*angle)/sine; second=Math.sin(t*angle)/sine;
        }
        second*=sign;
        double x=a.x()*first+b.x()*second,y=a.y()*first+b.y()*second,
            z=a.z()*first+b.z()*second,w=a.w()*first+b.w()*second;
        double length=Math.sqrt(x*x+y*y+z*z+w*w);
        return new Quaternionf((float)(x/length),(float)(y/length),(float)(z/length),(float)(w/length));
    }
    public static AxisAlignedBB box(Point foot,SupportDirection up,double width,double height,double depth) {
        Point center=up.toWorld(0,height/2,0),right=up.toWorld(width,0,0),vertical=up.toWorld(0,height,0),forward=up.toWorld(0,0,depth);
        double x=foot.x()+center.x(),y=foot.y()+center.y(),z=foot.z()+center.z();
        double sx=Math.abs(right.x())+Math.abs(vertical.x())+Math.abs(forward.x()),
            sy=Math.abs(right.y())+Math.abs(vertical.y())+Math.abs(forward.y()),
            sz=Math.abs(right.z())+Math.abs(vertical.z())+Math.abs(forward.z());
        return new AxisAlignedBB(x-sx/2,y-sy/2,z-sz/2,x+sx/2,y+sy/2,z+sz/2);
    }
    /** Keep wide/short bodies clear of both surfaces while changing the support frame. */
    public static double turnRadius(SupportDirection from,SupportDirection to,double width,double height,double depth) {
        AxisAlignedBB a=box(new Point(0,0,0),from,width,height,depth),b=box(new Point(0,0,0),to,width,height,depth);
        double first=Math.abs(to.x)*(a.maxX-a.minX)+Math.abs(to.y)*(a.maxY-a.minY)+Math.abs(to.z)*(a.maxZ-a.minZ);
        double second=Math.abs(from.x)*(b.maxX-b.minX)+Math.abs(from.y)*(b.maxY-b.minY)+Math.abs(from.z)*(b.maxZ-b.minZ);
        return Math.max(height,Math.max(first,second))/2;
    }
    public static double turnClearance(SupportDirection up,SupportDirection towards,double width,double height,double depth) {
        Point right=up.toWorld(width/2,0,0),forward=up.toWorld(0,0,depth/2);
        return Math.max(height/2,Math.abs(right.x()*towards.x+right.y()*towards.y+right.z()*towards.z)
            +Math.abs(forward.x()*towards.x+forward.y()*towards.y+forward.z()*towards.z));
    }
    public static Point fitSurfacePoint(Point foot,SupportDirection up,double width,double depth,java.util.function.Predicate<Point> valid) {
        if (valid.test(foot) || width<=1 && depth<=1) return foot;
        Point right=up.toWorld(1,0,0),forward=up.toWorld(0,0,1);
        for (int distance=1;distance<=8;distance++)
            for (int r=-2;r<=2;r++) for (int f=-2;f<=2;f++) {
                if (r*r+f*f!=distance) continue;
                Point candidate=new Point(foot.x()+(right.x()*r+forward.x()*f)*0.25,
                    foot.y()+(right.y()*r+forward.y()*f)*0.25,foot.z()+(right.z()*r+forward.z()*f)*0.25);
                if (valid.test(candidate)) return candidate;
            }
        return foot;
    }
}
