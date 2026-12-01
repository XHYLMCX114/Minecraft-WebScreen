package io.github.webscreen.screen;

import org.bukkit.block.BlockFace;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ScreenGeometryTest {

    @Test
    void rightVectorDependsOnFacing() {
        assertEquals(BlockFace.EAST, ScreenGeometry.rightOf(BlockFace.SOUTH));
        assertEquals(BlockFace.WEST, ScreenGeometry.rightOf(BlockFace.NORTH));
        assertEquals(BlockFace.NORTH, ScreenGeometry.rightOf(BlockFace.EAST));
        assertEquals(BlockFace.SOUTH, ScreenGeometry.rightOf(BlockFace.WEST));
    }

    @Test
    void southFacingScreenHasExpectedCornerAndHit() {
        ScreenGeometry geometry = new ScreenGeometry(
                new Vector(0.5, 64.5, 0.5), BlockFace.SOUTH, 4, 3);

        Vector corner = geometry.corner();
        assertEquals(0.0, corner.getX(), 1.0E-6);
        assertEquals(64.0, corner.getY(), 1.0E-6);
        assertEquals(1.03125, corner.getZ(), 1.0E-6);

        Vector eye = new Vector(2.5, 65.5, 3.5);
        Vector target = new Vector(2.5, 65.5, 1.03125);
        ScreenGeometry.Hit hit = geometry.raycast(eye, target.clone().subtract(eye), 10.0);

        assertNotNull(hit);
        assertEquals(320, hit.pixelX());
        assertEquals(192, hit.pixelY());
        assertEquals(2, hit.tileCol());
        assertEquals(1, hit.tileRow());
    }

    @Test
    void rayLookingAwayOrFromBehindDoesNotHit() {
        ScreenGeometry geometry = new ScreenGeometry(
                new Vector(0.5, 64.5, 0.5), BlockFace.SOUTH, 4, 3);

        assertNull(geometry.raycast(new Vector(2.5, 65.5, 3.5), new Vector(0, 0, 1), 10.0));
        assertNull(geometry.raycast(new Vector(2.5, 65.5, -1.0), new Vector(0, 0, 1), 10.0));
    }

    @Test
    void northFacingCornerExtendsWestAndUsesNorthPlane() {
        ScreenGeometry geometry = new ScreenGeometry(
                new Vector(0.5, 64.5, 0.5), BlockFace.NORTH, 4, 3);

        Vector corner = geometry.corner();
        assertEquals(1.0, corner.getX(), 1.0E-6);
        assertEquals(64.0, corner.getY(), 1.0E-6);
        assertEquals(-0.03125, corner.getZ(), 1.0E-6);
    }
}
