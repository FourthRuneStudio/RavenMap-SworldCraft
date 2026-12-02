package com.fourthrunestudio.ravenmap;

final class AstralSky {
    private static final int SIZE = 512;
    private static final int[] SKY = bake();

    static int color(int x, int z) {
        return SKY[(z & (SIZE - 1)) * SIZE + (x & (SIZE - 1))];
    }

    private static int[] bake() {
        int[] pixels = new int[SIZE * SIZE];
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                double band = (1 + Math.cos((x + z * 2) * Math.TAU / SIZE)) * 0.5;
                double cloud = noise(x, z, 64) * 0.7 + noise(x, z, 16) * 0.3;
                int mist = (int) (38 * band * band * cloud * cloud);
                int star = hash(x, z) & 1023;
                int glow = star < 3 ? 36 + star * 32 : 0;
                pixels[z * SIZE + x] = 0xff000000 | (5 + mist / 3 + glow) << 16
                    | (10 + mist / 2 + glow) << 8 | (22 + mist + glow);
            }
        }
        return pixels;
    }

    private static double noise(int x, int z, int cell) {
        int u = x / cell;
        int v = z / cell;
        int mask = SIZE / cell - 1;
        double a = smooth((double) (x % cell) / cell);
        double b = smooth((double) (z % cell) / cell);
        double top = lerp(a, hash(u, v) & 255, hash((u + 1) & mask, v) & 255);
        double bottom = lerp(a, hash(u, (v + 1) & mask) & 255, hash((u + 1) & mask, (v + 1) & mask) & 255);
        return lerp(b, top, bottom) / 255.0;
    }

    private static double lerp(double amount, double start, double end) {
        return start + (end - start) * amount;
    }

    private static double smooth(double value) {
        return value * value * (3 - 2 * value);
    }

    private static int hash(int x, int z) {
        int value = x * 0x632be5ab ^ z * 0x85157af5;
        value = (value ^ value >>> 16) * 0x45d9f3b;
        return value ^ value >>> 16;
    }
}
