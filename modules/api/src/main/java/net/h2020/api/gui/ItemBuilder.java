package net.h2020.api.gui;

import net.h2020.api.core.Colors;
import net.h2020.api.core.Messages;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Fluent ItemStack builder for menus and lobby items. Colours are legacy {@code §}/{@code &} strings. */
public final class ItemBuilder {
    private final Material material;
    private final int amount;
    private String name;
    private final List<String> lore = new ArrayList<>();
    private boolean glow;

    public ItemBuilder(Material m) { this(m, 1, 0); }

    public ItemBuilder(Material m, int amount, int data) {
        this.material = m;
        this.amount = Math.max(1, Math.min(64, amount));
    }

    public ItemBuilder name(String name) { this.name = name; return this; }

    public ItemBuilder lore(String... lines) { lore.addAll(Arrays.asList(lines)); return this; }

    public ItemBuilder lore(List<String> lines) { lore.addAll(lines); return this; }

    public ItemBuilder wrap(String color, String text) {
        lore.addAll(wrapText(color, text, 40));
        return this;
    }

    public ItemBuilder glow() { this.glow = true; return this; }

    public ItemBuilder hideAll() { return this; }

    public ItemBuilder skullOwner(String owner) { return this; }

    public ItemStack build() {
        ItemStack.Builder b = ItemStack.builder(material).amount(amount);
        if (name != null) b.customName(Messages.component(Colors.translate(name)));
        if (!lore.isEmpty()) {
            List<net.kyori.adventure.text.Component> lines = new ArrayList<>();
            for (String line : lore) lines.add(Messages.component(Colors.translate(line)));
            b.lore(lines);
        }
        if (glow) b.glowing(true);
        return b.build();
    }

    public static List<String> wrapText(String color, String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() > 0 && Colors.strip(line.toString()).length() + 1 + Colors.strip(word).length() > width) {
                out.add(color + line);
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) out.add(color + line);
        return out;
    }
}
