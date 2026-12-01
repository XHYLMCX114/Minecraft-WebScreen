package io.github.webscreen.render;

import org.bukkit.map.MapPalette;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

public final class FrameEncoder {

    public static final int TILE_SIZE = 128;

    private final MapPaletteLUT palette;
    private final byte fallbackColor;

    @SuppressWarnings("deprecation")
    public FrameEncoder(MapPaletteLUT palette) {
        this.palette = palette;
        this.fallbackColor = MapPalette.DARK_GRAY;
    }

    public EncodedFrame encode(BufferedImage source, int tilesWide, int tilesHigh) {
        int pixelWidth = tilesWide * TILE_SIZE;
        int pixelHeight = tilesHigh * TILE_SIZE;
        BufferedImage image = source;
        if (image.getWidth() != pixelWidth || image.getHeight() != pixelHeight) {
            image = resize(source, pixelWidth, pixelHeight);
        }

        int[] pixels = image.getRGB(0, 0, pixelWidth, pixelHeight, null, 0, pixelWidth);
        byte[][] tiles = new byte[tilesWide * tilesHigh][TILE_SIZE * TILE_SIZE];

        for (int tileRow = 0; tileRow < tilesHigh; tileRow++) {
            int top = (tilesHigh - 1 - tileRow) * TILE_SIZE;
            for (int tileCol = 0; tileCol < tilesWide; tileCol++) {
                int left = tileCol * TILE_SIZE;
                byte[] out = tiles[tileRow * tilesWide + tileCol];
                int index = 0;
                for (int y = 0; y < TILE_SIZE; y++) {
                    int rowOffset = (top + y) * pixelWidth + left;
                    for (int x = 0; x < TILE_SIZE; x++) {
                        int argb = pixels[rowOffset + x];
                        int alpha = (argb >>> 24) & 0xFF;
                        int rgb;
                        if (alpha == 255) {
                            rgb = argb;
                        } else if (alpha == 0) {
                            rgb = 0;
                        } else {
                            int r = (((argb >> 16) & 0xFF) * alpha) / 255;
                            int g = (((argb >> 8) & 0xFF) * alpha) / 255;
                            int b = ((argb & 0xFF) * alpha) / 255;
                            rgb = (r << 16) | (g << 8) | b;
                        }
                        out[index++] = palette.map(rgb);
                    }
                }
            }
        }

        return new EncodedFrame(tilesWide, tilesHigh, tiles);
    }

    public EncodedFrame solid(int tilesWide, int tilesHigh) {
        byte[][] tiles = new byte[tilesWide * tilesHigh][TILE_SIZE * TILE_SIZE];
        for (byte[] tile : tiles) {
            java.util.Arrays.fill(tile, fallbackColor);
        }
        return new EncodedFrame(tilesWide, tilesHigh, tiles);
    }

    public EncodedFrame status(int tilesWide, int tilesHigh, String title, String detail, Color accent) {
        BufferedImage image = StatusImage.create(
                tilesWide * TILE_SIZE,
                tilesHigh * TILE_SIZE,
                title,
                detail,
                accent
        );
        return encode(image, tilesWide, tilesHigh);
    }

    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setColor(Color.BLACK);
            graphics.fillRect(0, 0, width, height);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }
}
