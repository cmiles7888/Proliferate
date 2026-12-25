// Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The Deck Builder asked for everything at once while nothing is worked out yet: the page getting ready, two builds, a suggestion and a swap.
 * On Dec 24, 2026 two of them waited for each other for ever. java ... mtgar.bridge.BuilderStartTests BRIDGE_DIR [rounds]
 */
final class BuilderStartTests {
    private BuilderStartTests() {}
    private static BracketAnalyzer.Data data;

    private static JsonObject o(String s) { return JsonParser.parseString(s.replace('\'', '"')).getAsJsonObject(); }

    /** As right after the start: the card list is there, nothing else. */
    private static void forget() throws Exception {
        for (String n : List.of("STYLE", "HITS", "WANTS", "RARE")) { Field f = BuilderPool.class.getDeclaredField(n); f.setAccessible(true); ((Map<?, ?>) f.get(null)).clear(); }
        for (String n : List.of("known", "asks", "usual", "types")) { Field f = BuilderPool.class.getDeclaredField(n); f.setAccessible(true); f.set(null, null); }
    }

    public static void main(String[] a) throws Exception {
        int rounds = a.length > 1 ? Integer.parseInt(a[1]) : 6;
        LiveTests.bridge = java.nio.file.Path.of(a[0]);
        LiveGame.initForge();
        data = OptimizerTests.data();
        BuilderPool.cards();
        for (int r = 1; r <= rounds; r++) {
            forget();
            List<Runnable> all = List.of(BuilderPool::warm,
                    () -> answer("build", "{'commander':'Krenko, Mob Boss','style':'tokens'}"),
                    () -> answer("build", "{'commander':'Meren of Clan Nel Toth'}"),
                    () -> answer("suggest", "{'colours':'BG'}"),
                    () -> answer("swap", "{'commander':'Krenko, Mob Boss','out':'Sol Ring','deck':{'Sol Ring':1}}"));
            CountDownLatch go = new CountDownLatch(1), done = new CountDownLatch(all.size());
            int late = r;
            for (int i = 0; i < all.size(); i++) {
                Runnable x = all.get(i);
                int wait = i * (late * 37 % 400);   // each round meets the getting ready at another moment
                Thread t = new Thread(() -> { try { go.await(); Thread.sleep(wait); x.run(); done.countDown(); } catch (Throwable e) { e.printStackTrace(); } }, "start-" + i);
                t.setDaemon(true);
                t.start();
            }
            long t0 = System.nanoTime();
            go.countDown();
            boolean good = done.await(40, TimeUnit.SECONDS);
            long[] stuck = ManagementFactory.getThreadMXBean().findDeadlockedThreads();
            System.out.println("round " + r + ": " + (good ? "all answered" : done.getCount() + " never answered") + " after " + (System.nanoTime() - t0) / 1000000 + " ms");
            if (!good || stuck != null) {
                if (stuck != null) for (ThreadInfo i : ManagementFactory.getThreadMXBean().getThreadInfo(stuck, 6)) System.out.print(i);
                System.out.println("SOME FAILED");
                System.exit(1);
            }
        }
        System.out.println("ALL PASSED");
        System.exit(0);
    }

    private static void answer(String route, String q) {
        JsonObject r = BuilderApi.call(route, o(q), data);
        if (r == null || r.has("error") && r.get("error").getAsString().startsWith("Something went wrong")) throw new IllegalStateException(route + " " + q + ": " + r);
    }
}
