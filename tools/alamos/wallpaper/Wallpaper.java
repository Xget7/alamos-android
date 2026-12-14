import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Draw two soft paper folds over the light home and lock screen. */
public final class Wallpaper {
    public static void main(String[] args) throws Exception {
        int width = Integer.parseInt(args[0]);
        int height = Integer.parseInt(args[1]);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(width / 1080.0, height / 2400.0);
        g.setColor(new Color(0xFAFAF9));
        g.fillRect(0, 0, 1080, 2400);
        for (int offset : new int[]{0, 360}) {
            Path2D fold = new Path2D.Float();
            fold.moveTo(0, 1550 + offset);
            fold.curveTo(380, 1470 + offset, 740, 1030 + offset, 1080, 650 + offset);
            fold.lineTo(1080, 2400);
            fold.lineTo(0, 2400);
            fold.closePath();
            g.setPaint(new GradientPaint(0, 900 + offset, new Color(0xE9E9E7),
                    830, 1900 + offset, new Color(0xF7F7F6)));
            g.fill(fold);
        }
        g.dispose();
        ImageIO.write(image, "png", new File(args[2]));
    }
}
