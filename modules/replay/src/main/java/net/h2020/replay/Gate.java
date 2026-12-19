package net.h2020.replay;

import net.h2020.minestom.ai.ml.CombatArbiter;
import net.h2020.minestom.ai.ml.DuelPolicy;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** The promotion gate: a generation only replaces the champion if it makes better decisions on the holdout. */
public final class Gate {
    public static final int MIN_ROWS = 2000;
    public static final double MARGIN = 0.004;
    public static final double MIN_ENTROPY = 0.35;

    private Gate() {}

    public static final class Result {
        public final double champion, challenger;
        public final int mechRows, stanceRows;
        public final boolean promoted;
        public final String reason;
        Result(double c, double ch, int m, int s, boolean p, String r) {
            champion = c; challenger = ch; mechRows = m; stanceRows = s; promoted = p; reason = r;
        }
        public String line() {
            return String.format(java.util.Locale.ROOT,
                    "\u00a76[train] \u00a7egate: \u00a7f%.4f\u00a77 champion vs \u00a7f%.4f\u00a77 challenger on \u00a7f%d\u00a77+\u00a7f%d\u00a77 holdout rows - %s",
                    champion, challenger, mechRows, stanceRows, reason);
        }
    }

    public static Result evaluate() {
        File holdout = Replay.holdoutFile();
        int rows = Replay.count(holdout);
        if (rows < MIN_ROWS) {
            return new Result(0, 0, 0, 0, false, "only " + rows + " holdout rows, need " + MIN_ROWS
                    + " - keeping the current weights (nothing discarded)");
        }
        League.restore(League.championDir());
        double champ = score(holdout, -1);
        double champA = score(holdout, 0);
        double champB = score(holdout, 1);
        League.restore(League.challengerDir());
        double chal = score(holdout, -1);
        double chalA = score(holdout, 0);
        double chalB = score(holdout, 1);
        double chalRecent = scoreRecent(holdout);
        League.restore(League.championDir());
        double champRecent = scoreRecent(holdout);
        League.restore(League.challengerDir());
        OffPolicy.Estimate chalOp = OffPolicy.stance(holdout);
        League.restore(League.championDir());
        OffPolicy.Estimate champOp = OffPolicy.stance(holdout);
        League.restore(League.challengerDir());
        double entropy = meanStanceEntropy(holdout);
        int[] counts = counts(holdout);
        boolean better = chal > champ + MARGIN
                && chalA > champA + MARGIN * 0.5 && chalB > champB + MARGIN * 0.5
                && chalRecent >= champRecent - 0.002;
        boolean collapsed = entropy < MIN_ENTROPY;
        boolean promote = better && !collapsed;
        if (promote) League.promoteChallenger();
        else League.discardChallenger();
        String why;
        if (promote) why = "challenger promoted to generation " + League.generation();
        else if (collapsed) why = String.format(java.util.Locale.ROOT,
                "challenger refused: stance policy collapsed (entropy %.2f < %.2f) - champion stays", entropy, MIN_ENTROPY);
        else if (!better) why = String.format(java.util.Locale.ROOT,
                "challenger discarded (%.4f vs %.4f overall, halves %.4f/%.4f vs %.4f/%.4f)",
                chal, champ, chalA, chalB, champA, champB);
        else why = "challenger discarded, champion stays";
        why += String.format(java.util.Locale.ROOT,
                " [op: champion %.3f vs challenger %.3f, ess %.0f, tail %.3f vs %.3f]",
                champOp.value, chalOp.value, chalOp.ess, champRecent, chalRecent);
        if (chalOp.usable(rows) && chalOp.value < champOp.value - 0.02) {
            why += " - off-policy says the challenger is worse";
        }
        return new Result(champ, chal, counts[0], counts[1], promote, why);
    }

    private static double meanStanceEntropy(File holdout) {
        double sum = 0;
        int n = 0;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(holdout));
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.contains("\"k\":\"stance\"")) continue;
                double[] x = vec(line);
                if (x == null) continue;
                double[] p = DuelPolicy.probabilities(x);
                double h = 0;
                for (double v : p) if (v > 1e-9) h -= v * Math.log(v);
                sum += h;
                n++;
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        return n == 0 ? 0 : sum / n;
    }

    private static double scoreRecent(File holdout) {
        int total = Replay.count(holdout);
        int from = (int) (total * 0.75);
        return score(holdout, -1, from);
    }

    private static double score(File holdout, int parity) { return score(holdout, parity, 0); }

    private static double score(File holdout, int parity, int skipRows) {
        double mechHits = 0, stanceGood = 0, stanceBad = 0;
        int mech = 0, good = 0, bad = 0;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(holdout));
            String line;
            int row = 0;
            while ((line = r.readLine()) != null) {
                row++;
                if (row <= skipRows) continue;
                if (parity >= 0 && (row & 1) != parity) continue;
                if (line.contains("\"k\":\"mech\"")) {
                    int kind = (int) num(line, "m", -1);
                    double[] x = vec(line);
                    int a = (int) num(line, "a", 0);
                    int y = (int) num(line, "y", 0);
                    if (kind < 0 || x == null) continue;
                    double p = CombatArbiter.value(kind, x, a == 1);
                    if ((p >= 0.5) == (y == 1)) mechHits++;
                    mech++;
                } else if (line.contains("\"k\":\"stance\"")) {
                    double[] x = vec(line);
                    int a = (int) num(line, "a", 0);
                    double rw = num(line, "r", 0);
                    if (x == null) continue;
                    double p = DuelPolicy.probabilities(x)[Math.max(0, Math.min(6, a))];
                    if (rw > 0) { stanceGood += p; good++; }
                    else if (rw < 0) { stanceBad += p; bad++; }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        double mechAcc = mech == 0 ? 0 : mechHits / mech;
        double pref = (good == 0 || bad == 0) ? 0.5 : 0.5 + 0.5 * (stanceGood / good - stanceBad / bad);
        int total = mech + good + bad;
        if (total == 0) return 0;
        return (mech * mechAcc + (good + bad) * pref) / total;
    }

    private static int[] counts(File holdout) {
        int m = 0, s = 0;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(holdout));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.contains("\"k\":\"mech\"")) m++;
                else if (line.contains("\"k\":\"stance\"")) s++;
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        return new int[]{m, s};
    }

    static double num(String line, String key, double def) {
        String k = "\"" + key + "\":";
        int i = line.indexOf(k);
        if (i < 0) return def;
        int j = i + k.length();
        int end = j;
        while (end < line.length() && "-0123456789.eE".indexOf(line.charAt(end)) >= 0) end++;
        try { return Double.parseDouble(line.substring(j, end)); } catch (Throwable t) { return def; }
    }

    static double[] vec(String line) {
        int i = line.indexOf("\"x\":[");
        if (i < 0) return null;
        int j = i + 5;
        int end = line.indexOf(']', j);
        if (end < 0) return null;
        String[] parts = line.substring(j, end).split(",");
        double[] x = new double[parts.length];
        try {
            for (int k = 0; k < parts.length; k++) x[k] = Double.parseDouble(parts[k].trim());
        } catch (Throwable t) {
            return null;
        }
        return x;
    }
}
