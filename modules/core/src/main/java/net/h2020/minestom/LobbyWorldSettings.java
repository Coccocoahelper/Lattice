package net.h2020.minestom;

import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.gamerule.GameRule;
import net.minestom.server.instance.gamerule.GameRuleKeys;
import net.minestom.server.network.packet.server.play.GameRuleValuesPacket;
import net.minestom.server.registry.RegistryKey;

import java.util.LinkedHashMap;
import java.util.Map;

/** Lobby world settings: always day, no weather, no mobs/fire, PVP off, keep inventory (LobbyManager). */
@SuppressWarnings({"unchecked", "rawtypes"})
public final class LobbyWorldSettings {

    private static final Map<RegistryKey<GameRule<?>>, String> RULES = new LinkedHashMap<RegistryKey<GameRule<?>>, String>();

    static {
        RULES.put((RegistryKey) GameRuleKeys.ADVANCE_TIME, "false");
        RULES.put((RegistryKey) GameRuleKeys.ADVANCE_WEATHER, "false");
        RULES.put((RegistryKey) GameRuleKeys.SPAWN_MOBS, "false");
        RULES.put((RegistryKey) GameRuleKeys.SPAWN_MONSTERS, "false");
        RULES.put((RegistryKey) GameRuleKeys.FIRE_DAMAGE, "false");
        RULES.put((RegistryKey) GameRuleKeys.PVP, "false");
        RULES.put((RegistryKey) GameRuleKeys.KEEP_INVENTORY, "false");
    }

    private LobbyWorldSettings() { }

    public static void apply(Instance instance) {
        if (instance == null) return;
        try {
            instance.setTime(6000);
            instance.setWeather(net.minestom.server.instance.Weather.CLEAR);
        } catch (Throwable ignored) { }
        if (instance.getPlayers() != null) {
            GameRuleValuesPacket packet = new GameRuleValuesPacket(RULES);
            for (Player p : instance.getPlayers()) {
                try { p.sendPacket(packet); } catch (Throwable ignored) { }
            }
        }
    }

    public static void applyAll() {
        apply(Lobby.instance());
        for (String family : Lobby.GAME_FAMILIES) apply(Lobby.instanceFor(family));
    }

    public static Map<RegistryKey<GameRule<?>>, String> rules() { return new LinkedHashMap<>(RULES); }
}
