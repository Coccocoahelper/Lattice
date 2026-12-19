package net.h2020.minestom.ai.ml;

import net.h2020.minestom.ai.api.stats.CombatStats;
import net.h2020.minestom.ai.BotContext;
import net.h2020.minestom.ai.inv.Inv;
import net.h2020.minestom.ai.inv.Items;
import net.h2020.minestom.ai.perception.Sighting;
import net.h2020.minestom.ai.world.WorldView;
import net.h2020.minestom.ai.compat.Bukkit;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.inventory.ItemStack;
import net.h2020.minestom.ai.compat.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Online logistic regression that learns who wins a 1.8 duel from the variables a player actually judges a fight by.
 * <p>
 * One sample per fight: the feature vector is snapshotted when the two of them first get into reach, and the label
 * arrives when the fight ends (the target dies = win, we die = loss). SGD with a decaying step size updates the
 * weights on every finished fight, so the bots get better at judging "do I take this fight" during a session and
 * across restarts (the model is saved to fight-model.yml). If a fight has no outcome (we ran, both lived) nothing is
 * learned from it.
 * <p>
 * Features (all scaled to a comparable range):
 * <pre>
 *  0 bias                     1 my hp / 20                 2 their hp / 20
 *  3 hp advantage / 20        4 gear advantage / 8         5 closeness (10 - d) / 10
 *  6 blocks / 64              7 gapple in inventory        8 buffed (speed/strength/invis)
 *  9 teammate within 10      10 their teammate within 10  11 void next to me
 * 12 void next to them       13 hits taken recently / 5   14 my combo / 5
 * 15 their armour / 10       16 my armour / 10            17 weapon advantage / 8
 * 18 their perceived skill  19 my recent form (confidence) 20 tilt (losing streak)
 * 21 my block-in speed at a bed
 * 22 my armour / 10         23 their armour / 10          24 my potion effects / 3
 * 25 their potion effects / 3  26 my hunger / 20          27 my ping / 300
 * </pre>
 * Until it has seen a few dozen fights the prediction is blended toward 0.5, so decision code never follows a model
 * that has not learned anything yet.
 */
public final class FightModel {
    public static final int N = 30;
    private static final double LR = 0.09;
    /**
     * Largest magnitude a weight may reach. On a standardised feature a weight of 12 already saturates the sigmoid by
     * itself, so anything beyond this is divergence rather than signal - and the model reached -73 before the clamp
     * existed.
     */
    private static final double WEIGHT_CLAMP = 12.0;
    private static final long MIN_SAMPLES = 30;
    /** Fights after which the learned weights have fully replaced the hand-written baseline. */
    private static final double BLEND_SAMPLES = 150;
    /** Softens the baseline's logit: a player at 6 hp is in trouble, not mathematically dead. */
    private static final double PRIOR_TEMP = 1.5;

    /**
     * The hard-coded statistical baseline: what a decent Bed Wars player knows about duels before any learning. It is
     * a real estimate from the first fight on - the learned weights only take over gradually as fights are seen.
     */
    private static final double[] PRIOR_W = new double[N];
    private static final double PRIOR_B;
    static {
        PRIOR_W[1] = 2.6; PRIOR_W[2] = -2.6; PRIOR_W[3] = 2.2; PRIOR_W[4] = 0.9; PRIOR_W[5] = 0.35;
        PRIOR_W[6] = 0.25; PRIOR_W[7] = 0.5; PRIOR_W[8] = 0.45; PRIOR_W[9] = 0.5; PRIOR_W[10] = -0.55;
        PRIOR_W[11] = -1.4; PRIOR_W[12] = 1.1; PRIOR_W[13] = -0.9; PRIOR_W[14] = 0.45;
        PRIOR_W[15] = -0.8; PRIOR_W[16] = 0.8; PRIOR_W[17] = 0.7;
        // perceived skill of the opponent, own form, tilt, own block-in speed
        PRIOR_W[18] = -0.9; PRIOR_W[19] = 0.7; PRIOR_W[20] = -0.5; PRIOR_W[21] = 0.35;
        // armour points both sides, potions both sides, hunger, ping
        PRIOR_W[22] = 0.5; PRIOR_W[23] = -0.5; PRIOR_W[24] = 0.3; PRIOR_W[25] = -0.3; PRIOR_W[26] = 0.15; PRIOR_W[27] = -0.2;
        PRIOR_B = -0.15;
    }

