package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.component.DataComponents;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.PotionContents;
import net.minestom.server.listener.PlayerActionListener;
import net.minestom.server.listener.UseItemListener;
import net.minestom.server.network.packet.client.play.ClientPlayerActionPacket;
import net.minestom.server.network.packet.client.play.ClientUseItemPacket;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.potion.PotionType;

import java.nio.file.Path;
import java.util.UUID;

/**
 * Eats and drinks as a client's packets do, once to the end and once let go at once, and does the same with a bot:
 * {@code -Dlattice.eattest=true -Dlattice.manualticks=true}. Nothing may work before it is eaten up, and one is used up.
 */
final class EatTest {

    private EatTest() { }

    static boolean run(MapCatalog catalog) {
        if (!Boolean.getBoolean("lattice.eattest")) return false;
        int bad = 0;
        for (Material m : new Material[]{Material.GOLDEN_APPLE, Material.BREAD, Material.COOKED_BEEF, Material.POTION}) {
            ItemStack stack = m == Material.POTION
                    ? ItemStack.of(m, 2).with(DataComponents.POTION_CONTENTS, new PotionContents(PotionType.STRONG_SWIFTNESS)) : ItemStack.of(m, 2);
            for (String who : new String[]{"client", "client lets go", "bot"}) bad += eat(catalog, stack, who) ? 0 : 1;
        }
        // the potions of the Bed Wars shop and of SkyWars carry their own effects
        for (ItemStack stack : new ItemStack[]{SkywarsPotions.potion(PotionType.SWIFTNESS, 2, false).withAmount(2),
                Shop.deliver(ShopItem.JUMP_POTION, "red", 0).withAmount(2), Shop.deliver(ShopItem.INVISIBILITY_POTION, "red", 0).withAmount(2)})
            bad += eat(catalog, stack, "client") ? 0 : 1;
        bad += eat(catalog, SkywarsPotions.potion(PotionType.SWIFTNESS, 2, true).withAmount(2), "splash") ? 0 : 1;
        System.out.println("[eat] " + (bad == 0 ? "PASSED" : "FAILED: " + bad));
        return true;
    }

    private static boolean eat(MapCatalog catalog, ItemStack stack, String who) {
        Arena arena = new Arena(catalog.resolve("skywars/Aegis"), MinecraftServer.getInstanceManager().createInstanceContainer(),
                Path.of(System.getProperty("lattice.slime", "slime_worlds")));
        SkywarsGame game = new SkywarsGame(arena);
        for (int x = -3; x <= 9; x++) for (int z = -3; z <= 3; z++) arena.instance().setBlock(x, 199, z, Block.STONE);
        Bot bot = who.equals("bot") ? new Bot("EatBot" + stack.material().id()) : null;
        Player p, other = new Player(new FakeConnection(), new GameProfile(UUID.randomUUID(), "Other"));
        MinecraftServerPlayers.trackBot(other);
        other.setInstance(arena.instance(), new Pos(0, 200, 0)).join();
        if (bot != null) { bot.spawn(arena.instance(), new Pos(0, 200, 0)); p = (Player) bot.entity(); }
        else {
            p = new Player(new FakeConnection(), new GameProfile(UUID.randomUUID(), "Eater"));
            MinecraftServerPlayers.trackBot(p);
            p.setInstance(arena.instance(), new Pos(0, 200, 0)).join();
        }
        game.addPlayer(p);
        game.addPlayer(other);
        for (int i = 0; i < 40; i++) BotGameTrace.step();
        game.forceStart();
        for (int i = 0; i < 5; i++) BotGameTrace.step();
        p.setGameMode(GameMode.SURVIVAL);
        p.teleport(new Pos(0.5, 200, 0.5, 0, who.equals("splash") ? 90 : 0)).join();
        for (int i = 0; i < 10; i++) BotGameTrace.step();
        p.getInventory().clear();
        p.setHeldItemSlot((byte) 0);
        p.getInventory().setItemStack(0, stack);
        p.clearEffects();
        p.setFood(10);
        p.setFoodSaturation(0);
        net.h2020.minestom.ai.MinestomController keys = null;
        if (bot != null) { keys = new net.h2020.minestom.ai.MinestomController(bot); keys.setRightHeld(true); keys.tickBody(); }
        else UseItemListener.useItemListener(new ClientUseItemPacket(PlayerHand.MAIN, 0, 0, who.equals("splash") ? 90 : 0), p);
        if (who.equals("splash")) return splash(game, p);
        BotGameTrace.step();
        String start = state(p);
        boolean early = p.getActiveEffects().size() > 0 || p.getFood() > 10 || p.getInventory().getItemStack(0).amount() < 2;
        if (who.equals("client lets go")) PlayerActionListener.playerActionListener(
                new ClientPlayerActionPacket(ClientPlayerActionPacket.Status.UPDATE_ITEM_STATE, BlockVec.ZERO, BlockFace.BOTTOM, 1), p);
        int done = -1;
        for (int i = 1; i <= 45; i++) {
            if (keys != null) { keys.setRightHeld(done < 0); keys.tickBody(); }
            BotGameTrace.step();
            if (done < 0 && p.getInventory().getItemStack(0).amount() < 2) done = i;
        }
        boolean worked = p.getActiveEffects().size() > 0 || p.getFood() > 10;
        boolean want = !who.equals("client lets go");
        boolean ok = !early && worked == want && (want ? done >= 30 && done <= 34 && p.getInventory().getItemStack(0).amount() == 1 : done < 0);
        System.out.println("[eat] " + stack.material().key().value() + " | " + who + " | after one tick: " + start + " | after 46: " + state(p)
                + " | used up at tick " + done + " | " + (ok ? "right" : "WRONG"));
        if (bot != null) BotRegistry.remove(bot);
        game.stop();
        return ok;
    }

    /** Thrown at the own feet: it works where it breaks, once. */
    private static boolean splash(SkywarsGame game, Player p) {
        boolean early = !p.getActiveEffects().isEmpty();
        for (int i = 0; i < 40; i++) BotGameTrace.step();
        boolean ok = !early && !p.getActiveEffects().isEmpty() && p.getInventory().getItemStack(0).amount() == 1;
        System.out.println("[eat] splash potion | client | after 40 ticks: " + state(p) + " | " + (ok ? "right" : "WRONG"));
        game.stop();
        return ok;
    }

    private static String state(Player p) {
        StringBuilder s = new StringBuilder("food " + p.getFood() + ", " + p.getInventory().getItemStack(0).amount() + " left");
        p.getActiveEffects().forEach(e -> s.append(", ").append(e.potion().effect().key().value()).append(' ').append(e.potion().amplifier() + 1));
        return s.toString();
    }
}
