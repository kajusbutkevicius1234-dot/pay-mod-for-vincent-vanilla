package dev.paypop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.regex.Pattern;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

public class PayPop implements ClientModInitializer {
    enum Fx { SPARKS, BUBBLES, FOUNTAIN, RAIN, BILLS, RINGS, SPIRAL, FIREWORKS, BEAMS, VORTEX, EVERYTHING }
    // lowest amount, name, title, colour, effect, particles, duration in ms
    record Tier(double min, String name, String title, int rgb, Fx fx, int n, int ms) {}
    static final Tier[] TIERS = {
        new Tier(0,     "1k",   "PAYMENT",        0x55FF55, Fx.SPARKS,     12, 2000),
        new Tier(1e4,   "10k",  "POCKET MONEY",   0x99FF66, Fx.BUBBLES,    20, 2200),
        new Tier(1e5,   "100k", "NICE ONE",       0x66FFCC, Fx.FOUNTAIN,   30, 2400),
        new Tier(5e5,   "500k", "HALF A MIL",     0x55DDFF, Fx.RINGS,       3, 2500),
        new Tier(1e6,   "1m",   "MILLION",        0x55AAFF, Fx.RAIN,       45, 2700),
        new Tier(5e6,   "5m",   "STACKING",       0x8888FF, Fx.SPIRAL,     60, 2900),
        new Tier(1e7,   "10m",  "CASH FLOW",      0x66DD66, Fx.BILLS,      25, 3100),
        new Tier(2.5e7, "25m",  "LOADED",         0xFFEE66, Fx.FOUNTAIN,   90, 3300),
        new Tier(5e7,   "50m",  "BIG MONEY",      0xFFD700, Fx.FIREWORKS,   4, 3800),
        new Tier(1e8,   "100m", "HIGH ROLLER",    0xFFBB00, Fx.BEAMS,      12, 4000),
        new Tier(2.5e8, "250m", "TYCOON",         0xFF9900, Fx.BILLS,      70, 4200),
        new Tier(5e8,   "500m", "HUGE PAY",       0xFF7700, Fx.FIREWORKS,   7, 4500),
        new Tier(1e9,   "1b",   "BILLIONAIRE",    0xFF55FF, Fx.VORTEX,    160, 5000),
        new Tier(1e10,  "10b",  "EMPIRE",         0xBB55FF, Fx.BEAMS,      24, 5400),
        new Tier(5e10,  "50b",  "MONEY STORM",    0x55FFFF, Fx.RAIN,      300, 5800),
        new Tier(1e11,  "100b", "UNTOUCHABLE",    0xFFFFFF, Fx.SPIRAL,    250, 6200),
        new Tier(5e11,  "500b", "ALMOST A TRILL", 0xFF4488, Fx.FIREWORKS,  12, 6600),
        new Tier(1e12,  "1t",   "TRILLION DROP",  0xFF3333, Fx.EVERYTHING, 220, 8000),
    };

    private record Pay(double amount, Tier tier) {}
    private final ArrayDeque<Pay> queue = new ArrayDeque<>();
    private Pay current;
    private long start;
    private List<Pattern> patterns;

