package io.github.webscreen.render;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

public final class StatusImage {

    private StatusImage() {
    }

    public static BufferedImage create(int width, int height, String title, String detail, Color accent) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0, 0, new Color(16, 19, 26), 0, height, new Color(28, 33, 44)));
            g.fillRect(0, 0, width, height);

            g.setColor(new Color(255, 255, 255, 10));
            for (int x = 0; x < width; x += 32) {
                g.drawLine(x, 0, x, height);
            }
            for (int y = 0; y < height; y += 32) {
                g.drawLine(0, y, width, y);
            }

            g.setColor(accent);
            g.fillRect(0, 0, width, Math.max(4, height / 96));

            int titleSize = Math.max(16, Math.min(34, width / 16));
            Font titleFont = font(Font.BOLD, titleSize);
            Font detailFont = font(Font.PLAIN, Math.max(11, titleSize / 2));
            Font smallFont = font(Font.PLAIN, Math.max(9, titleSize / 4));

            g.setFont(titleFont);
            drawCentered(g, title == null ? "" : title, width, (int) (height * 0.40), Color.WHITE);

            if (detail != null && !detail.isBlank()) {
                g.setFont(detailFont);
                List<String> lines = wrap(g, detail, (int) (width * 0.82), 4);
                int lineHeight = g.getFontMetrics().getHeight();
                int startY = (int) (height * 0.40) + titleSize + lineHeight;
                g.setColor(new Color(190, 198, 212));
                for (int i = 0; i < lines.size(); i++) {
                    drawCentered(g, lines.get(i), width, startY + i * lineHeight, new Color(190, 198, 212));
                }
            }

            g.setFont(smallFont);
            g.setColor(new Color(120, 130, 148));
            drawCentered(g, "WebScreen", width, height - Math.max(8, height / 32), new Color(120, 130, 148));
        } finally {
            g.dispose();
        }
        return image;
    }

    private static Font font(int style, int size) {
        Font font = new Font("Microsoft YaHei", style, size);
        if (!"Microsoft YaHei".equals(font.getFamily())) {
            font = new Font(Font.SANS_SERIF, style, size);
        }
        return font;
    }

    private static void drawCentered(Graphics2D g, String text, int width, int baseline, Color color) {
        FontMetrics metrics = g.getFontMetrics();
        int x = Math.max(4, (width - metrics.stringWidth(text)) / 2);
        g.setColor(color);
        g.drawString(text, x, baseline);
    }

    private static List<String> wrap(Graphics2D g, String text, int maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        String normalized = text.replace('\n', ' ').replace('\r', ' ').trim();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            current.append(c);
            if (g.getFontMetrics().stringWidth(current.toString()) > maxWidth) {
                current.deleteCharAt(current.length() - 1);
                if (!current.isEmpty()) {
                    lines.add(current.toString());
                    current.setLength(0);
                }
                current.append(c);
                if (lines.size() >= maxLines) {
                    break;
                }
            }
        }
        if (lines.size() < maxLines && !current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }
}
