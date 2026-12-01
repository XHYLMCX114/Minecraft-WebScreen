package io.github.webscreen.screen;

import org.bukkit.map.MapView;

import java.util.UUID;

public final class ScreenTile {

    private final int index;
    private final int col;
    private final int row;
    private final MapView mapView;
    private final WebMapRenderer renderer;
    private UUID frameId;
    private byte[] pixels;
    private long version;

    public ScreenTile(int index, int col, int row, MapView mapView, WebMapRenderer renderer) {
        this.index = index;
        this.col = col;
        this.row = row;
        this.mapView = mapView;
        this.renderer = renderer;
        this.pixels = new byte[ScreenGeometry.TILE_PIXELS * ScreenGeometry.TILE_PIXELS];
    }

    public int index() {
        return index;
    }

    public int col() {
        return col;
    }

    public int row() {
        return row;
    }

    public MapView mapView() {
        return mapView;
    }

    public WebMapRenderer renderer() {
        return renderer;
    }

    public UUID frameId() {
        return frameId;
    }

    public void frameId(UUID frameId) {
        this.frameId = frameId;
    }

    public byte[] pixels() {
        return pixels;
    }

    public void pixels(byte[] pixels) {
        this.pixels = pixels;
        this.renderer.setPixels(pixels);
    }

    public long version() {
        return version;
    }

    public void bumpVersion() {
        this.version++;
    }
}
