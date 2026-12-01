package io.github.webscreen.screen;

import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

public final class WebMapRenderer extends MapRenderer {

    private volatile byte[] pixels;

    public WebMapRenderer(byte fill) {
        byte[] initial = new byte[ScreenGeometry.TILE_PIXELS * ScreenGeometry.TILE_PIXELS];
        java.util.Arrays.fill(initial, fill);
        this.pixels = initial;
    }

    public void setPixels(byte[] pixels) {
        if (pixels != null && pixels.length == ScreenGeometry.TILE_PIXELS * ScreenGeometry.TILE_PIXELS) {
            this.pixels = pixels;
        }
    }

    @Override
    public void render(MapView map, MapCanvas canvas, org.bukkit.entity.Player player) {
        byte[] data = pixels;
        for (int y = 0; y < ScreenGeometry.TILE_PIXELS; y++) {
            int row = y * ScreenGeometry.TILE_PIXELS;
            for (int x = 0; x < ScreenGeometry.TILE_PIXELS; x++) {
                canvas.setPixel(x, y, data[row + x]);
            }
        }
    }
}
