package net.h2020.replay;

import net.h2020.api.core.LegacyIds;
import net.h2020.minestom.Bot;
import net.h2020.minestom.LatticeContext;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Headless selftest for the replay port: legacy ids, JSONL parsing, menu description and a real playback tick. */
public final class ReplaySelfTest {
    private ReplaySelfTest() {}

    public static void run() {
        File oldDir = Recorder.dir();
        File tmp = new File("build/selftest-replay");
        try {
            if (!tmp.isDirectory()) tmp.mkdirs();
            Recorder.setDir(tmp);

            Block wool = Block.fromKey("minecraft:red_wool");
            int[] bp = LegacyIds.blockPacked(wool);
            Block woolBack = LegacyIds.blockFromLegacy(bp[0], bp[1]);
            int swordPacked = LegacyIds.packed(ItemStack.of(Material.DIAMOND_SWORD));
            ItemStack sword = LegacyIds.itemFromPacked(swordPacked, 0);
            System.out.println("[selftest] replay legacy ids: red_wool=" + bp[0] + ":" + bp[1] + " back="
                    + woolBack.name() + " diamond_sword=" + swordPacked + " back=" + sword.material().name());

            String jsonl = "{\"h\":1,\"g\":\"selftest\",\"map\":\"Bridging\",\"type\":\"practice_bridge\",\"npcs\":[]}\n"
                    + "{\"t\":0,\"p\":[[\"ReplayTester\",\"-\",0.5,66.0,0.5,0,0,20,0,0,0,0,0,0,0]]}\n"
                    + "{\"t\":0,\"c\":[\"ReplayTester\",\"hello replay\",\"chat\"]}\n"
                    + "{\"t\":0,\"b\":[2,68,2,35,14,0,\"ReplayTester\"]}\n"
                    + "{\"t\":5000,\"p\":[[\"ReplayTester\",\"-\",0.5,66.0,0.5,0,0,20,0,-1,-1,-1,-1,-1,0]]}\n"
                    + "{\"end\":1}\n";
            File f = new File(tmp, "selftest.jsonl");
            Files.write(f.toPath(), jsonl.getBytes(StandardCharsets.UTF_8));

            List<String> report = ReplayViewer.verifyReport("selftest");
            System.out.println("[selftest] replay verify: " + report.get(0));
            List<String> desc = ReplayMenu.describe(null, 0, "practice", false);
            System.out.println("[selftest] replay menu: " + desc.get(0)
                    + (desc.size() > 1 ? " first=" + desc.get(1) : ""));
            List<String> chatDump = ReplayChat.lines("selftest");
            System.out.println("[selftest] replay chat: " + chatDump.size() + " line(s)"
                    + (chatDump.isEmpty() ? "" : " first=" + chatDump.get(0)));

            LatticeContext ctx = ReplayModule.context();
            if (ctx != null && ctx.lobby() != null) {
                Bot viewerBot = new Bot("ReplayViewerTest");
                viewerBot.spawn(ctx.lobby(), new Pos(0.5, 100, 0.5));
                Player viewer = viewerBot.entity();
                ReplayViewer.startFromMenu(viewer, "selftest");
                boolean started = ReplayViewer.running(viewer.getUuid());
                Instance world = ReplayViewer.sessionWorld(viewer.getUuid());
                if (world instanceof InstanceContainer ic) {
                    try { ic.loadChunk(0, 0).join(); } catch (Throwable ignored) { }
                }
                if (world != null) world.setBlock(2, 68, 2, Block.AIR);
                try { Thread.sleep(90); } catch (InterruptedException ignored) { }
                ReplayViewer.tickForTest();
                Block appliedBlock = world == null ? null : world.getBlock(2, 68, 2);
                System.out.println("[selftest] replay playback: started=" + started + " "
                        + ReplayViewer.sessionInfo(viewer.getUuid()) + " block="
                        + (appliedBlock == null ? "null" : appliedBlock.name())
                        + " blocksApplied=" + ReplayViewer.sessionBlocksApplied(viewer.getUuid()));
                ReplayViewer.stopViewer(viewer);
                System.out.println("[selftest] replay stop: running=" + ReplayViewer.running(viewer.getUuid())
                        + " revertedClean=" + ReplayViewer.lastStopClean() + " (expect true)");
                viewerBot.remove();
            } else {
                System.out.println("[selftest] replay playback: skipped (no lobby context)");
            }
        } catch (Throwable t) {
            System.out.println("[selftest] replay FAILED: " + t);
            t.printStackTrace(System.out);
        } finally {
            Recorder.setDir(oldDir);
        }
    }
}
