package net.h2020.minestom;

import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;

import java.util.List;

/**
 * {@code /lattice} - the first server command on the Minestom side.
 *
 * <p>It reports what the port currently knows: the maps it read off disk and the forge rule each one resolves to.
 * That is deliberately narrow. The command is not a stand-in for the Bukkit one, which also creates and starts
 * games; it exists so a running server can be asked a question and answer with real data, which is what makes the
 * port testable before any gameplay is wired.
 */
public final class LatticeCommand extends Command {

    public LatticeCommand(final MapCatalog catalog) {
        super("lattice");

        setDefaultExecutor((sender, context) -> sender.sendMessage(
                "Lattice (Minestom). " + catalog.size() + " maps loaded. "
                        + "Try /lattice maps <family> or /lattice genspeed <family>."));

        // /lattice maps <family> - the arenas of one family, the same set the Bukkit selector shows
        addSyntax((sender, context) -> {
            String family = context.get("family");
            List<MapInfo> maps = catalog.arenas(family.toUpperCase(java.util.Locale.ROOT));
            if (maps.isEmpty()) {
                sender.sendMessage("No maps for family " + family + ".");
                return;
            }
            StringBuilder sb = new StringBuilder("Arenas for " + family + ": " + maps.size());
            int shown = 0;
            for (MapInfo m : maps) {
                if (shown++ >= 10) { sb.append(", ..."); break; }
                sb.append(shown == 1 ? " " : ", ").append(m.name());
            }
            sender.sendMessage(sb.toString());
        }, ArgumentType.Literal("maps"), ArgumentType.Word("family"));

        // /lattice genspeed <family> - how many maps resolve to each category, and the rule they get
        addSyntax((sender, context) -> {
            String family = context.get("family");
            int fast = 0, medium = 0, slow = 0, unset = 0;
            for (MapInfo m : catalog.arenas(family.toUpperCase(java.util.Locale.ROOT))) {
                GeneratorSpeed s = GeneratorSpeed.parse(m.generatorSpeed());
                if (s == null) unset++;
                else switch (s) { case FAST -> fast++; case MEDIUM -> medium++; case SLOW -> slow++; }
            }
            sender.sendMessage("Generator speed (" + family + "): " + fast + " fast, " + medium + " medium, "
                    + slow + " slow, " + unset + " unset.  Rule: fast " + GeneratorSpeed.FAST.ironPerDrop
                    + " iron per " + GeneratorSpeed.FAST.ironTicksSmall + "t, medium "
                    + GeneratorSpeed.MEDIUM.ironPerDrop + " per " + GeneratorSpeed.MEDIUM.ironTicksSmall
                    + "t, slow " + GeneratorSpeed.SLOW.ironPerDrop + " per " + GeneratorSpeed.SLOW.ironTicksSmall + "t.");
        }, ArgumentType.Literal("genspeed"), ArgumentType.Word("family"));
    }
}
