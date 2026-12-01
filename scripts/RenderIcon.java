import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

import javax.imageio.ImageIO;

/**
 * Rasterises branding/torrenta-icon.svg to a 512 px PNG with Java2D, the JDK's own renderer: no
 * library, no ImageMagick (whose SVG renderer drops the gradient and the stroked paths).
 *
 * <p>The geometry is the SVG's, element for element: the tile, the tray (one stroked path with round
 * caps and joins) and the arrow (a rounded shaft and a stroked head under one vertical gradient).
 * Drawn 4x larger with anti-aliasing and scaled down in halving steps, so the edges are smooth at
 * 512 px. Keep the two in step when the SVG changes.
 *
 * <pre>java scripts/RenderIcon.java branding/torrenta.png</pre>
 */
public final class RenderIcon {

    private static final int SIZE = 512;
    private static final int SUPERSAMPLE = 4;

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("usage: java scripts/RenderIcon.java <out.png>");
            System.exit(2);
        }
        System.setProperty("java.awt.headless", "true");
        BufferedImage big = draw(SIZE * SUPERSAMPLE);
        BufferedImage out = shrink(big, SIZE);
        File file = new File(args[0]);
        ImageIO.write(out, "png", file);
        System.out.println("wrote " + file);
    }

    /** The icon at {@code size} pixels, in the SVG's 512-unit coordinates scaled. */
    static BufferedImage draw(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.scale(size / 512.0, size / 512.0);

        // <rect x="16" y="16" width="480" height="480" rx="108" fill="#1B1E2A"/>; rx is a radius,
        // Java2D's arc a diameter.
        g.setColor(new Color(0x1B1E2A));
        g.fill(new RoundRectangle2D.Double(16, 16, 480, 480, 216, 216));

        // The tray: open at the top, where the arrow lands.
        Path2D tray = new Path2D.Double();
        tray.moveTo(146, 302);
        tray.lineTo(146, 348);
        tray.quadTo(146, 374, 172, 374);
        tray.lineTo(340, 374);
        tray.quadTo(366, 374, 366, 348);
        tray.lineTo(366, 302);
        g.setColor(new Color(0x9AA2D4));
        g.setStroke(new BasicStroke(34, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(tray);

        // The arrow: shaft and head share one gradient, y 128 to 318, so the colour runs on.
        g.setPaint(new GradientPaint(256, 128, new Color(0x5EEAD4), 256, 318, new Color(0x22B8A6)));
        g.fill(new RoundRectangle2D.Double(232, 128, 48, 150, 28, 28));
        Path2D head = new Path2D.Double();
        head.moveTo(186, 232);
        head.lineTo(256, 304);
        head.lineTo(326, 232);
        g.setStroke(new BasicStroke(46, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(head);
        g.dispose();
        return image;
    }

    /** Halves {@code image} with bilinear filtering until it is {@code size}: each step averages four pixels. */
    static BufferedImage shrink(BufferedImage image, int size) {
        BufferedImage current = image;
        while (current.getWidth() > size) {
            int next = Math.max(size, current.getWidth() / 2);
            BufferedImage smaller = new BufferedImage(next, next, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = smaller.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(current, 0, 0, next, next, null);
            g.dispose();
            current = smaller;
        }
        return current;
    }
}
