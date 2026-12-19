package net.h2020.minestom.ai.api.bot;

import java.util.UUID;

public final class BotProfile {
    public final String name;
    public final UUID uuid;
    public final int pingMs;
    public final BotSkill skill;

    public BotProfile(String name, UUID uuid, int pingMs, BotSkill skill) {
        this.name = name; this.uuid = uuid; this.pingMs = pingMs; this.skill = skill;
    }
}
