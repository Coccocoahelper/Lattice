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

    public enum BridgeStyle { SHIFT, SPEED, NINJA, NINJA2, BREEZILY, NOOB }
}
