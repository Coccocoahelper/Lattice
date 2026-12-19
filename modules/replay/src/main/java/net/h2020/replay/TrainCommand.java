package net.h2020.replay;

import net.h2020.api.core.Messages;
import net.minestom.server.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

/** /h2020 train (and /lattice train) start|stop|report|promote|discard|sprint|duels - the self-play arena and trainers. */
public final class TrainCommand {
    private TrainCommand() {}

    private static void say(CommandSender s, String legacy) {
        if (s != null) s.sendMessage(Messages.component(legacy));
    }

    public static boolean run(CommandSender s, String[] a) {
        String sub = a.length > 1 ? a[1].toLowerCase() : "report";
        if (sub.equals("start")) {
            int total = a.length > 2 ? parseInt(a[2], 40) : 40;
            int train = a.length > 3 ? parseInt(a[3], 6) : 6;
            int eval = a.length > 4 ? parseInt(a[4], 4) : 4;
            say(s, Messages.get("replay.traincommand.6-train-e", "p1", Arena.start(total, train, eval)));
            return true;
        }
        if (sub.equals("stop")) { say(s, Messages.get("replay.traincommand.6-train-e", "p1", Arena.stop())); return true; }
        if (sub.equals("sprint")) {
            String what = a.length > 2 ? a[2].toLowerCase() : "";
            if (what.equals("stop")) { say(s, Messages.get("replay.traincommand.6-trainer-e", "p1", Trainer.stop())); return true; }
            if (what.equals("status")) {
                for (String l : Trainer.report()) say(s, l);
                return true;
            }
            int max = a.length > 2 ? parseInt(a[2], 8) : 8;
            int gameSeconds = a.length > 3 ? parseInt(a[3], 60) : 60;
            say(s, Messages.get("replay.traincommand.6-trainer-e", "p1", Trainer.start(max, gameSeconds)));
            return true;
        }
        if (sub.equals("duels")) {
            String what = a.length > 2 ? a[2].toLowerCase() : "";
            if (what.equals("stop")) { say(s, Messages.get("replay.traincommand.6-trainer-e", "p1", Trainer.stop())); return true; }
            if (what.equals("status")) {
                for (String l : Trainer.report()) say(s, l);
                return true;
            }
            int duels = a.length > 2 ? parseInt(a[2], 4) : 4;
            int seconds = a.length > 3 ? parseInt(a[3], 60) : 60;
            say(s, Messages.get("replay.traincommand.6-trainer-e", "p1", Trainer.startDuels(duels, seconds)));
            return true;
        }
        if (sub.equals("human")) {
            if (a.length < 4) { Messages.send(s, "replay.train.usage"); return true; }
            HumanReplay.Result r = HumanReplay.train(a[2], a[3]);
            say(s, r.line());
            return true;
        }
        if (sub.equals("hindsight")) {
            int rows = a.length > 2 ? parseInt(a[2], 4000) : 4000;
            Hindsight.pass(rows, true);
            say(s, Messages.get("replay.traincommand.6-train-ehindsight-pass", "p1", Hindsight.reportLine()));
            return true;
        }
        if (sub.equals("promote")) {
            Gate.Result r = Gate.evaluate();
            say(s, r.line());
            return true;
        }
        if (sub.equals("discard")) {
            League.discardChallenger();
            Messages.send(s, "replay.train.challenger-discarded");
            return true;
        }
        for (String l : Arena.report()) say(s, l);
        return true;
    }

    public static List<String> complete(String[] a) {
        List<String> out = new ArrayList<String>();
        if (a.length == 2) {
            for (String c : new String[]{"start", "stop", "report", "promote", "discard", "hindsight", "human",
                    "sprint", "duels"})
                if (c.startsWith(a[1].toLowerCase())) out.add(c);
        } else if (a.length == 3 && a[1].equalsIgnoreCase("sprint")) {
            for (String c : new String[]{"stop", "status", "4", "8", "12", "16", "24"})
                if (c.startsWith(a[2].toLowerCase())) out.add(c);
        } else if (a.length == 4 && a[1].equalsIgnoreCase("sprint")) {
            for (String c : new String[]{"30", "60", "90", "120", "180", "240"})
                if (c.startsWith(a[3].toLowerCase())) out.add(c);
        } else if (a.length == 3 && a[1].equalsIgnoreCase("duels")) {
            for (String c : new String[]{"stop", "status", "1", "2", "3", "4"})
                if (c.startsWith(a[2].toLowerCase())) out.add(c);
        } else if (a.length == 4 && a[1].equalsIgnoreCase("duels")) {
            for (String c : new String[]{"30", "60", "90", "120", "180", "240"})
                if (c.startsWith(a[3].toLowerCase())) out.add(c);
        }
        return out;
    }

    private static int parseInt(String v, int def) {
        try { return Integer.parseInt(v); } catch (Throwable t) { return def; }
    }
}
