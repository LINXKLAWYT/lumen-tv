package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GifTest {
    @Test public void gifsAreToldByTheirContent() {
        assertTrue(Gif.isHeader("GIF89a".getBytes()));
        assertTrue(Gif.isHeader("GIF87a".getBytes()));
        assertFalse(Gif.isHeader("GIF".getBytes()));
        assertFalse(Gif.isHeader(new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3, 4}));
    }

    @Test public void bigOnesAreDecodedSmallerAndSmallOnesAsTheyAre() {
        assertArrayEquals(new int[]{960, 540}, Gif.size(1920, 1080));
        assertArrayEquals(new int[]{960, 960}, Gif.size(2000, 2000));
        assertArrayEquals(new int[]{480, 270}, Gif.size(480, 270));
    }
}
