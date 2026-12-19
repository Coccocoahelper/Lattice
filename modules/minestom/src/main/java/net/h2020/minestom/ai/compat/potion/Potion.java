package net.h2020.minestom.ai.compat.potion;

import net.h2020.minestom.ai.compat.inventory.ItemStack;

/** 1.8 potion durability decoding, enough for the bot's potion predicates. */
public final class Potion {
    private final PotionType type;
    private final boolean splash;

    private Potion(PotionType type, boolean splash) { this.type = type; this.splash = splash; }

    public PotionType getType() { return type; }
    public boolean isSplash() { return splash; }

    public static Potion fromItemStack(ItemStack i) {
        if (i == null) return null;
        int d = i.getDurability() & 0x3FFF;
        boolean splash = (i.getDurability() & 16384) != 0;
        PotionType t;
        switch (d) {
            case 1: case 8193: t = PotionType.REGEN; break;
            case 2: case 8194: t = PotionType.SPEED; break;
            case 3: case 8195: t = PotionType.FIRE_RESISTANCE; break;
            case 4: case 8196: t = PotionType.POISON; break;
            case 5: case 8197: t = PotionType.INSTANT_HEAL; break;
            case 6: case 8198: t = PotionType.INSTANT_DAMAGE; break;
            case 8: case 8200: t = PotionType.WEAKNESS; break;
            case 9: case 8201: t = PotionType.STRENGTH; break;
            case 10: case 8202: t = PotionType.SLOWNESS; break;
            case 11: case 8203: t = PotionType.JUMP; break;
            case 14: case 8206: t = PotionType.INVISIBILITY; break;
            case 16: case 8208: t = PotionType.NIGHT_VISION; break;
            case 17: case 8209: t = PotionType.REGEN_2; break;
            case 18: case 8210: t = PotionType.SPEED_2; break;
            case 21: case 8213: t = PotionType.INSTANT_HEAL_2; break;
            case 0: default: t = PotionType.WATER; break;
        }
        return new Potion(t, splash);
    }
}
