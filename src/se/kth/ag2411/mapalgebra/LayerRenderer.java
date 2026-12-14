package se.kth.ag2411.mapalgebra;

import java.awt.Color;
import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;

public final class LayerRenderer {
    private LayerRenderer() {
    }

    public static BufferedImage renderLayer(LayerStack.Entry entry) {
        Layer layer = entry.getLayer();
        BufferedImage image = new BufferedImage(layer.nCols, layer.nRows, BufferedImage.TYPE_INT_ARGB);
        double[] range = colorRange(layer, entry.getPalette());
        double min = range[0];
        double max = range[1];
        if (Double.isNaN(min)) {
            return image;
        }

        for (int i = 0; i < layer.values.length; i++) {
            double value = layer.values[i];
            if (value == layer.nullValue || !Double.isFinite(value)) {
                continue;
            }
            double normalized;
            if (max == min) {
                normalized = 0.5;
            } else {
                double dataRange = max - min;
                if (Double.isFinite(dataRange)) {
                    normalized = (value - min) / dataRange;
                } else {
                    double scale = Math.max(Math.abs(min), Math.max(Math.abs(max), Math.abs(value)));
                    normalized = (value / scale - min / scale) / (max / scale - min / scale);
                }
            }
            Color color = colorAt(entry.getPalette(), normalized);
            image.setRGB(i % layer.nCols, i / layer.nCols, color.getRGB());
        }
        return image;
    }

    public static double[] colorRange(Layer layer, LayerStack.Palette palette) {
        if (layer == null || layer.values == null || layer.nRows <= 0 || layer.nCols <= 0
                || layer.values.length != (long) layer.nRows * layer.nCols) {
            throw new IllegalArgumentException("A valid raster layer is required to calculate its color range.");
        }
        double minimum = layer.getMinimumValue();
        double maximum = layer.getMaximumValue();
        if (Double.isNaN(minimum) || Double.isNaN(maximum)) {
            return new double[]{Double.NaN, Double.NaN};
        }
        return new double[]{minimum, maximum};
    }

    public static BufferedImage renderLandSilhouette(Layer landMask) {
        if (landMask == null || landMask.values == null || landMask.nRows <= 0 || landMask.nCols <= 0
                || landMask.values.length != (long) landMask.nRows * landMask.nCols) {
            throw new IllegalArgumentException("A valid land mask is required to render its silhouette.");
        }
        BufferedImage image = new BufferedImage(landMask.nCols, landMask.nRows, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < landMask.values.length; i++) {
            double value = landMask.values[i];
            image.setRGB(i % landMask.nCols, i / landMask.nCols,
                    value == landMask.nullValue || !Double.isFinite(value) ? Color.WHITE.getRGB() : Color.BLACK.getRGB());
        }
        return image;
    }

    public static void drawMaximumMarkers(BufferedImage image, Layer hotspots) {
        if (image == null || hotspots == null || image.getWidth() != hotspots.nCols
                || image.getHeight() != hotspots.nRows || hotspots.values == null
                || hotspots.values.length != (long) hotspots.nRows * hotspots.nCols) {
            throw new IllegalArgumentException("Maximum markers must match the hotspot raster dimensions.");
        }
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (int i = 0; i < hotspots.values.length; i++) {
            double value = hotspots.values[i];
            if (value == hotspots.nullValue || !Double.isFinite(value) || value <= 0) {
                continue;
            }
            int x = i % hotspots.nCols;
            int y = i / hotspots.nCols;
            graphics.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            graphics.setColor(new Color(220, 30, 45));
            graphics.drawOval(x - 8, y - 8, 16, 16);
        }
        graphics.dispose();
    }

    public static BufferedImage composite(List<LayerStack.Entry> entries, int width, int height, Color background) {
        if (width <= 0 || height <= 0 || background == null) {
            throw new IllegalArgumentException("A positive image size and background color are required.");
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(background);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        return composite(entries, image);
    }

    public static BufferedImage composite(List<LayerStack.Entry> entries, BufferedImage baseMap) {
        if (entries == null || baseMap == null || baseMap.getWidth() <= 0 || baseMap.getHeight() <= 0) {
            throw new IllegalArgumentException("A layer list and valid base map image are required.");
        }
        int width = baseMap.getWidth();
        int height = baseMap.getHeight();
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.drawImage(baseMap, 0, 0, width, height, null);
        for (int i = entries.size() - 1; i >= 0; i--) {
            LayerStack.Entry entry = entries.get(i);
            if (entry.isVisible()) {
                graphics.drawImage(renderLayer(entry), 0, 0, width, height, null);
            }
        }
        graphics.dispose();
        return image;
    }

    public static BufferedImage overlayImage(BufferedImage baseImage, BufferedImage overlay) {
        if (baseImage == null || overlay == null) {
            throw new IllegalArgumentException("A base image and overlay image are required.");
        }
        BufferedImage image = new BufferedImage(baseImage.getWidth(), baseImage.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.drawImage(baseImage, 0, 0, null);
        graphics.drawImage(overlay, 0, 0, image.getWidth(), image.getHeight(), null);
        graphics.dispose();
        return image;
    }

    static Color colorAt(LayerStack.Palette palette, double value) {
        value = Math.max(0, Math.min(1, value));
        if (palette == LayerStack.Palette.CYCLIC_SPECTRUM) {
            return Color.getHSBColor((float) value, 1f, 1f);
        }
        return interpolate(value, new Color[]{new Color(68, 1, 84), new Color(59, 82, 139),
                new Color(33, 145, 140), new Color(94, 201, 98), new Color(253, 231, 37)});
    }

    private static Color interpolate(double value, Color[] stops) {
        double position = value * (stops.length - 1);
        int start = Math.min(stops.length - 2, (int) position);
        double fraction = position - start;
        Color first = stops[start];
        Color second = stops[start + 1];
        return new Color(interpolate(first.getRed(), second.getRed(), fraction),
                interpolate(first.getGreen(), second.getGreen(), fraction),
                interpolate(first.getBlue(), second.getBlue(), fraction));
    }

    private static int interpolate(int first, int second, double fraction) {
        return (int) Math.round(first + (second - first) * fraction);
    }

}