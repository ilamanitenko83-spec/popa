package visuals;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class World {
    private record Stamp(Vec3 pos, long time) { }
    private static final ArrayDeque<Stamp> jumps = new ArrayDeque<>(), trail = new ArrayDeque<>();
    private static boolean wasGround = true;

    static Vec3 cam = Vec3.ZERO, right = new Vec3(1, 0, 0), up = new Vec3(0, 1, 0);
    /** плотные цвета и прибавляющееся к картинке свечение */
    static final Batch solid = new Batch(), glow = new Batch();

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            var p = mc.player;
            if (p == null) { jumps.clear(); trail.clear(); motes.clear(); espTarget = null; smooth = null; return; }
            long now = System.currentTimeMillis();
            if (wasGround && !p.onGround() && p.getY() > p.yOld) jumps.add(new Stamp(new Vec3(p.xOld, p.yOld, p.zOld), now));
            wasGround = p.onGround();
            trail.add(new Stamp(p.position(), now));
            long life = (long) (Visuals.m("Trails").get("Length") * 1000);
            while (!trail.isEmpty() && now - trail.peek().time > life) trail.poll();
            while (!jumps.isEmpty() && now - jumps.peek().time > 3000) jumps.poll();
        });
        WorldRenderEvents.BLOCK_OUTLINE.register((ctx, outline) -> !Visuals.on("BlockOverlay"));
        WorldRenderEvents.AFTER_TRANSLUCENT.register(World::render);
    }

    // ---------- кирпичики ----------

    static void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb1, int argb2) { solid.quad(a, b, c, d, argb1, argb1, argb2, argb2); }

    static Vec3 ring(Vec3 c, double r, double angle) { return c.add(Math.cos(angle) * r, 0, Math.sin(angle) * r); }

    /** точка в плоскости экрана */
    static Vec3 flat(Vec3 c, double x, double y) {
        return new Vec3(c.x + right.x * x + up.x * y, c.y + right.y * x + up.y * y, c.z + right.z * x + up.z * y);
    }

    private static Vec3[] pts = new Vec3[256];
    private static double[] wid = new double[256];
    private static int[] cols = new int[256];
    private static int count;

    /** ломаная копится точками, а затем рисуется одной лентой без швов на стыках */
    static void point(Vec3 p, double width, int argb) {
        if (count == pts.length) {
            pts = java.util.Arrays.copyOf(pts, count * 2);
            wid = java.util.Arrays.copyOf(wid, count * 2);
            cols = java.util.Arrays.copyOf(cols, count * 2);
        }
        pts[count] = p; wid[count] = width; cols[count++] = argb;
    }

    /** неон: светлая сердцевина и мягкий ореол, лента всегда лицом к камере */
    static void stroke(boolean closed) {
        int n = count;
        count = 0;
        if (n < 2) return;
        Vec3[] side = new Vec3[n];
        Vec3 last = right;
        for (int i = 0; i < n; i++) {
            Vec3 a = pts[i > 0 ? i - 1 : closed ? n - 1 : 0], b = pts[i < n - 1 ? i + 1 : closed ? 0 : n - 1];
            Vec3 s = b.subtract(a).cross(cam.subtract(pts[i]));
            double len = s.length();
            side[i] = last = len < 1e-6 ? last : s.scale(1 / len);
        }
        double spread = 4.5 * (0.6 + halo());
        for (int i = 0; i < (closed ? n : n - 1); i++) {
            int j = (i + 1) % n, ca = cols[i], cb = cols[j];
            Vec3 a = pts[i], b = pts[j], ia = side[i].scale(wid[i]), ib = side[j].scale(wid[j]), oa = ia.scale(spread), ob = ib.scale(spread);
            int ha = Draw.fade(ca, 0.45f * halo()), hb = Draw.fade(cb, 0.45f * halo()), qa = Draw.fade(ha, 0.3f), qb = Draw.fade(hb, 0.3f);
            for (int s = -1; s <= 1; s += 2) { // ореол в две ступени: ярче у линии, дальше быстро тает
                Vec3 ma = a.add(oa.scale(s * 0.45)), mb = b.add(ob.scale(s * 0.45));
                glow.quad(a, b, mb, ma, ha, hb, qb, qa);
                glow.quad(ma, mb, b.add(ob.scale(s)), a.add(oa.scale(s)), qa, qb, cb & 0xFFFFFF, ca & 0xFFFFFF);
            }
            int wa = Draw.mix(ca, ca & 0xFF000000 | 0xFFFFFF, 0.18f), wb = Draw.mix(cb, cb & 0xFF000000 | 0xFFFFFF, 0.18f);
            solid.quad(a.subtract(ia), b.subtract(ib), b.add(ib), a.add(ia), wa, wb, wb, wa);
        }
    }

    /** отдельный прямой отрезок */
    static void neon(Vec3 a, Vec3 b, double w, int ca, int cb) {
        point(a, w, ca);
        point(b, w, cb);
        stroke(false);
    }

    private static float halo() { return Visuals.m("Theme").get("Glow"); }

    /** светящийся шарик */
    static void orb(Vec3 c, double r, int argb) {
        int n = 10, edge = argb & 0xFFFFFF, core = Draw.mix(argb, argb & 0xFF000000 | 0xFFFFFF, 0.5f);
        Vec3 last = flat(c, r, 0), small = flat(c, r * 0.45, 0);
        for (int i = 1; i <= n; i++) {
            double a = i * Math.PI * 2 / n, x = Math.cos(a), y = Math.sin(a);
            Vec3 next = flat(c, x * r, y * r), near = flat(c, x * r * 0.45, y * r * 0.45);
            glow.quad(c, c, next, last, Draw.fade(argb, 0.6f), Draw.fade(argb, 0.6f), edge, edge);
            solid.quad(c, c, near, small, core, core, edge, edge);
            last = next; small = near;
        }
    }

    /** четырёхлучевая звезда-блик */
    static void sparkle(Vec3 c, double r, double turn, int argb) {
        int core = Draw.mix(argb, argb & 0xFF000000 | 0xFFFFFF, 0.55f), edge = argb & 0xFFFFFF;
        for (int i = 0; i < 4; i++) {
            double a = turn + i * Math.PI / 2, s = r * 0.16;
            Vec3 tip = flat(c, Math.cos(a) * r, Math.sin(a) * r);
            Vec3 l = flat(c, Math.cos(a + Math.PI / 4) * s, Math.sin(a + Math.PI / 4) * s), q = flat(c, Math.cos(a - Math.PI / 4) * s, Math.sin(a - Math.PI / 4) * s);
            solid.quad(c, l, tip, q, core, core, Draw.fade(argb, 0.3f), core);
        }
        glowDisc(c, r * 0.9, Draw.fade(argb, 0.35f), edge);
    }

    private static void glowDisc(Vec3 c, double r, int inner, int outer) {
        Vec3 last = flat(c, r, 0);
        for (int i = 1; i <= 12; i++) {
            double a = i * Math.PI / 6;
            Vec3 next = flat(c, Math.cos(a) * r, Math.sin(a) * r);
            glow.quad(c, c, next, last, inner, inner, outer, outer);
            last = next;
        }
    }

    /** плоское кольцо на земле с ореолом в обе стороны */
    private static void circle(Vec3 c, double r, double width, float alpha, Module m, double shift) {
        int n = 64;
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n, b = (i + 1) * Math.PI * 2 / n;
            int ca = Draw.alpha(m.rgb(shift + (double) i / n), alpha), cb = Draw.alpha(m.rgb(shift + (double) (i + 1) / n), alpha);
            Vec3 ma = ring(c, r, a), mb = ring(c, r, b);
            Vec3 oa = ring(c, r + width, a), ob = ring(c, r + width, b), ia = ring(c, Math.max(0, r - width * 1.6), a), ib = ring(c, Math.max(0, r - width * 1.6), b);
            solid.quad(ma, mb, ob, oa, Draw.fade(ca, 0.8f), Draw.fade(cb, 0.8f), cb & 0xFFFFFF, ca & 0xFFFFFF);
            solid.quad(ma, mb, ib, ia, Draw.fade(ca, 0.8f), Draw.fade(cb, 0.8f), cb & 0xFFFFFF, ca & 0xFFFFFF);
            glow.quad(ma, mb, ib, ia, Draw.fade(ca, 0.45f), Draw.fade(cb, 0.45f), cb & 0xFFFFFF, ca & 0xFFFFFF);
            glow.quad(ma, mb, ob, oa, Draw.fade(ca, 0.45f), Draw.fade(cb, 0.45f), cb & 0xFFFFFF, ca & 0xFFFFFF);
        }
    }

    /** магический круг: два кольца, две фигуры и бегущие засечки */
    static void rune(Vec3 c, double r, double turn, float alpha, Module m) {
        for (int k = 0; k < 2; k++) {
            double rr = k == 0 ? r : r * 0.8;
            for (int i = 0; i < 56; i++) point(ring(c, rr, i * Math.PI / 28), 0.011, Draw.alpha(m.rgb(i / 56.0), alpha));
            stroke(true);
            for (int i = 0; i < 3; i++) {
                double a = turn + k * Math.PI / 3 + i * Math.PI * 2 / 3, b = a + Math.PI * 2 / 3;
                neon(ring(c, r * 0.8, a), ring(c, r * 0.8, b), 0.011, Draw.alpha(m.rgb(i / 3.0), alpha), Draw.alpha(m.rgb((i + 1) / 3.0), alpha));
            }
        }
        for (int i = 0; i < 12; i++) {
            double a = -turn * 0.6 + i * Math.PI / 6;
            int col = Draw.alpha(m.rgb(i / 12.0), alpha);
            neon(ring(c, r * 0.84, a), ring(c, r * (i % 3 == 0 ? 0.97 : 0.91), a), 0.014, col, col);
        }
    }

    /** рёбра коробки; part меньше половины оставляет только уголки */
    private static void box(AABB b, double w, double part, Module m, float alpha) {
        Vec3[] v = new Vec3[8];
        for (int i = 0; i < 8; i++) v[i] = new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
        for (int i = 0; i < 8; i++) for (int bit = 1; bit < 8; bit <<= 1) {
            if ((i & bit) != 0) continue;
            int j = i | bit;
            int ci = tone(m, i, alpha), cj = tone(m, j, alpha);
            if (part >= 0.5) neon(v[i], v[j], w, ci, cj);
            else {
                neon(v[i], v[i].lerp(v[j], part), w, ci, ci);
                neon(v[j], v[j].lerp(v[i], part), w, cj, cj);
            }
        }
    }

    /** цвет вершины: переливается снизу вверх и вокруг */
    private static int tone(Module m, int corner, float alpha) {
        return Draw.alpha(m.rgb(((corner & 2) != 0 ? 0.35 : 0) + ((corner & 1) + (corner >> 2)) * 0.12), alpha);
    }

    private static void fill(AABB b, float alpha, Module m) {
        if (alpha <= 0.004f) return;
        Vec3[] v = new Vec3[8];
        int[] c = new int[8];
        for (int i = 0; i < 8; i++) {
            v[i] = new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
            c[i] = tone(m, i, alpha);
        }
        int[][] faces = {{0, 1, 5, 4}, {2, 3, 7, 6}, {0, 1, 3, 2}, {4, 5, 7, 6}, {0, 4, 6, 2}, {1, 5, 7, 3}};
        for (int[] f : faces) solid.quad(v[f[0]], v[f[1]], v[f[2]], v[f[3]], c[f[0]], c[f[1]], c[f[2]], c[f[3]]);
    }

    private static AABB smooth;

    private static AABB lerp(AABB a, AABB b, double t) {
        return new AABB(a.minX + (b.minX - a.minX) * t, a.minY + (b.minY - a.minY) * t, a.minZ + (b.minZ - a.minZ) * t,
                a.maxX + (b.maxX - a.maxX) * t, a.maxY + (b.maxY - a.maxY) * t, a.maxZ + (b.maxZ - a.maxZ) * t);
    }

    // ---------- кадр ----------

    private static void render(WorldRenderContext ctx) {
        Draw.frame();
        Minecraft mc = Minecraft.getInstance();
        PoseStack pose = ctx.matrixStack();
        if (mc.player == null || pose == null || !(ctx.consumers() instanceof MultiBufferSource.BufferSource buffers)) return;
        float delta = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        long now = System.currentTimeMillis();
        cam = ctx.camera().getPosition();
        var rv = ctx.camera().rotation().transform(new org.joml.Vector3f(1, 0, 0));
        var uv = ctx.camera().rotation().transform(new org.joml.Vector3f(0, 1, 0));
        right = new Vec3(rv.x, rv.y, rv.z);
        up = new Vec3(uv.x, uv.y, uv.z);
        boolean third = !mc.options.getCameraType().isFirstPerson();

        if (Visuals.on("JumpCircles")) jumpCircles(now);
        if (Visuals.on("Trails") && third) trail(mc.player.getPosition(delta), now);
        if (Visuals.on("ChinaHat") && third) hat(mc.player.getPosition(delta).add(0, mc.player.getBbHeight() + 0.05, 0));
        if (Visuals.on("Wings") && third) wings(mc, delta);
        if (Visuals.on("Ambience")) ambience(mc.player.getPosition(delta), now); else motes.clear();
        esp(mc, delta, now);
        if (Visuals.on("BlockOverlay") && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            var pos = hit.getBlockPos();
            var shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
            Module m = Visuals.m("BlockOverlay");
            if (!shape.isEmpty()) {
                AABB target = shape.bounds().move(pos).inflate(0.004);
                // плавный переезд обводки между блоками
                smooth = smooth == null || smooth.getCenter().distanceTo(target.getCenter()) > 6 ? target : lerp(smooth, target, 1 - Math.exp(-20 * Draw.dt));
                box(smooth, 0.006 * m.get("Width"), 1, m, 1);
                fill(smooth, m.get("Fill"), m);
            }
        }
        if (Visuals.on("Hitboxes")) {
            Module m = Visuals.m("Hitboxes");
            for (var e : mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(16))) {
                if (!(e instanceof LivingEntity living) || e.isInvisible() || !mc.player.hasLineOfSight(living)) continue;
                AABB b = e.getBoundingBox().move(e.getPosition(delta).subtract(e.position()));
                box(b, 0.006 * m.get("Width"), m.pick("Style").equals("Corners") ? 0.22 : 1, m, 1);
                fill(b, m.get("Fill"), m);
            }
        }
        Extras.world(mc, delta);
        if (Visuals.on("Waypoints")) Waypoints.beams();

        var mat = pose.last().pose();
        solid.draw(mat, false);
        glow.draw(mat, true);
        // текст идёт последним, чтобы свечение его не закрывало
        Extras.labels(mc, ctx, pose, buffers, delta);
        if (Visuals.on("Waypoints")) Waypoints.labels(mc, ctx, pose, buffers);
        buffers.endBatch();
    }

    private static void jumpCircles(long now) {
        Module m = Visuals.m("JumpCircles");
        for (Stamp s : jumps) {
            float age = (now - s.time) / (1000f * m.get("Time"));
            if (age >= 1) continue;
            float out = 1 - (1 - age) * (1 - age) * (1 - age), left = (1 - age) * (1 - age * 0.3f);
            double r = out * m.get("Radius"), w = m.get("Width");
            Vec3 c = s.pos.add(0, 0.03, 0);
            switch (m.pick("Style")) {
                case "Wave" -> {
                    for (int k = 0; k < 3; k++) {
                        float t = Draw.clamp(age * 1.4f - k * 0.18f);
                        if (t > 0 && t < 1) circle(c, (1 - (1 - t) * (1 - t)) * m.get("Radius"), w * 0.7, (1 - t) * 0.9f, m, k * 0.2);
                    }
                }
                case "Rune" -> rune(c, r, age * 2.5, Math.min(1, left * 1.6f), m);
                default -> {
                    circle(c, r, w, left, m, age);
                    // лёгкая стенка света по краю
                    for (int i = 0; i < 48; i++) {
                        double a = i * Math.PI / 24, b = (i + 1) * Math.PI / 24;
                        int col = Draw.alpha(m.rgb(age + i / 48.0), left * 0.3f);
                        Vec3 p = ring(c, r, a), q = ring(c, r, b);
                        glow.quad(p, q, q.add(0, 0.35 * left, 0), p.add(0, 0.35 * left, 0), col, col, col & 0xFFFFFF, col & 0xFFFFFF);
                    }
                }
            }
        }
    }

    private static void trail(Vec3 head, long now) {
        Module m = Visuals.m("Trails");
        double life = m.get("Length") * 1000, tall = m.get("Height");
        Vec3 prev = null;
        int before = 0;
        List<Stamp> list = new ArrayList<>(trail);
        list.add(new Stamp(head, now)); // конец следа приклеен к игроку и не отстаёт на тик
        for (Stamp s : list) {
            float fresh = Draw.clamp((float) (1 - (now - s.time) / life));
            // гасим возле тела, чтобы лента не проходила сквозь модель
            float near = Draw.clamp((float) (s.pos.distanceTo(head) - 0.25) / 0.6f);
            int col = Draw.alpha(m.rgb(s.time / 1500.0 % 1), fresh * near);
            if (prev != null && prev.distanceTo(s.pos) < 3 && prev.distanceTo(s.pos) > 1e-3) {
                Vec3 p = prev.add(0, 0.05, 0), q = s.pos.add(0, 0.05, 0), top = new Vec3(0, tall, 0), mid = new Vec3(0, tall / 2, 0);
                int a = Draw.fade(before, 0.5f), b = Draw.fade(col, 0.5f), a2 = Draw.fade(before, 0.12f), b2 = Draw.fade(col, 0.12f);
                solid.quad(p, q, q.add(mid), p.add(mid), a, b, b2, a2);
                solid.quad(p.add(mid), q.add(mid), q.add(top), p.add(top), a2, b2, b, a);
            }
            prev = s.pos;
            before = col;
        }
        for (double y : new double[]{0.05, 0.05 + tall}) { // светящиеся кромки ленты
            prev = null;
            for (Stamp s : list) {
                if (prev != null && prev.distanceTo(s.pos) < 1e-3) continue;
                if (prev != null && prev.distanceTo(s.pos) > 3) stroke(false);
                float fresh = Draw.clamp((float) (1 - (now - s.time) / life)), near = Draw.clamp((float) (s.pos.distanceTo(head) - 0.25) / 0.6f);
                point(s.pos.add(0, y, 0), 0.016, Draw.alpha(m.rgb(s.time / 1500.0 % 1), fresh * near));
                prev = s.pos;
            }
            stroke(false);
        }
    }

    private static void hat(Vec3 base) {
        Module m = Visuals.m("ChinaHat");
        double r = m.get("Size"), tall = m.get("Tall");
        Vec3 tip = base.add(0, tall, 0);
        int n = 48;
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n, b = (i + 1) * Math.PI * 2 / n;
            int ca = m.rgb((double) i / n), cb = m.rgb((double) (i + 1) / n);
            Vec3 p = ring(base, r, a), q = ring(base, r, b);
            solid.quad(tip, tip, q, p, Draw.alpha(ca, 0.75f), Draw.alpha(ca, 0.75f), Draw.alpha(cb, 0.35f), Draw.alpha(ca, 0.35f));
            if (i % 6 == 0) glow.quad(tip, tip, ring(base, r, a + 0.03), ring(base, r, a - 0.03), Draw.alpha(ca, 0.7f), Draw.alpha(ca, 0.7f), Draw.alpha(ca, 0.2f), Draw.alpha(ca, 0.2f));
        }
        for (int i = 0; i < n; i++) point(ring(base, r, i * Math.PI * 2 / n), 0.013, Draw.alpha(m.rgb((double) i / n), 1));
        stroke(true);
    }

    private static void wings(Minecraft mc, float delta) {
        Module m = Visuals.m("Wings");
        var p = mc.player;
        double yaw = Math.toRadians(p.yBodyRotO + wrap(p.yBodyRot - p.yBodyRotO) * delta), size = m.get("Size");
        double time = System.currentTimeMillis() % 1_000_000 / 1000.0 * m.get("Speed");
        // в воздухе крылья раскрыты и машут чаще
        double open = 0.72 + 0.22 * Math.sin(time * (p.onGround() ? 2 : 6)) + (p.onGround() ? 0 : 0.2);
        Vec3 back = new Vec3(Math.sin(yaw), 0, -Math.cos(yaw)), side = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        Vec3 root = p.getPosition(delta).add(back.scale(0.17)).add(0, p.getBbHeight() * 0.72, 0);
        double[] len = {1.15, 1.25, 1.15, 0.98, 0.78, 0.56}, lift = {0.85, 0.5, 0.18, -0.14, -0.46, -0.8};
        for (int s = -1; s <= 1; s += 2) {
            Vec3 dir = side.scale(s * Math.sin(open * 1.5)).add(back.scale(Math.cos(open * 1.5)));
            Vec3 from = root.add(side.scale(s * 0.08)), last = null, lastMid = null;
            Vec3[] edge = new Vec3[len.length];
            for (int i = 0; i < len.length; i++) {
                double l = len[i] * size, a = lift[i] + 0.12 * Math.sin(time * 2 - i * 0.5);
                Vec3 mid = from.add(dir.scale(Math.cos(a) * l * 0.55)).add(0, Math.sin(a) * l * 0.55 + 0.1 * size, 0);
                Vec3 tip = from.add(dir.scale(Math.cos(a) * l)).add(0, Math.sin(a) * l, 0);
                int root0 = Draw.alpha(m.rgb(0), 0.25f), c1 = Draw.alpha(m.rgb(0.2 + i * 0.06), 0.9f), c2 = Draw.alpha(m.rgb(0.45 + i * 0.06), 0.75f);
                point(from, 0.004, root0);
                point(from.lerp(mid, 0.5), 0.008, Draw.fade(c1, 0.6f));
                point(mid, 0.011, c1);
                point(tip, 0.006, c2);
                stroke(false);
                edge[i] = tip;
                if (last != null) { // перепонка между перьями
                    int f0 = Draw.fade(c1, 0.5f), f1 = Draw.fade(c1, 0.36f), f2 = Draw.fade(c2, 0.16f);
                    solid.quad(from, from, mid, lastMid, f0, f0, f1, f1);
                    solid.quad(lastMid, mid, tip, last, f1, f1, f2, f2);
                }
                last = tip; lastMid = mid;
            }
            // край крыла провисает между кончиками перьев
            for (int i = 0; i < edge.length; i++) {
                int c = Draw.alpha(m.rgb(0.45 + i * 0.06), 0.9f);
                point(edge[i], 0.01, c);
                if (i < edge.length - 1) for (int k = 1; k < 4; k++) {
                    double t = k / 4.0;
                    point(edge[i].lerp(edge[i + 1], t).lerp(from, 0.1 * Math.sin(t * Math.PI)), 0.01, c);
                }
            }
            stroke(false);
        }
    }

    private static float wrap(float a) {
        a %= 360;
        return a > 180 ? a - 360 : a < -180 ? a + 360 : a;
    }

    // ---------- частицы вокруг игрока ----------

    private static class Mote { Vec3 pos; double seed; float age, life; }
    private static final List<Mote> motes = new ArrayList<>();
    private static final Random random = new Random();

    private static void ambience(Vec3 center, long now) {
        Module m = Visuals.m("Ambience");
        String type = m.pick("Type");
        int count = (int) m.get("Count");
        boolean falls = type.equals("Snow") || type.equals("Petals");
        while (motes.size() < count) {
            Mote q = new Mote();
            q.pos = center.add((random.nextDouble() - 0.5) * 22, random.nextDouble() * 9 - (falls ? 0 : 1.5), (random.nextDouble() - 0.5) * 22);
            q.seed = random.nextDouble() * 100;
            q.life = 4 + random.nextFloat() * 5;
            motes.add(q);
        }
        while (motes.size() > count) motes.remove(motes.size() - 1);
        motes.removeIf(q -> q.age > q.life || q.pos.distanceTo(center) > 20);
        double t = now % 10_000_000 / 1000.0, size = m.get("Size");
        for (Mote q : motes) {
            q.age += Draw.dt;
            double s = q.seed;
            q.pos = q.pos.add(Math.sin(t * 0.7 + s) * 0.35 * Draw.dt, (falls ? -0.7 : Math.sin(t * 0.5 + s * 2) * 0.25) * Draw.dt, Math.cos(t * 0.6 + s * 1.3) * 0.35 * Draw.dt);
            float show = Math.min(1, Math.min(q.age, q.life - q.age) / 0.8f);
            if (show <= 0) continue;
            int rgb = m.rgb(s * 0.37);
            switch (type) {
                case "Snow" -> orb(q.pos, 0.05 * size, Draw.alpha(Draw.mix(rgb, 0xFFFFFF, 0.75f), show * 0.9f));
                case "Stars" -> sparkle(q.pos, (0.11 + 0.05 * Math.sin(t * 3 + s)) * size, s, Draw.alpha(rgb, show * (float) (0.6 + 0.4 * Math.sin(t * 2.3 + s * 5))));
                case "Petals" -> {
                    double a = t * 1.6 + s, tilt = Math.sin(t * 2 + s) * 0.8;
                    Vec3 u = new Vec3(Math.cos(a), tilt, Math.sin(a)).scale(0.075 * size), v = new Vec3(-Math.sin(a), Math.cos(t + s) * 0.6, Math.cos(a)).scale(0.045 * size);
                    int c = Draw.alpha(rgb, show * 0.95f), d = Draw.alpha(Draw.mix(rgb, 0xFFFFFF, 0.5f), show * 0.95f);
                    solid.quad(q.pos.subtract(u), q.pos.subtract(v), q.pos.add(u), q.pos.add(v), c, d, d, d);
                }
                default -> orb(q.pos, 0.09 * size, Draw.alpha(rgb, show * (float) (0.55 + 0.45 * Math.sin(t * 2 + s * 7))));
            }
        }
    }

    // ---------- метка на цели ----------

    private static LivingEntity espTarget;
    private static float espAnim;
    private static Vec3 espPos, espShift = Vec3.ZERO;

    private static void esp(Minecraft mc, float delta, long now) {
        Module m = Visuals.m("TargetESP");
        LivingEntity t = Combat.target;
        if (t != null && (!m.enabled || !t.isAlive() || t.getBoundingBox().distanceToSqr(mc.player.getEyePosition()) > Math.pow(m.get("Range"), 2))) t = null;
        if (t != null && t != espTarget) {
            // метка перелетает с прошлой цели на новую
            espShift = espTarget != null && espPos != null && espAnim > 0.1f ? espPos.subtract(t.getPosition(delta)) : Vec3.ZERO;
            if (espShift.length() > 10) espShift = Vec3.ZERO;
            espTarget = t;
        }
        espAnim = Draw.ease(espAnim, t != null ? 1 : 0, t != null ? 9 : 12);
        if (espTarget == null) return;
        if (espAnim < 0.02f && t == null) { espTarget = null; return; }
        // за препятствием метку прячет тест глубины, а невидимых не отмечаем вовсе
        if (espTarget.isInvisible()) { espTarget = null; espAnim = 0; return; }
        espShift = espShift.scale(Math.exp(-12 * Draw.dt));
        espPos = espTarget.getPosition(delta).add(espShift);
        draw(m, espTarget, espPos, now / 1000.0 % 100_000 * m.get("Speed"), Draw.back(espAnim), Draw.clamp(espAnim * 1.3f));
    }

    private static int espColor(Module m, double phase, float alpha, float hurt) {
        return Draw.alpha(Draw.mix(m.rgb(phase), 0xFF2020, hurt), alpha);
    }

    private static void draw(Module m, LivingEntity t, Vec3 pos, double time, float grow, float alpha) {
        float hurt = m.pick("HurtFlash").equals("On") ? Draw.clamp(t.hurtTime / 10f) : 0;
        double size = m.get("Size") * grow, r = t.getBbWidth() * 0.9 * size, h = t.getBbHeight();
        switch (m.pick(0)) {
            case "Square" -> {
                // уголки прицела лицом к камере, качаются и сжимаются при ударе
                Vec3 c = pos.add(0, h * 0.5, 0);
                Vec3 to = cam.subtract(c);
                c = c.add(to.scale(Math.min(0.8, t.getBbWidth() * 0.95 / Math.max(0.01, to.length()))));
                double turn = Math.sin(time * 1.6) * 1.3, s = 0.52 * size * (1 + 0.06 * Math.sin(time * 4)) * (1 - 0.18 * hurt), arm = s * 0.62;
                for (int i = 0; i < 4; i++) {
                    double a = turn + i * Math.PI / 2, cos = Math.cos(a), sin = Math.sin(a);
                    int c0 = espColor(m, i * 0.25, alpha, hurt), c1 = espColor(m, i * 0.25 + 0.12, alpha * 0.25f, hurt);
                    Vec3 k = flat(c, cos * s - sin * s, sin * s + cos * s);
                    Vec3 u = flat(c, cos * (s - arm) - sin * s, sin * (s - arm) + cos * s), v = flat(c, cos * s - sin * (s - arm), sin * s + cos * (s - arm));
                    point(u, 0.022 * size, c1);
                    point(k, 0.031 * size, c0); // шире, чтобы угол остался острым
                    point(v, 0.022 * size, c1);
                    stroke(false);
                }
            }
            case "Circle" -> {
                double y = h * (0.5 + 0.5 * Math.sin(time * 2.4)), tail = -Math.cos(time * 2.4) * 0.55;
                Vec3 c = pos.add(0, y, 0);
                for (int i = 0; i < 56; i++) {
                    Vec3 a = ring(c, r, i * Math.PI / 28), b = ring(c, r, (i + 1) * Math.PI / 28);
                    int ca = espColor(m, i / 56.0, alpha, hurt), cb = espColor(m, (i + 1) / 56.0, alpha, hurt);
                    point(a, 0.016, ca);
                    solid.quad(a, b, b.add(0, tail, 0), a.add(0, tail, 0), Draw.fade(ca, 0.45f), Draw.fade(cb, 0.45f), cb & 0xFFFFFF, ca & 0xFFFFFF);
                }
                stroke(true);
            }
            case "Diamonds" -> {
                for (int i = 0; i < 4; i++) {
                    double a = time * 1.8 + i * Math.PI / 2;
                    Vec3 c = ring(pos.add(0, h * (0.5 + 0.28 * Math.sin(time * 2 + i * 1.6)), 0), r + 0.15, a);
                    gem(c, 0.075 * size, 0.15 * size, time * 3 + i, espColor(m, i * 0.25, alpha, hurt), espColor(m, i * 0.25 + 0.3, alpha, hurt));
                }
            }
            case "Stars" -> {
                for (int i = 0; i < 7; i++) {
                    double a = time * 1.7 + i * Math.PI * 2 / 7;
                    Vec3 c = ring(pos.add(0, h * (0.5 + 0.38 * Math.sin(time * 1.4 + i * 1.9)), 0), r + 0.12, a);
                    sparkle(c, (0.17 + 0.04 * Math.sin(time * 5 + i * 2)) * size, time + i, espColor(m, i / 7.0, alpha, hurt));
                }
            }
            case "Crown" -> {
                Vec3 c = pos.add(0, h + 0.22 + 0.05 * Math.sin(time * 2), 0);
                double rr = Math.max(0.2, r * 0.6);
                int n = 40;
                for (int i = 0; i < n; i++) {
                    double a = time + i * Math.PI * 2 / n, b = a + Math.PI * 2 / n;
                    // верхний край короны идёт зубцами
                    double t1 = 0.09 + 0.17 * Math.abs(((i / 4.0) % 2) - 1), t2 = 0.09 + 0.17 * Math.abs((((i + 1) / 4.0) % 2) - 1);
                    int ca = espColor(m, (double) i / n, alpha, hurt), cb = espColor(m, (double) (i + 1) / n, alpha, hurt);
                    Vec3 p = ring(c, rr, a), q = ring(c, rr, b), pt = ring(c.add(0, t1 * size, 0), rr * 1.12, a), qt = ring(c.add(0, t2 * size, 0), rr * 1.12, b);
                    neon(pt, qt, 0.009, ca, cb);
                    solid.quad(p, q, qt, pt, Draw.fade(ca, 0.6f), Draw.fade(cb, 0.6f), Draw.fade(cb, 0.2f), Draw.fade(ca, 0.2f));
                    if (i % 8 == 0) orb(pt, 0.07 * size, ca);
                }
                for (int i = 0; i < n; i++) point(ring(c, rr, time + i * Math.PI * 2 / n), 0.013, espColor(m, (double) i / n, alpha, hurt));
                stroke(true);
            }
            case "Helix" -> {
                for (int k = 0; k < 2; k++) {
                    int n = 48;
                    for (int i = 0; i <= n; i++) {
                        double f = (double) i / n;
                        int col = espColor(m, f + k * 0.5, alpha * (float) Math.sin(f * Math.PI), hurt);
                        Vec3 p = ring(pos.add(0, h * f, 0), r, time * 2.4 + k * Math.PI + f * Math.PI * 3);
                        point(p, 0.018, col);
                        if (i % 12 == 6) orb(p, 0.09 * size, col);
                    }
                    stroke(false);
                }
            }
            case "Comets" -> {
                // три кометы по наклонным орбитам с тающими хвостами
                Vec3 c = pos.add(0, h * 0.52, 0);
                double orbit = Math.max(r + 0.18, h * 0.36);
                for (int k = 0; k < 3; k++) {
                    double tilt = 0.75, spin = k * Math.PI * 2 / 3 + time * 0.3;
                    Vec3 u = new Vec3(Math.cos(spin), 0, Math.sin(spin)), v = new Vec3(-Math.sin(spin) * Math.cos(tilt), Math.sin(tilt), Math.cos(spin) * Math.cos(tilt));
                    for (int i = 0; i < 26; i++) {
                        double a = time * 3.6 + k * 2.1 - i * 0.075;
                        Vec3 p = c.add(u.scale(Math.cos(a) * orbit)).add(v.scale(Math.sin(a) * orbit));
                        float f = 1 - i / 26f;
                        int col = espColor(m, k / 3.0 + i * 0.012, alpha * f * f, hurt);
                        point(p, 0.026 * f * size, col);
                        if (i == 0) orb(p, 0.13 * size, col);
                    }
                    stroke(false);
                }
            }
            case "Rune" -> {
                rune(pos.add(0, 0.04, 0), Math.max(0.7, r * 1.5), time * 0.8, alpha * (1 - hurt * 0.4f), m);
                for (int i = 0; i < 40; i++) { // столб света от круга
                    double rr = Math.max(0.7, r * 1.5), a = i * Math.PI / 20, b = (i + 1) * Math.PI / 20;
                    int col = espColor(m, i / 40.0, alpha * 0.28f, hurt);
                    Vec3 p = ring(pos.add(0, 0.04, 0), rr, a), q = ring(pos.add(0, 0.04, 0), rr, b), top = new Vec3(0, h * 0.55, 0);
                    glow.quad(p, q, q.add(top), p.add(top), col, col, col & 0xFFFFFF, col & 0xFFFFFF);
                }
            }
            default -> {
                // Ghosts: три духа вьются вокруг цели
                for (int k = 0; k < 3; k++) {
                    for (int i = 0; i < 22; i++) {
                        double a = time * 3.2 + k * Math.PI * 2 / 3 - i * 0.1;
                        Vec3 p = ring(pos.add(0, h * (0.5 + 0.36 * Math.sin(a * 0.9 + k * 2)), 0), r + 0.1, a);
                        float f = 1 - i / 22f;
                        int col = espColor(m, k / 3.0 + i * 0.015, alpha * f, hurt);
                        point(p, 0.032 * f * size, col);
                        if (i % 3 == 0) orb(p, (0.05 + 0.1 * f) * size, Draw.fade(col, 0.8f));
                    }
                    stroke(false);
                }
            }
        }
    }

    /** гранёный кристалл с разной яркостью сторон */
    private static void gem(Vec3 c, double w, double h, double turn, int a, int b) {
        Vec3 top = c.add(0, h, 0), bottom = c.add(0, -h, 0);
        for (int i = 0; i < 4; i++) {
            Vec3 p = ring(c, w, turn + i * Math.PI / 2), q = ring(c, w, turn + (i + 1) * Math.PI / 2);
            float light = 0.15f + 0.3f * (i % 2);
            int hi = Draw.mix(a, a & 0xFF000000 | 0xFFFFFF, light), lo = Draw.mix(b, b & 0xFF000000, 0.25f - light * 0.4f);
            solid.quad(top, top, q, p, hi, hi, a, a);
            solid.quad(bottom, bottom, q, p, lo, lo, b, b);
        }
        glowDisc(c, h * 2, Draw.fade(a, 0.5f), a & 0xFFFFFF);
    }

    /** столб метки: яркий у земли и тающий кверху */
    static void beam(Vec3 base, Module m) {
        for (int i = 0; i < 8; i++) {
            float a = 0.9f * (1 - i / 8f), b = 0.9f * (1 - (i + 1) / 8f);
            neon(base.add(0, i * 8, 0), base.add(0, i * 8 + 8, 0), 0.05, Draw.alpha(m.rgb(i * 0.1), a), Draw.alpha(m.rgb(i * 0.1 + 0.1), b));
        }
        double time = System.currentTimeMillis() % 1_000_000 / 1000.0;
        rune(base.add(0, 0.04, 0), 0.8, time * 0.6, 0.8f, m);
    }
}
