package se.kth.ag2411.mapalgebra;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

public class MapPanel extends JPanel {
    public BufferedImage image;
    public int scale;
    private double zoom;
    private static final double MIN_ZOOM = 0.25;
    private static final double MAX_ZOOM = 8.0;

    // CONSTRUCTORS
    // need to initialize both the attributes inherited from JPanel
    // and those added to this class.
    public MapPanel(BufferedImage image, int scale) {
        super(); // initializes the attributes inherited from JPanel.
        this.image = image;
        this.scale = scale;
        this.zoom = Math.clamp(scale, MIN_ZOOM, MAX_ZOOM);
        setToolTipText("Scroll to zoom; drag to pan");
        addMouseWheelListener(this::zoomWithWheel);
        MouseAdapter panHandler = new MouseAdapter() {
            private Point dragOrigin;
            private Point viewOrigin;

            @Override
            public void mousePressed(MouseEvent event) {
                JViewport viewport = getViewport();
                if (image != null && SwingUtilities.isLeftMouseButton(event) && viewport != null) {
                    dragOrigin = SwingUtilities.convertPoint(MapPanel.this, event.getPoint(), viewport);
                    viewOrigin = viewport.getViewPosition();
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                JViewport viewport = getViewport();
                if (dragOrigin != null && viewport != null) {
                    Point current = SwingUtilities.convertPoint(MapPanel.this, event.getPoint(), viewport);
                    viewport.setViewPosition(new Point(viewOrigin.x + dragOrigin.x - current.x,
                            viewOrigin.y + dragOrigin.y - current.y));
                }
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                dragOrigin = null;
                viewOrigin = null;
                setCursor(Cursor.getDefaultCursor());
            }
        };
        addMouseListener(panHandler);
        addMouseMotionListener(panHandler);
        updatePreferredSize();
    }

    public void setImage(BufferedImage image) {
        this.image = image;
        updatePreferredSize();
        revalidate();
        repaint();
    }

    void fitToViewport() {
        JViewport viewport = getViewport();
        if (image == null || viewport == null) {
            return;
        }
        Dimension extent = viewport.getExtentSize();
        if (extent.width <= 0 || extent.height <= 0) {
            return;
        }
        zoom = Math.min(MAX_ZOOM, Math.min(extent.width / (double) image.getWidth(),
                extent.height / (double) image.getHeight()));
        updatePreferredSize();
        revalidate();
        viewport.setViewPosition(new Point(0, 0));
        repaint();
    }

    private void zoomWithWheel(MouseWheelEvent event) {
        if (image != null) {
            zoomAt(event.getPoint(), Math.pow(1.15, -event.getWheelRotation()));
            event.consume();
        }
    }

    private void zoomAt(Point cursor, double factor) {
        JViewport viewport = getViewport();
        if (viewport == null) {
            return;
        }

        Point viewPosition = viewport.getViewPosition();
        Point viewportCursor = SwingUtilities.convertPoint(this, cursor, viewport);
        double imageX = (viewPosition.x + viewportCursor.x) / zoom;
        double imageY = (viewPosition.y + viewportCursor.y) / zoom;
        zoom = Math.clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM);
        updatePreferredSize();
        revalidate();
        int newX = (int) Math.round(imageX * zoom - viewportCursor.x);
        int newY = (int) Math.round(imageY * zoom - viewportCursor.y);
        Dimension viewSize = getPreferredSize();
        Dimension extentSize = viewport.getExtentSize();
        int maxX = Math.max(0, viewSize.width - extentSize.width);
        int maxY = Math.max(0, viewSize.height - extentSize.height);
        viewport.setViewPosition(new Point(Math.clamp(maxX, 0, newX),
                Math.clamp(maxY, 0, newY)));
        repaint();
    }

    private JViewport getViewport() {
        return getParent() instanceof JViewport ? (JViewport) getParent() : null;
    }

    private void updatePreferredSize() {
        if (image != null) {
            setPreferredSize(new Dimension((int) Math.ceil(image.getWidth() * zoom),
                    (int) Math.ceil(image.getHeight() * zoom)));
        }
    }

    // OTHER METHODS
    // including methods inherited from JPanel, one of which is modified as follows:
    @Override
    protected void paintComponent(Graphics g) {
        // First, do what JPanel would normally do.
        super.paintComponent(g);
        // Then, draw the image at the specified scale.
        if (image == null) {
            g.setColor(new Color(115, 123, 132));
            String message = "Suitability result will appear here";
            FontMetrics metrics = g.getFontMetrics();
            g.drawString(message, Math.max(12, (getWidth() - metrics.stringWidth(message)) / 2), getHeight() / 2);
            return;
        }
        g.drawImage(image, 0, 0, (int) Math.ceil(image.getWidth() * zoom),
                (int) Math.ceil(image.getHeight() * zoom), this);
    }
}
