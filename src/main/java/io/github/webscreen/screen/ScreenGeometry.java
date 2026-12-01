package io.github.webscreen.screen;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

public final class ScreenGeometry {

    public static final int TILE_PIXELS = 128;
    private static final double FRAME_OFFSET = 0.46875;

    private final BlockFace facing;
    private final BlockFace rightFace;
    private final int tilesWide;
    private final int tilesHigh;
    private final Vector normal;
    private final Vector right;
    private final Vector up;
    private final Vector corner;

    public ScreenGeometry(Vector anchorCenter, BlockFace facing, int tilesWide, int tilesHigh) {
        if (!isVertical(facing)) {
            throw new IllegalArgumentException("只支持竖直墙面");
        }
        if (tilesWide < 1 || tilesHigh < 1) {
            throw new IllegalArgumentException("屏幕尺寸必须大于 0");
        }

        this.facing = facing;
        this.rightFace = rightOf(facing);
        this.tilesWide = tilesWide;
        this.tilesHigh = tilesHigh;
        this.normal = facing.getDirection().normalize();
        this.right = rightFace.getDirection().normalize();
        this.up = new Vector(0, 1, 0);

        Vector tileZeroCenter = anchorCenter.clone().add(normal);
        Vector plane = tileZeroCenter.clone().subtract(normal.clone().multiply(FRAME_OFFSET));
        this.corner = plane.clone()
                .subtract(right.clone().multiply(0.5))
                .subtract(up.clone().multiply(0.5));
    }

    public static boolean isVertical(BlockFace face) {
        return face == BlockFace.NORTH || face == BlockFace.SOUTH
                || face == BlockFace.EAST || face == BlockFace.WEST;
    }

    public static BlockFace rightOf(BlockFace face) {
        return switch (face) {
            case SOUTH -> BlockFace.EAST;
            case NORTH -> BlockFace.WEST;
            case EAST -> BlockFace.NORTH;
            case WEST -> BlockFace.SOUTH;
            default -> BlockFace.EAST;
        };
    }

    public Block blockAt(Block anchor, int col, int row) {
        return blockAt(anchor, facing, rightFace, col, row);
    }

    public static Block blockAt(Block anchor, BlockFace facing, BlockFace rightFace, int col, int row) {
        return anchor.getRelative(facing)
                .getRelative(rightFace, col)
                .getRelative(BlockFace.UP, row);
    }

    public Hit raycast(Player player, double maxDistance) {
        Location eye = player.getEyeLocation();
        return raycast(eye.toVector(), eye.getDirection(), maxDistance);
    }

    public Hit raycast(Vector eye, Vector direction, double maxDistance) {
        Vector dir = direction.clone();
        if (dir.lengthSquared() < 1.0E-9) {
            return null;
        }
        dir.normalize();

        double denominator = dir.dot(normal);
        if (denominator > -1.0E-5) {
            return null;
        }

        double t = corner.clone().subtract(eye).dot(normal) / denominator;
        if (t <= 0 || t > maxDistance) {
            return null;
        }

        Vector hit = eye.clone().add(dir.multiply(t));
        double u = hit.clone().subtract(corner).dot(right);
        double v = hit.clone().subtract(corner).dot(up);
        if (u < 0 || u >= tilesWide || v < 0 || v >= tilesHigh) {
            return null;
        }

        int pixelX = (int) Math.floor(u * TILE_PIXELS);
        int pixelY = (int) Math.floor((tilesHigh - v) * TILE_PIXELS);
        pixelX = Math.max(0, Math.min(tilesWide * TILE_PIXELS - 1, pixelX));
        pixelY = Math.max(0, Math.min(tilesHigh * TILE_PIXELS - 1, pixelY));

        int col = Math.max(0, Math.min(tilesWide - 1, (int) Math.floor(u)));
        int row = Math.max(0, Math.min(tilesHigh - 1, (int) Math.floor(v)));
        return new Hit(pixelX, pixelY, col, row, t, hit);
    }

    public Location centerLocation(World world) {
        Vector center = corner.clone()
                .add(right.clone().multiply(tilesWide / 2.0))
                .add(up.clone().multiply(tilesHigh / 2.0));
        return new Location(world, center.getX(), center.getY(), center.getZ());
    }

    public BlockFace facing() {
        return facing;
    }

    public BlockFace rightFace() {
        return rightFace;
    }

    public int tilesWide() {
        return tilesWide;
    }

    public int tilesHigh() {
        return tilesHigh;
    }

    public int pixelWidth() {
        return tilesWide * TILE_PIXELS;
    }

    public int pixelHeight() {
        return tilesHigh * TILE_PIXELS;
    }

    public Vector corner() {
        return corner.clone();
    }

    public Vector normal() {
        return normal.clone();
    }

    public Vector right() {
        return right.clone();
    }

    public Vector up() {
        return up.clone();
    }

    public record Hit(int pixelX, int pixelY, int tileCol, int tileRow, double distance, Vector point) {
    }
}
