package net.h2020.minestom.ai.api.bot;

/** Personality knobs, all 0..1 unless noted. */
public final class BotSkill {
    public final double overall;
    public final double aim;
    public final int reactionMs;
    public final double cps;
    public final float sensitivity;
    public final BridgeStyle bridgeStyle;
    public final double aggression;
    public final double awareness;
    public final double chattiness;

    public BotSkill(double overall, double aim, int reactionMs, double cps, float sensitivity, BridgeStyle bridgeStyle,
                    double aggression, double awareness, double chattiness) {
        this.overall = overall; this.aim = aim; this.reactionMs = reactionMs; this.cps = cps; this.sensitivity = sensitivity;
        this.bridgeStyle = bridgeStyle; this.aggression = aggression; this.awareness = awareness; this.chattiness = chattiness;
    }

    public static BotSkill average() {
        return new BotSkill(0.55, 0.55, 240, 8.5, 0.6f, BridgeStyle.SHIFT, 0.55, 0.6, 0.3);
    }

    /**
     * Roll a personality around {@code center} (0..1), or the 2020 public-lobby mix when center is negative,
     * mirroring the Bukkit ProfileFactory rollSkill.
     */
    public static BotSkill roll(double center, java.util.Random rnd) {
        java.util.Random r = rnd == null ? new java.util.Random() : rnd;
        double overall;
        if (center >= 0) {
            overall = center + r.nextGaussian() * 0.13;
            if (r.nextDouble() < 0.08) overall += 0.12 + r.nextDouble() * 0.1;
        } else {
            double roll = r.nextDouble();
            if (roll < 0.06) overall = 0.85 + r.nextGaussian() * 0.06;
            else if (roll < 0.18) overall = 0.18 + r.nextGaussian() * 0.07;
            else overall = 0.50 + r.nextGaussian() * 0.13;
        }
        overall = clamp(overall, 0.03, 0.98);
        boolean sweat = overall > 0.82;
        double aim = clamp(overall + r.nextGaussian() * 0.10, 0.02, 0.99);
        int reaction = (int) Math.round(clamp(330.0 - 150.0 * overall + r.nextGaussian() * 28.0, 150.0, 450.0));
        double cps = clamp(5.5 + 6.0 * overall + r.nextGaussian() * 1.1, 3.5, 14.0);
        if (sweat && r.nextDouble() < 0.4) cps = Math.min(16.5, cps + 2.5 + r.nextDouble() * 3.0);
        float sens = (float) clamp(0.42 - 0.08 * overall + r.nextGaussian() * 0.13, 0.08, 0.95);
        BridgeStyle style;
        double s = r.nextDouble();
        if (overall < 0.22) style = s < 0.8 ? BridgeStyle.NOOB : BridgeStyle.SHIFT;
        else if (overall < 0.55) style = s < 0.85 ? BridgeStyle.SHIFT : BridgeStyle.SPEED;
        else if (overall < 0.75) style = s < 0.35 ? BridgeStyle.SHIFT : (s < 0.8 ? BridgeStyle.SPEED : BridgeStyle.NINJA);
        else style = s < 0.3 ? BridgeStyle.SPEED : (s < 0.65 ? BridgeStyle.NINJA : BridgeStyle.BREEZILY);
        double aggression = clamp(0.45 + 0.25 * overall + r.nextGaussian() * 0.2, 0.0, 1.0);
        double awareness = clamp(0.25 + 0.6 * overall + r.nextGaussian() * 0.1, 0.0, 1.0);
        double chattiness = clamp(Math.pow(r.nextDouble(), 1.6) * 0.9 + 0.05, 0.0, 1.0);
        return new BotSkill(overall, aim, reaction, cps, sens, style, aggression, awareness, chattiness);
    }

    private static double clamp(double v, double a, double b) { return v < a ? a : Math.min(v, b); }

    public enum BridgeStyle { SHIFT, SPEED, NINJA, NINJA2, BREEZILY, NOOB }
}
