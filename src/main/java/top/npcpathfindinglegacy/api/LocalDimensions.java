package top.npcpathfindinglegacy.api;

/** Immutable effective collision size before attachment rotation, in local X/Y/Z order, in blocks. */
public final class LocalDimensions {
    private final double width, height, depth;
    public LocalDimensions(double width, double height, double depth) {
        this.width = width; this.height = height; this.depth = depth;
    }
    public double width() { return width; }
    public double height() { return height; }
    public double depth() { return depth; }
    @Override public boolean equals(Object other) {
        if (!(other instanceof LocalDimensions)) return false;
        LocalDimensions size = (LocalDimensions)other;
        return Double.compare(width,size.width) == 0 && Double.compare(height,size.height) == 0
            && Double.compare(depth,size.depth) == 0;
    }
    @Override public int hashCode() { return java.util.Objects.hash(width,height,depth); }
    @Override public String toString() { return "LocalDimensions[" + width + ", " + height + ", " + depth + "]"; }
}
