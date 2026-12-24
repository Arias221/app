package com.arcoloria.arcloader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Forma de la geoda en arco. No depende de Android: solo calcula polígonos,
 * así la pantalla y el icono comparten el mismo dibujo.
 */
final class ArcGeometry {

    /** Cristal con seis caras: tres del cuerpo y tres de la punta. */
    static final class Crystal {
        final float[][] faces = new float[6][];
        /** Posición en el arco: 0 es el extremo izquierdo y 1 el derecho. */
        final float order;
        /** Los cristales del fondo son más largos y oscuros. */
        final boolean back;

        Crystal(float order, boolean back) {
            this.order = order;
            this.back = back;
        }
    }

    private ArcGeometry() { }

    /**
     * Cristales que nacen en un semicírculo y apuntan hacia el centro.
     *
     * @param cx     centro del arco
     * @param cy     base del arco
     * @param radius radio en el que nacen los cristales
     * @param count  cristales de la fila delantera
     * @param seed   misma semilla, mismo dibujo
     */
    static List<Crystal> build(float cx, float cy, float radius, int count, long seed) {
        Random random = new Random(seed);
        List<Crystal> crystals = new ArrayList<>();
        for (int i = 0; i < count - 1; i++) {
            float order = (i + 0.5f) / (count - 1);
            crystals.add(crystal(cx, cy, radius, count, order, true, random));
        }
        List<Crystal> front = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            float order = i / (float) (count - 1);
            front.add(crystal(cx, cy, radius, count, order, false, random));
        }
        // Mezclar la fila delantera evita que unos tapen siempre a los otros en el mismo sentido.
        Collections.shuffle(front, random);
        crystals.addAll(front);
        return crystals;
    }

    private static Crystal crystal(float cx, float cy, float radius, int count, float order,
                                   boolean back, Random random) {
        float spacing = (float) Math.PI * radius / count;
        float width = spacing * (back ? 0.92f : 0.80f) * (0.7f + 0.55f * random.nextFloat());
        float length = radius * (back ? 0.36f : 0.25f) * (0.68f + 0.55f * random.nextFloat());
        double angle = Math.PI * (1 + order);
        double tilt = (random.nextFloat() - 0.5f) * 0.5f;

        float bx = cx + (float) Math.cos(angle) * radius;
        float by = cy + (float) Math.sin(angle) * radius;
        // Eje del cristal (hacia el centro) y su perpendicular.
        float dx = (float) -Math.cos(angle + tilt);
        float dy = (float) -Math.sin(angle + tilt);
        float nx = -dy;
        float ny = dx;

        float root = -width * 0.3f;
        float[] x = {-width * 0.5f, -width * 0.16f, width * 0.24f, width * 0.5f};
        float[] s = {length - width * 0.78f, length - width * 1.02f,
                length - width * 0.98f, length - width * 0.74f};
        float tipX = width * 0.04f;

        Crystal crystal = new Crystal(order, back);
        for (int f = 0; f < 3; f++) {
            crystal.faces[f] = place(bx, by, dx, dy, nx, ny,
                    x[f], root, x[f + 1], root, x[f + 1], s[f + 1], x[f], s[f]);
            crystal.faces[f + 3] = place(bx, by, dx, dy, nx, ny,
                    x[f], s[f], x[f + 1], s[f + 1], tipX, length);
        }
        return crystal;
    }

    private static float[] place(float bx, float by, float dx, float dy, float nx, float ny,
                                 float... local) {
        float[] out = new float[local.length];
        for (int i = 0; i < local.length; i += 2) {
            out[i] = bx + nx * local[i] + dx * local[i + 1];
            out[i + 1] = by + ny * local[i] + dy * local[i + 1];
        }
        return out;
    }

    /** Borde irregular de roca, como contorno cerrado de un semicírculo. */
    static float[] rim(float cx, float cy, float inner, float outer, int steps, long seed) {
        Random random = new Random(seed);
        float[] out = new float[(steps + 1) * 4];
        int k = 0;
        for (int i = 0; i <= steps; i++) {
            double angle = Math.PI * (1 + i / (double) steps);
            float r = outer * (0.975f + 0.035f * random.nextFloat());
            out[k++] = cx + (float) Math.cos(angle) * r;
            out[k++] = cy + (float) Math.sin(angle) * r;
        }
        for (int i = steps; i >= 0; i--) {
            double angle = Math.PI * (1 + i / (double) steps);
            out[k++] = cx + (float) Math.cos(angle) * inner;
            out[k++] = cy + (float) Math.sin(angle) * inner;
        }
        return out;
    }

    // Colores de las seis caras: cuerpo izquierdo, centro, derecho y las tres de la punta.
    private static final int[] LIT = {0xFF7C4FD0, 0xFFA678F0, 0xFF5B35A6, 0xFFD6BEFF, 0xFFF1E7FF, 0xFF9A6BE8};
    private static final int[] LIT_BACK = {0xFF4E2F92, 0xFF6A43B8, 0xFF3C2476, 0xFF8A5FDB, 0xFFAE86F2, 0xFF5F3BAA};
    private static final int[] DIM = {0xFF31245A, 0xFF3D2D6E, 0xFF281D4B, 0xFF4A3884, 0xFF564297, 0xFF382966};
    private static final int[] DIM_BACK = {0xFF261B47, 0xFF2D2054, 0xFF20173D, 0xFF342660, 0xFF3A2A6A, 0xFF291D4C};

    /** @param light 0 apagado, 1 encendido */
    static int color(Crystal crystal, int face, float light) {
        int from = (crystal.back ? DIM_BACK : DIM)[face];
        int to = (crystal.back ? LIT_BACK : LIT)[face];
        return mix(from, to, light);
    }

    static int mix(int from, int to, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = Math.round(((from >> 16) & 255) * (1 - t) + ((to >> 16) & 255) * t);
        int g = Math.round(((from >> 8) & 255) * (1 - t) + ((to >> 8) & 255) * t);
        int b = Math.round((from & 255) * (1 - t) + (to & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