    /**
     * How much of the decision the learned head has EARNED, from the two heads' own recent losses.
     *
     * <p>1.0 when the learned head is at least as good as the prior, 0 when it is clearly worse, linear in between. A
     * count-based ramp gave a demonstrably worse model 68% of the decision on the strength of 103 samples; this asks
     * whether it is actually better.
     */
    private static double skillWeight() {
        if (lossN < 20 || priorLoss <= 0) return 0.0;
        double gain = (priorLoss - lossEma) / Math.max(0.05, priorLoss);
        if (gain <= 0) return 0.0;                       // not better: the prior keeps the decision
        return Math.min(1.0, gain * 4.0);                // a 25% loss reduction earns the whole decision
    }

    /** Running loss of the hand-written prior on the same fights, for the comparison above. */
    private static double priorLoss;

    /** Learned weights (seeded from the baseline, so a fresh model already answers with the statistics). */
    private static final double[] W = new double[N];
    private static double bias;
    private static long samples;
    private static double accuracy = 0.5;
    private static long accuracyHits, accuracyN;
    private static double lossEma = 0.693;
    private static long lossN;
    /** Platt calibration of the predicted probability: p' = sigmoid(calA * logit(p) + calB). */
    private static double calA = 1.0, calB = 0.0;
    private static double brier = 0.25;
    private static long calibrations;
    /** Labels from replays (damage-delta guesses), kept out of the sample count and calibration. */
    private static long shadows;
    /** 10-bin reliability table for the expected calibration error. */
    private static final double[] BIN_P = new double[10], BIN_Y = new double[10], BIN_N = new double[10];
    private static File file;
    private static boolean dirty;
    private static final Random R = new Random(7);
    /** Adam over the weight vector; the bias is a lone scalar and keeps a plain step. */
    private static final Adam OPT = new Adam(N);
    private static final double[] GRAD = new double[N];
    /**
     * Running mean and variance per feature (Welford, online), used to standardise the vector before the dot product.
     * The features are hand-scaled to "comparable ranges" but they are not comparable: the bias is a constant 1.0, the
     * health advantage sits near 0 for most fights, and ping/300 barely moves. A logistic surface fitted on those is
     * ill-conditioned - some weights need to be ten times larger than others to express the same evidence - and that is
     * what log-loss 0.701 (worse than guessing 0.5) looks like from the outside.
     */
    /** Fake observations of mean 0 / variance 1, so the basis is sane before any real data exists. */
    private static final double VAR_PRIOR = 8.0;
    private static final double[] F_MEAN = new double[N];
    private static final double[] F_M2 = new double[N];
    private static long fN;

    static {
        resetToPrior();
    }

    private static void resetToPrior() {
        System.arraycopy(PRIOR_W, 0, W, 0, N);
        bias = PRIOR_B;
    }

    private FightModel() {}

