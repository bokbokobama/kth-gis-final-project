package se.kth.ag2411.mapalgebra;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Locale;

public final class LegendPanel extends JPanel {
    private static final Color BACKGROUND = new Color(39, 44, 51);
    private static final Color FOREGROUND = new Color(230, 233, 237);
    private static final Color MUTED_FOREGROUND = new Color(161, 169, 178);

    private LayerStack.Entry entry;
    private double minimumValue = Double.NaN;
    private double maximumValue = Double.NaN;

    public LegendPanel() {
        setOpaque(true);
        setBackground(BACKGROUND);
        setPreferredSize(new Dimension(280, 70));
        setMinimumSize(new Dimension(120, 70));
    }

    public void setEntry(LayerStack.Entry entry) {
        this.entry = entry;
        minimumValue = Double.POSITIVE_INFINITY;
        maximumValue = Double.NEGATIVE_INFINITY;
        if (entry != null) {
            double[] range = LayerRenderer.colorRange(entry.getLayer(), entry.getPalette());
            minimumValue = range[0];
            maximumValue = range[1];
        }
        if (Double.isNaN(minimumValue) || minimumValue == Double.POSITIVE_INFINITY) {
            minimumValue = Double.NaN;
            maximumValue = Double.NaN;
        }
        repaint();
    }

    public double getMinimumValue() {
        return minimumValue;
    }

    public double getMaximumValue() {
        return maximumValue;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(entry == null ? MUTED_FOREGROUND : FOREGROUND);
        g.drawString(entry == null ? "No result available" : entry.getName(), 8, 15);
        if (entry == null || Double.isNaN(minimumValue)) {
            g.dispose();
            return;
        }

        int left = 8;
        int top = 23;
        int width = Math.max(1, getWidth() - 16);
        int height = 15;
        for (int x = 0; x < width; x++) {
            double normalized = width == 1 ? 0.5 : x / (double) (width - 1);
            Color color = LayerRenderer.colorAt(entry.getPalette(), normalized);
            g.setColor(color);
            g.drawLine(left + x, top, left + x, top + height - 1);
        }
        g.setColor(MUTED_FOREGROUND);
        g.drawRect(left, top, width - 1, height - 1);
        g.drawString(String.format(Locale.ROOT, "%.4g", minimumValue), left, top + height + 14);
        String maximum = String.format(Locale.ROOT, "%.4g", maximumValue);
        g.drawString(maximum, Math.max(left, getWidth() - 8 - g.getFontMetrics().stringWidth(maximum)),
                top + height + 14);
        g.dispose();
    }
}