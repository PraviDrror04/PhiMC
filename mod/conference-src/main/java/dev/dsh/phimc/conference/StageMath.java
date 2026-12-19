package dev.dsh.phimc.conference;

/** Shared headless geometry / sound calculations. */
public final class StageMath {
    private StageMath() {}
    public static final int MAX_WIDTH = 16, MAX_HEIGHT = 9;
    public static final double RANGE = 64.0;
    public static boolean channel(String s) {
        return s != null && s.matches("[a-z0-9_-]{1,24}");
    }
    public static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
    /** Physical screen tile relative to cropped/letterboxed video canvas. */
    public record UV(float u0, float v0, float u1, float v1) {}
    public static UV uv(int x, int y, int width, int height) {
        if (width < 1 || height < 1 || width > MAX_WIDTH || height > MAX_HEIGHT
                || x < 0 || y < 0 || x >= width || y >= height) throw new IllegalArgumentException("tile");
        return new UV((float)x/width, (float)y/height, (float)(x+1)/width, (float)(y+1)/height);
    }
    /** Inverse square with smooth cutoff, directional loss behind speaker and wall dampening.
     * Pan is projection onto listener's right vector; equal-power stereo. */
    public record Stereo(double left, double right) {}
    public static Stereo speaker(double dx, double dy, double dz, double rightX, double rightZ,
                                 double gain, double facingCos, boolean blocked) {
        double distance = Math.sqrt(dx*dx+dy*dy+dz*dz);
        if (!Double.isFinite(distance) || distance >= RANGE) return new Stereo(0,0);
        double falloff = 1.0/(1 + distance*distance/36);
        double cutoff = 1 - Math.pow(distance/RANGE, 4);
        double direction = 0.35 + 0.65 * Math.max(0, facingCos);
        double amplitude = clamp(gain, 0, 2) * falloff * cutoff * direction * (blocked ? 0.30 : 1);
        double horizontal = Math.hypot(dx,dz);
        double pan = horizontal < 0.01 ? 0 : clamp((dx*rightX + dz*rightZ)/horizontal,-1,1);
        return new Stereo(amplitude*Math.sqrt((1-pan)*0.5), amplitude*Math.sqrt((1+pan)*0.5));
    }
}
