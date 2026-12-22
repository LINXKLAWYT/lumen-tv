package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SaverConfigTest {
    @Test public void aTemplateWithNothingToShowFallsBackToTheClock() {
        assertEquals("reloj", SaverConfig.usable("fotos", false, true));
        assertEquals("fotos", SaverConfig.usable("fotos", true, false));
        assertEquals("reloj", SaverConfig.usable("mensaje", true, false));
        assertEquals("agujas", SaverConfig.usable("agujas", false, false));
        assertEquals("reloj", SaverConfig.usable("otro", true, true));
        assertEquals("reloj", SaverConfig.usable(null, true, true));
    }

    @Test public void valuesFromTheFileAreKeptInRange() {
        assertEquals(0xFF12ABEF, SaverConfig.color("#12abEF", 1));
        assertEquals(1, SaverConfig.color("red", 1));
        assertEquals(1, SaverConfig.color(null, 1));
        assertEquals(5, SaverConfig.clamp(-3, 5, 3600));
        assertEquals("a b\nc", SaverConfig.clean(" a\tb\nc "));
        assertEquals(200, SaverConfig.clean(new String(new char[500]).replace('\0', 'x')).length());
    }
}
