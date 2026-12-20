import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Erzeugt das App-Icon (Ordner im 2HARD4YOU-Stil) in allen Android-Dichten. */
public class Icon {
    static BufferedImage draw(int sz) {
        int S = sz * 4;
        BufferedImage im = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setClip(new RoundRectangle2D.Double(0, 0, S, S, S * 0.44, S * 0.44));
        g.setColor(new Color(10, 10, 18)); g.fillRect(0, 0, S, S);
        g.setColor(new Color(20, 20, 32));
        int step = Math.max(4, S / 40), lw = Math.max(1, S / 160);
        for (int y = 0; y < S; y += step) g.fillRect(0, y, S, lw);
        // Ordner
        double x = S * 0.2, y = S * 0.27, w = S * 0.6, h = S * 0.48, r = S * 0.06;
        Path2D tab = new Path2D.Double();
        tab.moveTo(x, y + r); tab.quadTo(x, y, x + r, y); tab.lineTo(x + w * 0.36, y);
        tab.lineTo(x + w * 0.46, y + h * 0.14); tab.lineTo(x + w * 0.5, y + h * 0.2); tab.lineTo(x, y + h * 0.2); tab.closePath();
        g.setColor(new Color(200, 30, 170)); g.fill(tab);
        g.setPaint(new GradientPaint((float) x, (float) y, new Color(255, 43, 214), (float) (x + w), (float) (y + h), new Color(170, 40, 255)));
        g.fill(new RoundRectangle2D.Double(x, y + h * 0.14, w, h * 0.86, r * 2, r * 2));
        // Laufwerks-Balken
        g.setColor(new Color(10, 10, 18, 140));
        g.fill(new RoundRectangle2D.Double(x + w * 0.14, y + h * 0.62, w * 0.72, h * 0.12, h * 0.12, h * 0.12));
        g.setColor(new Color(0, 240, 255));
        g.fill(new RoundRectangle2D.Double(x + w * 0.14, y + h * 0.62, w * 0.46, h * 0.12, h * 0.12, h * 0.12));
        // HUD-Ecken
        g.setColor(new Color(0, 240, 255));
        g.setStroke(new BasicStroke(Math.max(2, S / 40f), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        double o = S * 0.09, L = S * 0.14;
        g.draw(new Line2D.Double(o, o, o + L, o)); g.draw(new Line2D.Double(o, o, o, o + L));
        g.draw(new Line2D.Double(S - o, S - o, S - o - L, S - o)); g.draw(new Line2D.Double(S - o, S - o, S - o, S - o - L));
        g.dispose();
        BufferedImage out = new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = out.createGraphics();
        g2.drawImage(im.getScaledInstance(sz, sz, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g2.dispose();
        return out;
    }
    public static void main(String[] a) throws Exception {
        String[] n = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"}; int[] s = {48, 72, 96, 144, 192};
        for (int i = 0; i < n.length; i++) {
            File d = new File("res/mipmap-" + n[i]); d.mkdirs();
            ImageIO.write(draw(s[i]), "png", new File(d, "ic_launcher.png"));
        }
        ImageIO.write(draw(512), "png", new File("tools/icon-512.png"));
    }
}
