package top.npcpathfindinglegacy.pathfinding;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.util.math.AxisAlignedBB;
import bin.cnpcplus.api.hitbox.NpcHitboxSize;
import top.npcpathfindinglegacy.api.Quaternionf;
import top.npcpathfindinglegacy.attachment.*;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Production numeric graph and real CNPCplus rectangular dimension descriptor, without a game. */
final class SurfaceRouteSelfCheck {
    private static final int MIN = -6, SIZE = 20;
    private static final int SOLID = TerrainSnapshot.SUPPORT | TerrainSnapshot.WALL_NORTH | TerrainSnapshot.WALL_SOUTH
        | TerrainSnapshot.WALL_EAST | TerrainSnapshot.WALL_WEST;
    static void run() {
        for (SupportDirection up : SupportDirection.values()) {
            Point original = new Point(1.2,2.3,-3.4), v = up.toWorld(original.x(),original.y(),original.z());
            require(up.toLocal(v.x(),v.y(),v.z()).distance(original) < 1.0E-6,"Frame inverse: " + up);
            Quaternionf q = SupportGeometry.rotation(up);
            Point render = new Point(2*(q.x()*q.y()-q.z()*q.w()),1-2*(q.x()*q.x()+q.z()*q.z()),2*(q.y()*q.z()+q.x()*q.w()));
            require(render.distance(new Point(up.x,up.y,up.z)) < 1.0E-5,"Render matches outward normal");
            AxisAlignedBB box = new AttachedDimensions(up,new NpcHitboxSize(.6,1.8,1.1)).makeBoundingBox(2,3,4);
            Point expected = up.toWorld(0,.9,0);
            require(new Point((box.minX+box.maxX)/2,(box.minY+box.maxY)/2,(box.minZ+box.maxZ)/2)
                .distance(new Point(2+expected.x(),3+expected.y(),4+expected.z())) < 1.0E-6,"Foot anchor preserved");
            double[] axes = {box.maxX-box.minX,box.maxY-box.minY,box.maxZ-box.minZ}; Arrays.sort(axes);
            require(Math.abs(axes[0]-.6)+Math.abs(axes[1]-1.1)+Math.abs(axes[2]-1.8) < 1.0E-6,"Independent XYZ preserved");
            TerrainSnapshot terrain = fixture(up,p -> (p.x()+.5)*up.x+(p.y()+.5)*up.y+(p.z()+.5)*up.z < 0);
            GridPos start = cell(up.toWorld(.5,.5,.5)), goal = cell(up.toWorld(3.5,.5,2.5));
            PlannedRoute route = plan(terrain,start,goal,3);
            require(route != null && route.reached(),"Six-face route: " + up);
            require(route.steps().stream().allMatch(s -> s.support() == up),"Stay on support plane: " + up);
            checkSegments(terrain,route);
            require(Math.abs(route.cost()-Math.sqrt(13)*(up == SupportDirection.UP ? 1.2 : 1)) < 1.0E-5,"True 3D smoothed cost: " + up);
        }
        TerrainSnapshot room = fixture(SupportDirection.UP,p -> p.y() < 0 || p.x() < 0 || p.y() >= 7);
        GridPos floor = new GridPos(0,0,2), ceiling = new GridPos(3,6,2);
        PlannedRoute round = plan(room,floor,ceiling,3);
        require(round != null && round.reached(),"Floor-wall-ceiling route");
        require(round.steps().stream().anyMatch(s -> s.support() == SupportDirection.EAST),"Actual wall support");
        require(round.steps().stream().anyMatch(s -> s.support() == SupportDirection.DOWN),"Ceiling support");
        checkSegments(room,round);
        TerrainSnapshot outer = fixture(SupportDirection.EAST,p -> p.x() < 3 && p.z() < 3);
        PlannedRoute corner = plan(outer,new GridPos(3,5,1),new GridPos(2,7,3),3);
        require(corner != null && corner.reached() && corner.steps().stream().anyMatch(s -> s.support() == SupportDirection.SOUTH),"Outside corner");
        checkSegments(outer,corner);
        TerrainSnapshot reverseRoom = fixture(SupportDirection.DOWN,p -> p.y() < 0 || p.x() < 0 || p.y() >= 7);
        PlannedRoute reverse = plan(reverseRoom,ceiling,floor,3);
        require(reverse != null && reverse.reached(),"Ceiling-wall-floor route"); checkSegments(reverseRoom,reverse);
        TerrainSnapshot lane = fixture(SupportDirection.UP,p -> p.y() < 0 || p.x() < 0);
        for (int pref=1;pref<=4;pref++) {
            PlannedRoute route = plan(lane,floor,floor.offset(0,0,9),pref);
            require(route != null && route.reached(),"Four preferences reach: " + pref);
            require(route.steps().stream().anyMatch(s -> s.support() != SupportDirection.UP) == (pref == 4),"Preference and switch costs: " + pref);
            checkSegments(lane,route);
        }
        TerrainSnapshot voids = fixture(SupportDirection.EAST,p -> p.x() < 0 && (p.y() < 2 || p.y() > 5));
        PlannedRoute gap = plan(voids,new GridPos(0,0,2),new GridPos(0,7,2),3);
        require(gap == null || !gap.reached(),"No flying across missing wall");
        for (double[] size:new double[][]{{1.4,.9,1.4},{.9,.6,.9},{2.4,2,.6},{.6,2,2.4}}) {
            TerrainSnapshot shortBody=fixture(SupportDirection.UP,p -> p.y()<0 || p.x()<0 && p.y()<5,size[0],size[1],size[2]);
            PlannedRoute up=plan(shortBody,new GridPos(3,0,2),new GridPos(-3,5,2),3);
            require(up!=null && up.reached(),"Wide/short body climbs and turns onto platform");checkSegments(shortBody,up);
        }
        Thread.currentThread().interrupt();
        require(plan(room,floor,ceiling,3) == null,"Cancellation"); Thread.interrupted();
        System.out.println("Surface checks passed: six frames/rectangular CNPCplus dimensions, floor-wall-ceiling/reverse, outside corner, preferences, 3D costs, support/collision, gaps and cancellation");
    }
    private static void checkSegments(TerrainSnapshot terrain,PlannedRoute route) {
        SurfaceSnapshot world = terrain.surfaces();
        for (int i=0;i<route.steps().size();i++) {
            PlannedRoute.Step s = route.steps().get(i);
            require(world.valid(s.foot(),s.support()),"Valid attachment: " + s);
            if (i == 0) continue;
            PlannedRoute.Step a = route.steps().get(i-1);
            if (a.support() == s.support()) require(world.line(a.foot(),s.foot(),s.support()),"Continuous support/collision");
            else {
                double radius=SupportGeometry.turnRadius(a.support(),s.support(),world.width,world.height,world.depth);
                require(new Point(a.foot().x()+a.support().x*radius,a.foot().y()+a.support().y*radius,a.foot().z()+a.support().z*radius)
                    .distance(new Point(s.foot().x()+s.support().x*radius,s.foot().y()+s.support().y*radius,s.foot().z()+s.support().z*radius)) < .03
                    || a.foot().distance(s.foot()) < .03,"Connected handover");
            }
        }
    }
    private static PlannedRoute plan(TerrainSnapshot terrain,GridPos start,GridPos goal,int preference) {
        return new RoutePlanner(terrain,new RoutePlanner.Settings(2,50,50,0,0,1800,preference),Collections.emptySet()).search(start,goal,0);
    }
    private static GridPos cell(Point p) { return new GridPos((int)Math.floor(p.x()),(int)Math.floor(p.y()),(int)Math.floor(p.z())); }
    private static TerrainSnapshot fixture(SupportDirection up,Predicate<GridPos> solid) {
        return fixture(up,solid,.6,1.8,1.1);
    }
    private static TerrainSnapshot fixture(SupportDirection up,Predicate<GridPos> solid,double width,double height,double depth) {
        byte[] flags = new byte[SIZE*SIZE*SIZE]; Map<GridPos,SurfaceSnapshot.Cell> cells = new HashMap<>();
        for (int y=0;y<SIZE;y++) for (int z=0;z<SIZE;z++) for (int x=0;x<SIZE;x++) {
            GridPos p = new GridPos(x+MIN,y+MIN,z+MIN); boolean full = solid.test(p);
            flags[(y*SIZE+z)*SIZE+x] = (byte)(full ? SOLID : TerrainSnapshot.BODY);
            cells.put(p,new SurfaceSnapshot.Cell(full ? Collections.singletonList(new AxisAlignedBB(p.x(),p.y(),p.z(),p.x()+1,p.y()+1,p.z()+1)) : Collections.emptyList(),full ? 63 : 0));
        }
        TerrainSnapshot terrain = new TerrainSnapshot(new GridPos(MIN,MIN,MIN),SIZE,SIZE,SIZE,false,flags,width,height,depth,null,null,Collections.emptyMap());
        terrain.setSurfaces(new SurfaceSnapshot(cells,width,height,depth,up)); return terrain;
    }
    private static void require(boolean value,String message) { if (!value) throw new AssertionError(message); }
}