    public static void install(JavaPlugin plugin) {
        if (plugin == null) return;
        file = new File(plugin.getDataFolder(), "fight-model.yml");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() { if (dirty) save(); }
        }, 1200L, 1200L);
    }

    /**
     * Read this model's file back from disk, replacing what is in memory.
     *
     * <p>Used by {@link Checkpoints} to put a saved state back without a restart. Only valid for a checkpoint
     * written by the same model version: a file whose shape does not match is refused by {@code load()}
     * itself, which returns without touching the weights.
     */
    public static void reload() { load(); }

    private static void load() {
        if (file == null || !file.exists()) return;
        try {
            net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration y =
                    net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration.loadConfiguration(file);
            List<Double> w = y.getDoubleList("weights");
            // v2 = standardised features. Weights written by v1 were fitted on the raw vector and mean something
            // different here, so they cannot be loaded: restart from the statistical prior rather than predict
            // confidently from a basis that no longer exists.
            if (y.getInt("n", 0) != N || y.getInt("featureVersion", 1) != 2) {
                net.h2020.minestom.ai.api.stats.CombatStats.inc("ml.fightmodel.reset");
                return;
            }
            fN = y.getLong("fn", 0);
            List<Double> mean = y.getDoubleList("fMean");
            List<Double> m2 = y.getDoubleList("fM2");
            for (int i = 0; i < Math.min(N, mean.size()); i++) F_MEAN[i] = mean.get(i);
            for (int i = 0; i < Math.min(N, m2.size()); i++) F_M2[i] = m2.get(i);
            double[] optState = new double[N * 2 + 1];
            List<Double> os = y.getDoubleList("opt");
            if (os.size() == optState.length) {
                for (int i = 0; i < os.size(); i++) optState[i] = os.get(i);
                OPT.restore(optState);
            }
            for (int i = 0; i < Math.min(N, w.size()); i++) W[i] = w.get(i);
            bias = y.getDouble("bias", bias);
            calA = y.getDouble("calA", calA);
            calB = y.getDouble("calB", calB);
            brier = y.getDouble("brier", brier);
            samples = y.getLong("samples", 0);
            accuracy = y.getDouble("accuracy", 0.5);
            lossEma = y.getDouble("loss", 0.693);
            lossN = y.getLong("lossN", 0);
            accuracyHits = y.getLong("accuracyHits", 0);
            accuracyN = y.getLong("accuracyN", 0);
            if (accuracyN > 0) accuracy = accuracyHits / (double) accuracyN;
        } catch (Throwable t) { net.h2020.minestom.ai.ml.ModelFile.warnOnce("FightModel", file, t); }
    }

    public static void save() {
        if (file == null) return;
        try {
            net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration y = new net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration();
            List<Double> w = new ArrayList<Double>(N);
            for (double v : W) w.add(v);
            y.set("weights", w);
            y.set("n", N);
            y.set("featureVersion", 2);
            y.set("fn", fN);
            List<Double> mean = new ArrayList<Double>(N), m2 = new ArrayList<Double>(N);
            for (int i = 0; i < N; i++) { mean.add(F_MEAN[i]); m2.add(F_M2[i]); }
            y.set("fMean", mean);
            y.set("fM2", m2);
            List<Double> os = new ArrayList<Double>();
            for (double d : OPT.state()) os.add(d);
            y.set("opt", os);
            y.set("bias", bias);
            y.set("calA", calA);
            y.set("calB", calB);
            y.set("brier", brier);
            y.set("samples", samples);
            y.set("accuracy", accuracy);
            y.set("loss", lossEma);
            y.set("lossN", lossN);
            y.set("accuracyHits", accuracyHits);
            y.set("accuracyN", accuracyN);
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            net.h2020.minestom.ai.ml.ModelFile.save(y, file);
            dirty = false;
        } catch (Throwable ignored) { }
    }

    /** The feature vector of a fight with `target` at `dist` blocks, as this bot sees it right now. */
    public static double[] features(BotContext ctx, Player target, double dist) {
        double[] x = new double[N];
        Player me = ctx.player;
        double myHp = Math.max(0, me.getHealth()), theirHp = target == null ? 20 : Math.max(0, target.getHealth());
        double myGear = Inv.totalArmor(me) + Inv.bestMeleeValue(me);
        double theirGear = target == null ? 6 : Inv.totalArmor(target) + Inv.bestMeleeValue(target);
        x[0] = 1;
        x[1] = clamp01(myHp / 20.0);
        x[2] = clamp01(theirHp / 20.0);
        x[3] = clampAbs((myHp - theirHp) / 20.0, 1);
        x[4] = clampAbs((myGear - theirGear) / 8.0, 1);
        x[5] = clamp01((10 - dist) / 10.0);
        x[6] = clamp01(Inv.count(me, Inv.BLOCK) / 64.0);
        x[7] = Inv.has(me, Inv.GAPPLE) ? 1 : 0;
        x[8] = (me.hasPotionEffect(net.h2020.minestom.ai.compat.potion.PotionEffectType.SPEED)
                || me.hasPotionEffect(net.h2020.minestom.ai.compat.potion.PotionEffectType.INCREASE_DAMAGE)
                || me.hasPotionEffect(net.h2020.minestom.ai.compat.potion.PotionEffectType.JUMP)) ? 1 : 0;
        x[9] = teammateWithin(ctx, me, 10) ? 1 : 0;
        x[10] = target != null && teammateWithin(ctx, target, 10) ? 1 : 0;
        WorldView wv = ctx.world();
        int y = floor(me.getLocation().getY() + 0.01);
        x[11] = voidAround(wv, floor(me.getLocation().getX()), y, floor(me.getLocation().getZ()), 2) ? 1 : 0;
        if (target != null) {
            int ty = floor(target.getLocation().getY() + 0.01);
            x[12] = voidAround(wv, floor(target.getLocation().getX()), ty, floor(target.getLocation().getZ()), 2) ? 1 : 0;
        }
        Sighting s = ctx.perception.get(target);
        x[13] = clamp01((s == null ? 0 : Math.min(5, s.hitsOnMe)) / 5.0);
        x[14] = 0;                              // combo is filled by the caller that owns the fight state
        x[15] = clamp01((target == null ? 0 : Inv.totalArmor(target)) / 10.0);
        x[16] = clamp01(Inv.totalArmor(me) / 10.0);
        double myWeapon = Inv.bestMeleeValue(me);
        double theirWeapon = target == null ? 1 : Items.meleeValue(target.getItemInHand());
        x[17] = clampAbs((myWeapon - theirWeapon) / 8.0, 1);
        // the opponent as this bot has read them (gear seen, how fast they click, how far they reach), not the truth
        x[18] = clamp01(perceivedSkill(target, s));
        // and the bot's own state: form, tilt, and how quickly it gets blocks down at a bed
        x[19] = clamp01(net.h2020.minestom.ai.ml.SelfStats.confidence(me));
        x[20] = clamp01(net.h2020.minestom.ai.ml.SelfStats.tilt(me));
        x[21] = clamp01(net.h2020.minestom.ai.ml.SelfStats.blockInSpeed(me));
        x[22] = clamp01(Inv.totalArmor(me) / 10.0);
        x[23] = clamp01((target == null ? 0 : Inv.totalArmor(target)) / 10.0);
        x[24] = clamp01(me.getActivePotionEffects().size() / 3.0);
        x[25] = clamp01((target == null ? 0 : target.getActivePotionEffects().size()) / 3.0);
        x[26] = clamp01(me.getFoodLevel() / 20.0);
        x[27] = clamp01(ctx.pingMs() / 300.0);
        x[28] = clampAbs((me.getLocation().getY() - (target == null ? me.getLocation().getY()
                : target.getLocation().getY())) / 3.0, 1);
        x[29] = target == null ? 0 : clamp01(Inv.count(target, Inv.BLOCK) / 64.0);
        return x;
    }

    /**
     * The same vector for a player who is not one of our bots (a human): no persona, no perception object, no combo
     * state - everything else is what anybody could see of that fight. Used to train the model on real gameplay.
     */
    public static double[] featuresRaw(Player me, Player target, double dist) {
        double[] x = new double[N];
        x[0] = 1;
        double myHp = Math.max(0, me.getHealth()), theirHp = target == null ? 20 : Math.max(0, target.getHealth());
        x[1] = clamp01(myHp / 20.0);
        x[2] = clamp01(theirHp / 20.0);
        x[3] = clampAbs((myHp - theirHp) / 20.0, 1);
        x[4] = clampAbs(((Inv.totalArmor(me) + Inv.bestMeleeValue(me)) - (target == null ? 6 : Inv.totalArmor(target) + Inv.bestMeleeValue(target))) / 8.0, 1);
        x[5] = clamp01((10 - dist) / 10.0);
        x[6] = clamp01(Inv.count(me, Inv.BLOCK) / 64.0);
        x[7] = Inv.has(me, Inv.GAPPLE) ? 1 : 0;
        x[8] = me.getActivePotionEffects().size() > 0 ? 1 : 0;
        x[9] = 0;                                     // teammate proximity is the brain's knowledge, not the game's
        x[10] = 0;
        x[11] = 0;
        x[12] = 0;
        x[13] = clamp01(Math.min(5, net.h2020.minestom.ai.perception.PlayerStats.hitsTaken(me)) / 5.0);
        x[14] = 0;
        x[15] = clamp01((target == null ? 0 : Inv.totalArmor(target)) / 10.0);
        x[16] = clamp01(Inv.totalArmor(me) / 10.0);
        x[17] = clampAbs((Inv.bestMeleeValue(me) - (target == null ? 1 : Items.meleeValue(target.getItemInHand()))) / 8.0, 1);
        x[18] = target == null ? 0.5 : clamp01(0.15 + 0.35 * (Inv.totalArmor(target) / 10.0)
                + 0.2 * Math.min(1, net.h2020.minestom.ai.perception.PlayerStats.cps(target) / 12.0));
        x[19] = clamp01(net.h2020.minestom.ai.ml.SelfStats.confidence(me));
        x[20] = clamp01(net.h2020.minestom.ai.ml.SelfStats.tilt(me));
        x[21] = clamp01(net.h2020.minestom.ai.ml.SelfStats.blockInSpeed(me));
        x[22] = clamp01(Inv.totalArmor(me) / 10.0);
        x[23] = clamp01((target == null ? 0 : Inv.totalArmor(target)) / 10.0);
        x[24] = clamp01(me.getActivePotionEffects().size() / 3.0);
        x[25] = clamp01((target == null ? 0 : target.getActivePotionEffects().size()) / 3.0);
        x[26] = clamp01(me.getFoodLevel() / 20.0);
        x[27] = clamp01(net.h2020.minestom.ai.perception.LagView.pingOf(me) / 300.0);
        return x;
    }

    /** Overwrite the combo slot (the combat state lives in Combat, not here). */
    public static void setCombo(double[] x, int combo, int hitsTaken) {
        if (x == null) return;
        x[14] = clampAbs((combo - hitsTaken) / 5.0, 1);
        x[13] = clamp01(Math.min(5, hitsTaken) / 5.0);
    }

    /**
     * P(win) of this fight. Never a coin flip: the hard-coded statistical baseline answers from the first fight on,
     * and the learned weights are blended in as fights are seen (fully after {@link #BLEND_SAMPLES}).
     */
    public static double predict(double[] x) {
        double priorLogit = clampLogit((PRIOR_B + dot(PRIOR_W, x)) / PRIOR_TEMP);
        double pPrior = sigmoid(priorLogit);
        // Blend on measured skill, not on a sample count. A model that has seen 100 fights and predicts worse than the
        // hand-written prior should not own 68% of the decision, which is what a count-based ramp did.
        double t = Math.min(Math.min(1.0, samples / BLEND_SAMPLES), skillWeight());
        if (t <= 0) return pPrior;
        double[] z = new double[N];
        standardise(x, z);
        double pLearned = sigmoid(clampLogit(bias + dot(W, z)));
        return calibrate(pPrior * (1 - t) + pLearned * t);
    }

    /** Logistic calibration. A model whose 0.7 means "usually 0.55" gates fights wrongly; this is the fix. */
    private static double calibrate(double p) {
        double q = p < 1e-6 ? 1e-6 : (p > 1 - 1e-6 ? 1 - 1e-6 : p);
        double z = Math.log(q / (1 - q));
        return sigmoid(calA * z + calB);
    }

    /** Probability the decision code should use: blended model, then calibrated. */
    public static double pWin(double[] x) {
        // under ten observed outcomes the fit is noise: stay with the raw probability until there is evidence
        return calibrations >= 10 ? calibrate(predict(x)) : predict(x);
    }

    private static double dot(double[] w, double[] x) {
        double z = 0;
        for (int i = 0; i < N; i++) z += w[i] * x[i];
        return z;
    }

    /** Learn from a finished fight (win = the target died first). */
    /** Welford's online update of the per-feature mean and variance. Skipped for the constant bias term. */
    private static void observeFeatures(double[] x) {
        fN++;
        for (int i = 1; i < N; i++) {
            double d = x[i] - F_MEAN[i];
            F_MEAN[i] += d / fN;
            F_M2[i] += d * (x[i] - F_MEAN[i]);
        }
    }

    /**
     * Standardise in place into {@code out}: {@code (x - mean) / sd}, with the bias left at 1 so it still acts as an
     * intercept. Only applied once there are enough samples for the statistics to mean anything - standardising against
     * the first three fights' variance would be worse than not standardising at all.
     */
    /**
     * Standardise into {@code out}: {@code (x - mean) / sd}, bias left at 1 so it still acts as an intercept.
     *
     * <p>Always applied, from the first sample, because a basis that switches on part-way through invalidates every
     * weight fitted before the switch - measured as log-loss 5.0 against 0.7 without it. The statistics carry a weak
     * prior (mean 0, variance 1, weight {@link #VAR_PRIOR}) so the first few fights are standardised against a sane
     * guess rather than against their own tiny sample.
     */
    private static void standardise(double[] x, double[] out) {
        out[0] = 1.0;
        for (int i = 1; i < N; i++) {
            double denom = Math.max(1, fN - 1 + VAR_PRIOR);
            double mean = F_MEAN[i] * fN / Math.max(1, fN + VAR_PRIOR);
            double var = (F_M2[i] + VAR_PRIOR) / denom;
            double sd = Math.sqrt(var);
            out[i] = sd > 1e-6 ? (x[i] - mean) / sd : 0.0;
        }
    }

    public static void learn(double[] x, boolean win) { learn(x, win, 1.0); }

    /**
     * @param weight how much this label is trusted. A real fight is 1; a label reconstructed from damage deltas in a
     *               replay is a guess and is fed at a fraction, so it cannot outvote what actually happened. Synthetic
     *               labels also do not move the blend counter or the calibration: those must reflect real fights.
     */
    public static void learn(double[] x, boolean win, double weight) {
        if (x == null || weight <= 0) return;
        observeFeatures(x);
        double[] z = new double[N];
        standardise(x, z);
        double p = predictRaw(z);
        double y = win ? 1 : 0;
        double lr = LR * Math.min(1.0, weight) / (1.0 + samples / 400.0);
        // wins are the rarer class: give them more weight, and clamp a single outlier fight so one 1-hp win
        // cannot swing thirty features at once
        double err = p - y;
        double wgt = win ? 1.25 : 1.0;
        double clamped = Math.max(-0.85, Math.min(0.85, err));
        // Gradient of the logistic loss, handed to Adam rather than applied with one global rate. The vector mixes a
        // constant bias with hp/20 and ping/300 terms, and a single rate is always wrong for one end of it: the common
        // features converged in a few samples and the rare ones never moved at all.
        for (int i = 0; i < N; i++) GRAD[i] = clamped * wgt * z[i];
        OPT.step(W, GRAD, lr);
        // the bias is a single scalar with no scale problem, so it keeps the plain step
        bias -= lr * clamped * wgt;
        // light L2 so a long session cannot run the weights away
        // clamp after the step: a standardised feature can be several sd from the mean, so one unusual fight can push a
        // weight hard, and nothing was pulling it back. Measured divergence: bias weight -73.0 with log-loss 4.9.
        for (int i = 1; i < N; i++) {
            W[i] *= (1 - 0.0005);
            if (W[i] > WEIGHT_CLAMP) W[i] = WEIGHT_CLAMP;
            else if (W[i] < -WEIGHT_CLAMP) W[i] = -WEIGHT_CLAMP;
        }
        if (bias > WEIGHT_CLAMP) bias = WEIGHT_CLAMP;
        else if (bias < -WEIGHT_CLAMP) bias = -WEIGHT_CLAMP;
        double ll = -(y * Math.log(p + 1e-9) + (1 - y) * Math.log(1 - p + 1e-9));
        // Seed from the first real sample rather than a constant: a model with five fights was reporting a loss that was
        // 93% inherited from the seed value, which made "log-loss 1.25" and "log-loss 0.70" equally meaningless.
        lossEma = lossN == 0 ? ll : 0.98 * lossEma + 0.02 * ll;
        double[] z0 = new double[N];
        standardise(x, z0);
        double pp = sigmoid(clampLogit((PRIOR_B + dot(PRIOR_W, z0)) / PRIOR_TEMP));
        double pll = -(y * Math.log(pp + 1e-9) + (1 - y) * Math.log(1 - pp + 1e-9));
        priorLoss = lossN == 0 ? pll : 0.98 * priorLoss + 0.02 * pll;
        lossN++;
        // A label is a real sample when it came from a fight that actually happened - a death, a kill, or a duel decided
        // on health. It is a shadow only when it was reconstructed from a replay's damage deltas. The old test was
        // `weight >= 0.9`, which silently filed every duel label (weight 0.7) as a shadow: the report read "fights seen:
        // 0" while 5637 duels had been scored, and the model was never counted as having learned anything.
        if (weight >= 0.55) samples++;
        else shadows++;
        dirty = true;
    }

    /** Record whether the prediction that was made before the fight turned out right. */
    public static void observe(double prediction, boolean win) {
        boolean correct = (prediction >= 0.5) == win;
        // counted accuracy, not an EMA: the EMA mixed the trainee's and the punisher's streams and settled on a number
        // that disagreed with the model's own log-loss (8% accuracy alongside a better-than-coin-flip loss).
        accuracyHits += correct ? 1 : 0;
        accuracyN++;
        accuracy = accuracyN > 0 ? accuracyHits / (double) accuracyN : 0.5;
        double y = win ? 1 : 0;
        double p = Math.max(1e-4, Math.min(1 - 1e-4, prediction));
        net.h2020.minestom.ai.api.stats.CombatStats.inc("ml.cal.observed");
        calibrations++;
        // Platt fit on exactly the (prediction, outcome) pairs the fight model handed to the decision code
        double z = Math.log(p / (1 - p));
        double q = sigmoid(calA * z + calB);
        // Slow enough to track a trend rather than individual fights: at 0.05 a run of bad predictions drove calA to
        // 0.45, which flattens every output toward 0.5 and turns one confident miss into log-loss 9.0 while brier
        // still reads 0.095.
        double lr = 0.012;
        calA -= lr * (q - y) * z;
        calB -= lr * (q - y);
        // a calibrator may temper the model, never flatten it: below 0.5 it is destroying the ranking it is meant to
        // correct, which is what calA 0.446 was doing.
        calA = Math.max(0.5, Math.min(3.5, calA));
        calB = Math.max(-2.5, Math.min(2.5, calB));
        brier = 0.98 * brier + 0.02 * (p - y) * (p - y);
        int bin = Math.min(9, Math.max(0, (int) (p * 10)));
        BIN_P[bin] += p; BIN_Y[bin] += y; BIN_N[bin] += 1;
    }

    /** Expected calibration error over the last window of observed fights (0 = perfectly calibrated). */
    public static double ece() {
        double total = 0, n = 0;
        for (int i = 0; i < 10; i++) {
            if (BIN_N[i] <= 0) continue;
            total += Math.abs(BIN_Y[i] / BIN_N[i] - BIN_P[i] / BIN_N[i]) * BIN_N[i];
            n += BIN_N[i];
        }
        return n == 0 ? 0 : total / n;
    }

    public static double brier() { return brier; }
    public static double calA() { return calA; }
    public static double calB() { return calB; }

    private static double predictRaw(double[] x) {
        double[] z = new double[N];
        standardise(x, z);
        double d = bias;
        for (int i = 0; i < N; i++) d += W[i] * z[i];
        return sigmoid(clampLogit(d));
    }

    /**
     * Bound the total logit. Clamping individual weights does not bound their sum: 30 features at the +-12 weight clamp
     * is +-360, and sigmoid(360) is 1e-156 - a model that is certain and wrong, which showed up as log-loss 12.6 with
     * 2% accuracy. Twelve logits is already p = 1 - 6e-6.
     */
    private static double clampLogit(double d) {
        if (d > 12) return 12;
        if (d < -12) return -12;
        return d;
    }

    public static boolean confident() { return samples >= MIN_SAMPLES; }

    public static long samples() { return samples; }

    public static double accuracy() { return accuracy; }

    public static double loss() { return lossEma; }

    public static List<String> report() {
        List<String> out = new ArrayList<String>();
        out.add(String.format("§6[ml] §efights seen: §f%d§7, accuracy §f%.0f%%§7, log-loss §f%.3f§7 over §f%d§7 (§f%.3f§7 = a coin flip), "
                        + "learned blend §f%d%%§7 (statistics until then: §f%s§7)",
                samples, accuracy * 100, lossEma, lossN, Math.log(2.0),
                (int) (100 * Math.min(1, samples / BLEND_SAMPLES)), "bedwars duel baseline"));
        out.add(String.format("§6[ml] §ecalibration: brier §f%.3f§7, ece §f%.3f§7, platt a=§f%.2f§7 b=§f%.2f§7",
                brier, ece(), calA, calB));
        String[] names = {"bias", "myHp", "theirHp", "hpDiff", "gearDiff", "closeness", "blocks", "gapple", "buffed",
                "mateNear", "theirMate", "voidMine", "voidTheirs", "hitsTaken", "combo", "theirArmor", "myArmor", "weapon",
                "theirSkill", "form", "tilt", "blockIn", "myArmourPts", "theirArmourPts", "myPotions", "theirPotions",
                "hunger", "ping", "height", "theirBlocks"};
        StringBuilder sb = new StringBuilder("§7weights:");
        for (int i = 0; i < Math.min(N, names.length); i++) sb.append(String.format(" %s=%.2f", names[i], W[i]));
        out.add(sb.toString());
        return out;
    }

    public static void reset() {
        resetToPrior();
        samples = 0;
        accuracy = 0.5;
        lossEma = 0.7;
        dirty = true;
        save();
    }

    // ------------------------------------------------------------------ helpers

    private static boolean teammateWithin(BotContext ctx, Player around, double r) {
        for (Player p : around.getWorld().getPlayers()) {
            if (p == around || p == ctx.player) continue;
            if (p.getGameMode() == net.h2020.minestom.ai.compat.GameMode.SPECTATOR) continue;
            if (p.getLocation().distanceSquared(around.getLocation()) > r * r) continue;
            // teammates share a scoreboard team in the game modules; use the bot's own team list instead
            if (isTeammate(ctx, around, p)) return true;
        }
        return false;
    }

    private static boolean isTeammate(BotContext ctx, Player a, Player b) {
        net.h2020.minestom.ai.api.game.GameManager gm = net.h2020.minestom.ai.api.H2020.find(net.h2020.minestom.ai.api.game.GameManager.class);
        net.h2020.minestom.ai.api.game.Game g = gm == null ? null : gm.gameOf(a);
        if (g == null) return false;
        net.h2020.minestom.ai.api.game.GameTeam ta = g.teamOf(a), tb = g.teamOf(b);
        return ta != null && ta == tb;
    }

    private static boolean voidAround(WorldView wv, int x, int y, int z, int r) {
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (dx == 0 && dz == 0) continue;
            if (wv.passable(x + dx, y, z + dz) && wv.voidBelow(x + dx, y, z + dz, 20)) return true;
        }
        return false;
    }

    /**
     * What the bot thinks of the opponent from what it has seen: gear on the body, the weapon in hand, how fast they
     * click (the sound/animations go around), and how far they have been hitting from. 0..1.
     */
    private static double perceivedSkill(Player target, Sighting s) {
        if (target == null) return 0.5;
        double armour = s == null ? 0 : s.armorSeen;
        double weapon = s == null ? 1 : s.weaponSeen;
        double cps = net.h2020.minestom.ai.perception.PlayerStats.cps(target);
        double reach = net.h2020.minestom.ai.perception.PlayerStats.recentReach(target);
        double skill = 0.15
                + 0.30 * clamp01(armour / 9.0)
                + 0.25 * clamp01((weapon - 1) / 7.0)
                + 0.20 * clamp01((cps - 4) / 10.0)
                + 0.10 * clamp01((reach - 2.6) / 1.0);
        return clamp01(skill);
    }

    private static double sigmoid(double z) {
        if (z < -30) return 0;
        if (z > 30) return 1;
        return 1.0 / (1.0 + Math.exp(-z));
    }

    private static double clamp01(double v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }

    private static double clampAbs(double v, double lim) { return v < -lim ? -lim : (v > lim ? lim : v); }

    private static int floor(double d) { int i = (int) d; return d < i ? i - 1 : i; }
}
