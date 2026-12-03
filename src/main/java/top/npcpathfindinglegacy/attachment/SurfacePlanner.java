package top.npcpathfindinglegacy.attachment;

import java.util.*;
import java.util.function.Function;
import top.npcpathfindinglegacy.pathfinding.*;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.*;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Mode 2 six-support-frame graph, ported from 1.20.1. Ground/ladder neighbors retain the existing planner. */
public final class SurfacePlanner {
    private static final class Frame {
        final GridPos pos; final SupportDirection up; final Action action;
        Frame(GridPos pos,SupportDirection up,Action action) { this.pos=pos; this.up=up; this.action=action; }
        @Override public int hashCode() { return Objects.hash(pos,up,action); }
        @Override public boolean equals(Object value) {
            if (!(value instanceof Frame)) return false;
            Frame f=(Frame)value; return pos.equals(f.pos) && up==f.up && action==f.action;
        }
    }
    private static final class Move {
        final Frame frame; final List<Step> steps;
        Move(Frame frame,List<Step> steps) { this.frame=frame; this.steps=steps; }
    }
    private static final class Key {
        final Frame frame; final boolean wall;
        Key(Frame frame,boolean wall) { this.frame=frame; this.wall=wall; }
        @Override public int hashCode() { return Objects.hash(frame,wall); }
        @Override public boolean equals(Object value) { return value instanceof Key && frame.equals(((Key)value).frame) && wall==((Key)value).wall; }
    }
    private static final class Node {
        final Key key; final Node parent; final List<Step> steps; final double cost,estimate;
        Node(Key key,Node parent,List<Step> steps,double cost,double estimate) {
            this.key=key; this.parent=parent; this.steps=steps; this.cost=cost; this.estimate=estimate;
        }
    }
    private final TerrainSnapshot terrain;
    private final SurfaceSnapshot world;
    private final RoutePlanner.Settings settings;
    private final Set<Edge> failures;
    private final CombatTactics combat;
    private final int seed;
    private final Function<GridPos,List<Step>> ground;
    private final Map<Frame,List<Move>> neighbors=new HashMap<>();
    private final Map<Frame,Boolean> valid=new HashMap<>();
    public SurfacePlanner(TerrainSnapshot terrain,RoutePlanner.Settings settings,Set<Edge> failures,CombatTactics combat,int seed,Function<GridPos,List<Step>> ground) {
        this.terrain=terrain; world=terrain.surfaces(); this.settings=settings; this.failures=failures; this.combat=combat; this.seed=seed; this.ground=ground;
    }
    private Point point(Frame frame) { return world.point(terrain,frame.pos,frame.up); }
    private boolean valid(Frame frame) { return valid.computeIfAbsent(frame,f -> f.action==Action.LADDER?terrain.standable(f.pos,true):world.valid(point(f),f.up)); }
    private static Action action(SupportDirection up) { return up==SupportDirection.UP?Action.WALK:Action.WALL; }
    private Step step(Frame frame,Point point) { return new Step(frame.pos,frame.action,frame.up,point); }
    public PlannedRoute search(GridPos start,GridPos goal,int accuracy) {
        Frame first=new Frame(start,world.startUp,action(world.startUp));
        if (!valid(first)) {
            Frame closest=null; double distance=Double.MAX_VALUE; Point origin=point(first);
            for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) {
                Frame candidate=new Frame(start.offset(x,y,z),world.startUp,action(world.startUp));
                if (!valid(candidate)) continue;
                double cost=point(candidate).distance(origin);
                if (cost<distance) { closest=candidate; distance=cost; }
            }
            first=closest!=null?closest:new Frame(start,SupportDirection.UP,terrain.ladder(start)?Action.LADDER:Action.WALK);
            if (!valid(first)) return null;
        }
        if (settings.wallPreference()==1) {
            PlannedRoute preferred=search(first,goal,accuracy,1,false);
            if (preferred!=null && preferred.reached()) return preferred;
        }
        if (settings.wallPreference()==4) {
            PlannedRoute preferred=search(first,goal,accuracy,7,true);
            if (preferred!=null && preferred.reached()) return preferred;
        }
        return search(first,goal,accuracy,7,false);
    }
    private PlannedRoute search(Frame first,GridPos goal,int accuracy,int allowed,boolean requireWall) {
        if (allowed==1 && first.action!=Action.WALK) return null;
        PriorityQueue<Node> open=new PriorityQueue<>(Comparator.comparingDouble((Node n)->n.estimate).thenComparingInt(n->n.key.frame.pos.hashCode()^seed));
        Map<Key,Double> costs=new HashMap<>();
        Node root=new Node(new Key(first,false),null,Collections.singletonList(step(first,point(first))),0,remaining(first,goal,accuracy));
        open.add(root); costs.put(root.key,0.0); Node partial=root; int visited=0;
        while (!open.isEmpty() && visited++<settings.maxNodes()) {
            if (Thread.currentThread().isInterrupted()) return null;
            Node current=open.poll(); if (current.cost>costs.get(current.key)+1.0E-6) continue;
            Frame from=current.key.frame;
            if (remaining(from,goal,accuracy)<remaining(partial.key.frame,goal,accuracy)) partial=current;
            if (reached(from,goal,accuracy)) {
                if (!requireWall || current.key.wall || current==root) return finish(current,goal,true);
                continue;
            }
            for (Move move:moves(from)) {
                Frame to=move.frame; int type=to.action==Action.WALL?4:to.action==Action.LADDER?2:1;
                if ((type&allowed)==0 || Math.abs(to.pos.y()-first.pos.y())>24 || to.pos.manhattan(goal)>first.pos.manhattan(goal)+32) continue;
                boolean repeated=false;
                for (Node n=current;n!=null;n=n.parent) if (n.key.frame.equals(to)) { repeated=true; break; }
                if (repeated) continue;
                boolean wall=current.key.wall || from.up!=SupportDirection.UP && from.up==to.up && point(from).distance(point(to))>0.2;
                Key key=new Key(to,wall);
                double cost=current.cost+cost(step(from,point(from)),move.steps)+(failures.contains(new Edge(from.pos,to.pos))?12:0);
                if (costs.getOrDefault(key,Double.POSITIVE_INFINITY)<=cost+1.0E-6) continue;
                costs.put(key,cost); open.add(new Node(key,current,move.steps,cost,cost+remaining(to,goal,accuracy)));
            }
        }
        return partial==root || first.pos.manhattan(partial.key.frame.pos)<2?null:finish(partial,goal,false);
    }
    private List<Move> moves(Frame from) {
        List<Move> cached=neighbors.get(from); if (cached!=null) return cached;
        List<Move> result=new ArrayList<>(); Point a=point(from);
        if (from.up==SupportDirection.UP) for (Step old:ground.apply(from.pos)) {
            Action movement=old.action();
            if (terrain.ladder(old.position()) && !terrain.standable(old.position(),false)) movement=Action.LADDER;
            Frame to=new Frame(old.position(),SupportDirection.UP,movement);
            if (movement==Action.WALK && !world.line(a,point(to),from.up)) continue;
            result.add(new Move(to,Collections.singletonList(step(to,point(to)))));
        }
        Point right=from.up.toWorld(1,0,0),forward=from.up.toWorld(0,0,1);
        if (from.action!=Action.LADDER) for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
            if (x==0 && z==0) continue;
            Frame to=new Frame(from.pos.offset((int)(right.x()*x+forward.x()*z),(int)(right.y()*x+forward.y()*z),(int)(right.z()*x+forward.z()*z)),from.up,action(from.up));
            if (valid(to) && world.line(a,point(to),from.up)) result.add(new Move(to,Collections.singletonList(step(to,point(to)))));
        }
        if (from.action!=Action.LADDER) {
            int radius=Math.max(2,(int)Math.ceil(Math.max(world.height,Math.max(world.width,world.depth))/2)+1);
            for (SupportDirection up:SupportDirection.values()) {
                if (up.dot(from.up)!=0) continue;
                for (int i=-radius;i<=radius;i++) for (int j=-radius;j<=radius;j++) {
                    Frame to=new Frame(from.pos.offset(from.up.x*i+up.x*j,from.up.y*i+up.y*j,from.up.z*i+up.z*j),up,action(up));
                    if (!valid(to)) continue;
                    Point b=point(to); Point[] turn=world.turn(a,from.up,b,up);
                    if (turn!=null) result.add(new Move(to,Arrays.asList(step(from,turn[0]),step(to,turn[1]),step(to,b))));
                }
            }
        }
        neighbors.put(from,result); return result;
    }
    private double weight(Action action) {
        if (action==Action.LADDER) return 1.1;
        return (settings.wallPreference()<=2)==(action!=Action.WALL)?1.0:1.2;
    }
    private double cost(Step previous,List<Step> steps) {
        double result=0;
        for (Step step:steps) {
            result+=previous.foot().distance(step.foot())*weight(step.action())
                +(previous.support()!=step.support() || category(previous.action())!=category(step.action())?2:0);
            previous=step;
        }
        return result;
    }
    private static Action category(Action action) { return action==Action.WALL || action==Action.LADDER?action:Action.WALK; }
    private boolean reached(Frame frame,GridPos goal,int accuracy) {
        if (combat==null || !combat.ranged()) return frame.pos.distanceSquared(goal)<=accuracy*accuracy;
        Point p=point(frame),target=combat.exactThreat(); if (target==null) return combat.accepts(terrain,frame.pos);
        double distance=combat.exactThreatBox()==null?p.distance(target):CombatTactics.distance(world.box(p,frame.up),combat.exactThreatBox());
        Point eye=new Point(p.x()+frame.up.x*combat.eyeHeight(),p.y()+frame.up.y*combat.eyeHeight(),p.z()+frame.up.z*combat.eyeHeight());
        return distance>=combat.minimumRange() && distance<=combat.maximumRange() && (!combat.requiresSight()
            || terrain.lineOfSight(eye,new Point(target.x(),target.y()+combat.targetEyeHeight(),target.z())));
    }
    private double remaining(Frame frame,GridPos goal,int accuracy) {
        return combat!=null && combat.ranged()?combat.heuristic(frame.pos):Math.max(0,Math.sqrt(frame.pos.distanceSquared(goal))-accuracy);
    }
    private PlannedRoute finish(Node last,GridPos goal,boolean reached) {
        List<Node> chain=new ArrayList<>(); for (Node n=last;n!=null;n=n.parent) chain.add(n); Collections.reverse(chain);
        List<Step> raw=new ArrayList<>(); for (Node n:chain) raw.addAll(n.steps);
        List<Step> smooth=new ArrayList<>(); int at=0; smooth.add(raw.get(0));
        while (at<raw.size()-1) {
            int farthest=at+1; Step from=raw.get(at);
            if (category(from.action())==from.action() && from.action()!=Action.LADDER)
                for (int next=at+2;next<raw.size();next++) {
                    Step to=raw.get(next),prior=raw.get(next-1);
                    if (to.support()!=from.support() || to.action()!=from.action() || prior.support()!=from.support() || prior.action()!=from.action()) break;
                    if (world.line(from.foot(),to.foot(),from.support())) farthest=next;
                }
            smooth.add(raw.get(farthest)); at=farthest;
        }
        return new PlannedRoute(smooth,goal,reached,cost(smooth.get(0),smooth.subList(1,smooth.size())));
    }
}
