package net.h2020.minestom.ai.compat.potion;

public class PotionEffect {
    private final PotionEffectType type;
    private final int duration;
    private final int amplifier;
    private final boolean ambient;

    public PotionEffect(PotionEffectType type, int duration, int amplifier) { this(type, duration, amplifier, false); }
    public PotionEffect(PotionEffectType type, int duration, int amplifier, boolean ambient) {
        this.type = type; this.duration = duration; this.amplifier = amplifier; this.ambient = ambient;
    }
    public PotionEffectType getType() { return type; }
    public int getDuration() { return duration; }
    public int getAmplifier() { return amplifier; }
    public boolean isAmbient() { return ambient; }
}