    @Override
    public void onInitializeClient() {
        patterns = loadPatterns();
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            double v = PayParser.parse(message.getString(), patterns);
            if (v > 0) add(v);
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("paypop", "popup"), this::draw);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> {
            var root = ClientCommandManager.literal("paytest");
            for (Tier t : TIERS) {
                double v = t.min() == 0 ? 1e3 : t.min();
                root.then(ClientCommandManager.literal(t.name()).executes(c -> { add(v); return 1; }));
            }
            root.then(ClientCommandManager.literal("all").executes(c -> {
                for (Tier t : TIERS) add(t.min() == 0 ? 1e3 : t.min());
                return 1;
            }));
            dispatcher.register(root);
        });
    }

    /** config/paypop.txt: one regex per line, {amount} marks the money. */
    private static List<Pattern> loadPatterns() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("paypop.txt");
        try {
            if (!Files.exists(file)) Files.write(file, PayParser.DEFAULTS);
            return PayParser.compile(Files.readAllLines(file).stream().filter(s -> !s.isBlank()).toList());
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[PayPop] bad config, using defaults: " + e.getMessage());
            return PayParser.compile(PayParser.DEFAULTS);
        }
    }

    private void add(double amount) {
        Tier tier = TIERS[0];
        for (Tier t : TIERS) if (amount >= t.min()) tier = t;
        if (queue.size() < 20) queue.add(new Pay(amount, tier));
    }

    private static String money(double v) {
        String[] units = {"", "K", "M", "B", "T"};
        int i = 0;
        while (v >= 1000 && i < 4) { v /= 1000; i++; }
        return "$" + new java.text.DecimalFormat("#,##0.##").format(v) + units[i];
    }

    private void draw(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (current == null) {
            current = queue.poll();
            if (current == null) return;
            start = System.currentTimeMillis();
            var sound = current.amount() >= 1e9 ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE
                : current.amount() >= 5e7 ? SoundEvents.PLAYER_LEVELUP : SoundEvents.EXPERIENCE_ORB_PICKUP;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(sound, 1f, 1f));
        }
        Tier t = current.tier();
        float age = System.currentTimeMillis() - start;
        float life = age / t.ms();
        if (life >= 1) { current = null; return; }

        int w = g.guiWidth(), h = g.guiHeight();
        float fade = Math.min(1f, (1 - life) * 4);
        int alpha = Math.max(5, (int) (255 * fade)) << 24;
        boolean crazy = current.amount() >= 1e12;
        int rgb = crazy ? java.awt.Color.HSBtoRGB(age / 800f, 0.8f, 1f) & 0xFFFFFF : t.rgb();

        // screen edge glow for 500M and up
        if (current.amount() >= 5e8) {
            for (int i = 0; i < 6; i++) {
                int c = ((int) (60 * fade * (6 - i) / 6) << 24) | rgb;
                g.fill(0, i * 4, w, i * 4 + 4, c);
                g.fill(0, h - i * 4 - 4, w, h - i * 4, c);
            }
        }
        if (t.fx() == Fx.EVERYTHING) {
            for (Fx fx : new Fx[]{Fx.BEAMS, Fx.RINGS, Fx.RAIN, Fx.VORTEX, Fx.FIREWORKS, Fx.BILLS})
                effect(g, fx, fx == Fx.FIREWORKS ? 10 : fx == Fx.BEAMS ? 24 : t.n(), age, alpha, rgb, true);
        } else {
            effect(g, t.fx(), t.n(), age, alpha, rgb, false);
        }
        // title and amount pop in, with shake for 1B and up
        float pop = Math.min(1f, age / 250f);
        float shake = current.amount() >= 1e9 && age < 1200 ? (float) Math.sin(age / 18f) * 4 : 0;
        float scale = (1.2f + Math.min(2.8f, (float) Math.log10(Math.max(1, current.amount() / 1000)) * 0.3f))
            * (pop + 0.3f * (float) Math.sin(pop * Math.PI));
        g.pose().pushMatrix();
        g.pose().translate(w / 2f + shake, h / 3f);
        g.pose().scale(scale, scale);
        g.drawCenteredString(mc.font, t.title(), 0, -11, alpha | 0xFFFFFF);
        g.drawCenteredString(mc.font, money(current.amount()), 0, 1, alpha | rgb);
        g.pose().popMatrix();
    }

    private static void dot(GuiGraphics g, double x, double y, int w, int h, int colour) {
        g.fill((int) x, (int) y, (int) x + w, (int) y + h, colour);
    }

    private void effect(GuiGraphics g, Fx fx, int n, float age, int alpha, int rgb, boolean rainbow) {
        int w = g.guiWidth(), h = g.guiHeight();
        double cx = w / 2.0, cy = h / 3.0, sec = age / 1000.0;
        for (int i = 0; i < n; i++) {
            double r = (i * 0.6180339) % 1, r2 = (i * 0.7548776) % 1, angle = r * Math.PI * 2;
            int c = alpha | (rainbow ? java.awt.Color.HSBtoRGB((float) (r + sec), 0.8f, 1f) & 0xFFFFFF : rgb);
            int size = 2 + i % 3;
            switch (fx) {
                case SPARKS -> { // burst outwards
                    double d = sec * (40 + 80 * r2);
                    dot(g, cx + Math.cos(angle) * d, cy + Math.sin(angle) * d, 2, 2, c);
                }
                case BUBBLES -> // float up
                    dot(g, r * w + Math.sin(sec * 3 + i) * 8, h - sec * (50 + 90 * r2), size + 1, size + 1, c);
                case FOUNTAIN -> { // shoot up from the bottom and fall
                    double t = (sec + r2 * 1.2) % 1.6;
                    dot(g, cx + (r - 0.5) * w * 0.7 * t, h - h * 1.3 * t + h * 0.85 * t * t, size, size, c);
                }
                case RAIN -> dot(g, r * w, ((sec / (0.9 + r2) + r2) % 1) * (h + 20) - 10, size, size + 2, c);
                case BILLS -> { // fluttering banknotes
                    double y = ((sec / (1.6 + r2) + r2) % 1) * (h + 20) - 10;
                    int bw = 2 + (int) (Math.abs(Math.sin(sec * 4 + i)) * 10);
                    double x = r * w + Math.sin(sec * 2 + i) * 20;
                    dot(g, x, y, bw, 6, alpha | 0x2E8B3A);
                    dot(g, x + bw / 2 - 1, y + 2, 2, 2, alpha | 0xB8F5B0);
                }
                case RINGS -> { // shockwaves
                    double d = ((sec * 0.8 + (double) i / n) % 1) * w * 0.45;
                    for (int k = 0; k < 90; k++)
                        dot(g, cx + Math.cos(k * Math.PI / 45) * d, cy + Math.sin(k * Math.PI / 45) * d, 2, 2, c);
                }
                case SPIRAL -> {
                    double a = i * 0.35 + sec * 3, d = 15 + i * (w * 0.45 / n);
                    dot(g, cx + Math.cos(a) * d, cy + Math.sin(a) * d * 0.6, size, size, c);
                }
                case FIREWORKS -> {
                    double t = (sec + i * 0.37) % 1.4;
                    double x = w * (0.1 + 0.8 * r), y = h * (0.15 + 0.5 * r2);
                    int fc = alpha | (java.awt.Color.HSBtoRGB((float) r, 0.7f, 1f) & 0xFFFFFF);
                    for (int k = 0; k < 24; k++)
                        dot(g, x + Math.cos(k * Math.PI / 12) * t * 55, y + Math.sin(k * Math.PI / 12) * t * 55 + t * t * 20, 2, 2, fc);
                }
                case BEAMS -> { // rotating light rays
                    g.pose().pushMatrix();
                    g.pose().translate((float) cx, (float) cy);
                    g.pose().rotate((float) (Math.PI * 2 * i / n + sec * 0.6));
                    g.fill(30, -2, w, 2, (c & 0xFFFFFF) | ((alpha >>> 24) / 4 << 24));
                    g.pose().popMatrix();
                }
                case VORTEX -> { // sucked into the middle
                    double t = (sec * 0.5 + r2) % 1, d = (1 - t) * w * 0.6, a = angle + t * 8;
                    dot(g, cx + Math.cos(a) * d, cy + Math.sin(a) * d, size, size, c);
                }
                default -> {}
            }
        }
    }
}
