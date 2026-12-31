package dev.godorb;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;

/** The god: tilted orbit rings, coloured trails, a flower of light and a dark spine. */
public final class GodRender {
    private static final ParticleOptions WHITE = new DustParticleOptions(0xFFFFFF, 0.9f);
    private static final ParticleOptions PINK = new DustParticleOptions(0xF2D9FF, 0.7f);
    private static final ParticleOptions SHADOW = new DustParticleOptions(0x34303F, 1.6f);
    private static final int[] HUES = {0xE0203A, 0xF2D21B, 0x9B30FF, 0x22C55E, 0x30D5F0};

    public static void draw(ServerLevel level, double x, double y, double z, double s, long t) {
        for (int ring = 0; ring < 5; ring++) {
            double yaw = ring * Math.PI / 5 * 2 + t * 0.012;
            double tilt = ring == 0 ? 0.08 : 0.28 + ring * 0.09;
            double radius = (6.0 - ring * 0.35) * s;
            ParticleOptions hue = new DustParticleOptions(HUES[ring], 1.1f);
            int points = s > 0.6 ? 56 : 24;
            for (int i = 0; i < points; i++) {
                double a = Math.PI * 2 * i / points + t * 0.04 * (ring % 2 == 0 ? 1 : -1);
                double px = Math.cos(a) * radius, pz = Math.sin(a) * radius * 0.62;
                double py = Math.sin(a) * radius * tilt;
                double rx = px * Math.cos(yaw) - pz * Math.sin(yaw);
                double rz = px * Math.sin(yaw) + pz * Math.cos(yaw);
                boolean coloured = i < points / 6;
                dot(level, coloured ? hue : (i % 2 == 0 ? WHITE : PINK), x + rx, y + py, z + rz);
            }
        }
        for (int i = 0; i < 40; i++) {
            double a = Math.PI * 2 * i / 40;
            double r = Math.abs(Math.cos(2 * (a + t * 0.02))) * 2.2 * s;
            dot(level, WHITE, x + Math.cos(a) * r, y + Math.sin(a) * r, z);
        }
        for (double h = -5; h < 1; h += 0.4) dot(level, SHADOW, x, y + h * s, z);
        level.sendParticles(ParticleTypes.END_ROD, x, y + 2 * s, z, 2, 2 * s, 2 * s, 2 * s, 0.02);
    }

    private static void dot(ServerLevel level, ParticleOptions p, double x, double y, double z) {
        level.sendParticles(p, x, y, z, 1, 0, 0, 0, 0);
    }
}
