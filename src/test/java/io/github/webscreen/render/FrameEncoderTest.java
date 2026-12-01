package io.github.webscreen.render;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FrameEncoderTest {

    @Test
    void encodesTilesWithBottomRowFirst() {
        MapPaletteLUT lut = new MapPaletteLUT();
        FrameEncoder encoder = new FrameEncoder(lut);
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, 256, 128);
        graphics.setColor(Color.BLUE);
        graphics.fillRect(0, 128, 256, 128);
        graphics.dispose();

        EncodedFrame frame = encoder.encode(image, 2, 2);
        assertEquals(2, frame.tilesWide());
        assertEquals(2, frame.tilesHigh());
        assertEquals(4, frame.tiles().length);
        for (byte[] tile : frame.tiles()) {
            assertEquals(128 * 128, tile.length);
        }

        byte red = lut.map(Color.RED.getRGB());
        byte blue = lut.map(Color.BLUE.getRGB());

        // Screenshot top row is red, bottom row is blue. Tile indexes 0/1
        // are the screen's bottom row, 2/3 are the top row.
        assertEquals(blue, frame.tiles()[0][0]);
        assertEquals(blue, frame.tiles()[1][0]);
        assertEquals(red, frame.tiles()[2][0]);
        assertEquals(red, frame.tiles()[3][0]);
    }
}
