package net.h2020.api.bot;

import net.h2020.api.core.Rank;

import java.util.UUID;

/** Identity + personality of a bot. Immutable once spawned. */
public final class BotProfile {
    public final String name;
    public final UUID uuid;
    public final String skinValue, skinSignature;
    public final Rank rank;
    public final String plusColor;
    public final int networkLevel;
    public final int pingMs;
    public final BotSkill skill;
    public final CheatProfile cheat;

    public BotProfile(String name, UUID uuid, String skinValue, String skinSignature, Rank rank, String plusColor,
                      int networkLevel, int pingMs, BotSkill skill, CheatProfile cheat) {
        this.name = name; this.uuid = uuid; this.skinValue = skinValue; this.skinSignature = skinSignature;
        this.rank = rank; this.plusColor = plusColor; this.networkLevel = networkLevel; this.pingMs = pingMs;
        this.skill = skill; this.cheat = cheat;
    }
}
