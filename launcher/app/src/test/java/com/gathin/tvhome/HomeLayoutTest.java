package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HomeLayoutTest {
    private static float[] place(HomeLayout l, int i, int selected, int n) {
        float[] out = new float[4];
        return l.place(l.distance(i, selected, n), selected, n, out) ? out : null;
    }

    @Test public void theSelectedAppIsWholeOnScreenAndTheBiggest() {
        for (HomeLayout l : HomeLayout.values()) for (int n : new int[]{1, 2, 4, 9, 10, 11, 30}) for (int s = 0; s < n; s++) {
            float[] me = place(l, s, s, n);
            String at = l + " " + s + "/" + n;
            assertTrue(at, me[0] - me[2] / 2 >= 20 && me[0] + me[2] / 2 <= 940);
            assertTrue(at, me[1] - me[2] * 9 / 32 >= 20 && me[1] + me[2] * 9 / 32 <= 520);
            assertEquals(at, 1f, me[3], 0.001f);
            for (int i = 0; i < n; i++) {
                float[] other = place(l, i, s, n);
                if (i != s && other != null) assertTrue(at, other[2] < me[2]);
            }
        }
    }

    @Test public void appsAtRestDoNotOverlap() {
        for (HomeLayout l : HomeLayout.values()) for (int n : new int[]{2, 5, 9, 10, 11, 30}) for (int s = 0; s < n; s++)
            for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) {
                float[] a = place(l, i, s, n), b = place(l, j, s, n);
                if (a == null || b == null) continue;
                boolean apart = Math.abs(a[0] - b[0]) >= (a[2] + b[2]) / 2 || Math.abs(a[1] - b[1]) >= (a[2] + b[2]) * 9 / 32;
                assertTrue(l + " selected " + s + "/" + n + ": " + i + " over " + j, apart);
            }
    }

    @Test public void everyAppCanBeReachedAndLoopsTakeTheShortWay() {
        assertEquals(-1f, HomeLayout.ESFERA.distance(11, 0, 12), 0.001f);
        assertEquals(1f, HomeLayout.ESFERA.distance(0, 23, 12), 0.001f);     // the position keeps counting past the end
        assertEquals(11f, HomeLayout.CORTINA.distance(11, 0, 12), 0.001f);
        assertFalse(HomeLayout.CARRUSEL.loops(4));
        assertTrue(HomeLayout.CARRUSEL.loops(12));
    }

    @Test public void unknownNamesAreRefused() {
        for (HomeLayout l : HomeLayout.values()) assertEquals(l, HomeLayout.byId(l.id));
        assertNull(HomeLayout.byId("clasica"));
        assertNull(HomeLayout.byId(null));
    }
}
