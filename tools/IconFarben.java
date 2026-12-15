import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Färbt Icon/Banner um: weißes Motiv bleibt, Hintergrund wird der App-Hintergrund (dunkel mit Farbflächen). */
public class IconFarben {
    static double[] fit(BufferedImage im, int ch) {
        int w = im.getWidth(), h = im.getHeight();
        double[][] A = new double[6][6]; double[] b = new double[6];
        for (int y = 0; y < h; y += 1) for (int x = 0; x < w; x += 1) {
            int p = im.getRGB(x, y);
            if ((p >>> 24) < 255) continue;
            int g = (p >> 8) & 255;
            if (g > 120) continue; // Motiv oder Kante
            double u = x / (double) w, v = y / (double) h;
            double[] f = {1, u, v, u * u, v * v, u * v};
            double val = (p >> ch) & 255;
            for (int i = 0; i < 6; i++) { b[i] += f[i] * val; for (int j = 0; j < 6; j++) A[i][j] += f[i] * f[j]; }
        }
        // Gauss
        for (int i = 0; i < 6; i++) {
            int m = i; for (int r = i + 1; r < 6; r++) if (Math.abs(A[r][i]) > Math.abs(A[m][i])) m = r;
            double[] t = A[i]; A[i] = A[m]; A[m] = t; double tb = b[i]; b[i] = b[m]; b[m] = tb;
            for (int r = 0; r < 6; r++) if (r != i) { double k = A[r][i] / A[i][i]; for (int c = i; c < 6; c++) A[r][c] -= k * A[i][c]; b[r] -= k * b[i]; }
        }
        double[] c = new double[6]; for (int i = 0; i < 6; i++) c[i] = b[i] / A[i][i]; return c;
    }
    static double eval(double[] c, double u, double v) { return c[0] + c[1]*u + c[2]*v + c[3]*u*u + c[4]*v*v + c[5]*u*v; }

    static double[] bg(double px, double py, int w, int h) {
        double[] col = {0x0A, 0x0B, 0x0E};
        double r = Math.max(w, h);
        // Farben an den Rand gerückt (Mitte bleibt dunkel), kräftiger gesättigt
        // Weicher (mehr Blur): größere Flächen mit sanftem Gauß-Abfall, Mitten weiter außerhalb
        double[][] glows = { {0x1F,0x4F,0xFF, -.10,-.12,.62}, {0x8C,0x2B,0xFF, 1.12,.30,.58}, {0xFF,0x5A,0x1F, .40,1.20,.60}, {0x00,0xB8,0xAE, 1.10,1.12,.46} };
        double a0 = 0.85;
        for (double[] g : glows) {
            double d = Math.hypot(px - w * g[3], py - h * g[4]) / (r * g[5]);
            double a = a0 * Math.exp(-3.2 * d * d);
            for (int i = 0; i < 3; i++) col[i] = col[i] * (1 - a) + g[i] * a;
        }
        return col;
    }

    public static void main(String[] args) throws Exception {
        BufferedImage im = ImageIO.read(new File(args[0]));
        int w = im.getWidth(), h = im.getHeight();
        double[] cg = fit(im, 8);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = im.getRGB(x, y);
            int oa = p >>> 24;
            if (oa == 0) { out.setRGB(x, y, 0); continue; }
            double g = (p >> 8) & 255;
            double bgG = eval(cg, x / (double) w, y / (double) h);
            double a = Math.max(0, Math.min(1, (g - bgG) / (255 - bgG)));
            double[] nb = bg(x + .5, y + .5, w, h);
            int rr = (int) Math.round(255 * a + nb[0] * (1 - a));
            int gg = (int) Math.round(255 * a + nb[1] * (1 - a));
            int bb = (int) Math.round(255 * a + nb[2] * (1 - a));
            out.setRGB(x, y, (oa << 24) | (rr << 16) | (gg << 8) | bb);
        }
        ImageIO.write(out, "png", new File(args[1]));
    }
}
