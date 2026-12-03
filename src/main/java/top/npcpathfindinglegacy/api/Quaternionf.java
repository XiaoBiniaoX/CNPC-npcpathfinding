package top.npcpathfindinglegacy.api;

/** Immutable quaternion (x,y,z,w). Java 8/1.12.2 has no built-in JOML; this type has no client dependency. */
public final class Quaternionf {
    private final float x, y, z, w;
    public Quaternionf(float x, float y, float z, float w) { this.x=x; this.y=y; this.z=z; this.w=w; }
    public float x() { return x; }
    public float y() { return y; }
    public float z() { return z; }
    public float w() { return w; }
}
