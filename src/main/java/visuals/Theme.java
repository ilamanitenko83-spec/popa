package visuals;

/** два цвета, которые перетекают друг в друга по всему моду */
class Theme {
    static final String[] NAMES = {"Crimson", "Sunset", "Violet", "Ocean", "Mint", "Ice", "Candy", "Gold", "Mono", "Rainbow"};
    private static final int[][] COLORS = {
            {0xFF2838, 0xFF7A5C}, {0xFF5E3A, 0xFFC247}, {0x8A4BFF, 0xE36BFF}, {0x2F7BFF, 0x2FE3E0}, {0x1FD98A, 0xB6F25C},
            {0x7CC8FF, 0xF2FAFF}, {0xFF5FA8, 0x8F7BFF}, {0xFFB020, 0xFFF0A0}, {0xFFFFFF, 0x8C8C98}, {0, 0}};

    static double time() { return System.currentTimeMillis() % 100_000_000L / 1000.0 * Visuals.m("Theme").get("Flow"); }

    /** 0..1..0 за один оборот, со временем волна бежит */
    static float wave(double phase) { return (float) (0.5 - 0.5 * Math.cos((phase - time() * 0.25) * Math.PI * 2)); }

    static int color(int preset, float t) {
        if (preset == 9) return Draw.hsv(t * 0.5f + (float) (time() * 0.08 % 1), 0.65f, 1);
        return Draw.mix(COLORS[preset][0], COLORS[preset][1], t) & 0xFFFFFF;
    }

    static int at(double phase) { return color((int) Visuals.m("Theme").get("Preset"), wave(phase)); }

    /** неподвижные края градиента, для меню */
    static int a() { return color((int) Visuals.m("Theme").get("Preset"), 0); }
    static int b() { return color((int) Visuals.m("Theme").get("Preset"), 1); }
}
