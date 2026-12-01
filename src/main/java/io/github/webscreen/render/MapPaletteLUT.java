package io.github.webscreen.render;

import org.bukkit.map.MapPalette;

/**
 * A fast RGB -> MapPalette lookup table. matchColor() is far too slow to call
 * 16k times per tile per frame, so colors are reduced to 5 bits per channel
 * first.
 */
public final class MapPaletteLUT {

    private static final int BITS = 5;
    private static final int LEVELS = 1 << BITS; // 32
    private static final int SHIFT = 8 - BITS;
    private static final int MASK = LEVELS - 1;

    private final byte[] table = new byte[LEVELS * LEVELS * LEVELS];

    @SuppressWarnings("deprecation")
    public MapPaletteLUT() {
        for (int r = 0; r < LEVELS; r++) {
            for (int g = 0; g < LEVELS; g++) {
                for (int b = 0; b < LEVELS; b++) {
                    int rr = Math.min(255, (r << SHIFT) + (1 << (SHIFT - 1)));
                    int gg = Math.min(255, (g << SHIFT) + (1 << (SHIFT - 1)));
                    int bb = Math.min(255, (b << SHIFT) + (1 << (SHIFT - 1)));
                    table[index(r, g, b)] = MapPalette.matchColor(rr, gg, bb);
                }
            }
        }
    }

    public byte map(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return table[index(r >> SHIFT, g >> SHIFT, b >> SHIFT)];
    }

    private static int index(int r, int g, int b) {
        return ((r & MASK) << (BITS * 2)) | ((g & MASK) << BITS) | (b & MASK);
    }
}
