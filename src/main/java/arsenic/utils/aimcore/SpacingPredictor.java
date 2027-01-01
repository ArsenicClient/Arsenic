package arsenic.utils.aimcore;

/** Estimates how far apart two players will be by the time an action taken now reaches the server. */
public final class SpacingPredictor {

    /** What a player keeps of their horizontal speed each tick without input: in the air, and on normal ground. */
    private static final double AIR_DRAG = 0.91, GROUND_DRAG = 0.91 * 0.6;
    /** A guess further ahead than this is worth little. */
    public static final int MAX_TICKS = 8;

    private SpacingPredictor() {}

    /**
     * Horizontal distance from the eyes to the target's hitbox in {@code ticks} ticks. We hold our course; the target
     * slides on with its present speed, which drag wears down (a player who was just hit is mostly coasting).
     *
     * @param dx,dz         from us to the target's centre
     * @param halfWidth     half the hitbox width, with its border
     */
    public static double distance(double dx, double dz, double selfVX, double selfVZ, double targetVX, double targetVZ,
                                  boolean targetOnGround, double halfWidth, int ticks) {
        int n = Math.max(0, Math.min(MAX_TICKS, ticks));
        double drag = targetOnGround ? GROUND_DRAG : AIR_DRAG, slide = 0, left = 1;
        for (int i = 0; i < n; i++) {
            left *= drag;
            slide += left;
        }
        double x = Math.max(0, Math.abs(dx + targetVX * slide - selfVX * n) - halfWidth);
        double z = Math.max(0, Math.abs(dz + targetVZ * slide - selfVZ * n) - halfWidth);
        return Math.sqrt(x * x + z * z);
    }
}
