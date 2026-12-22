package io.github.linxklawyt.lumentv.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public class ItemTest {
    @Test public void episodesCountInOrder() {
        assertTrue(Item.natural("Serie 2", "Serie 10") < 0);
        assertTrue(Item.natural("Serie 02", "Serie 2") == 0 || Item.natural("Serie 02", "Serie 2") > 0);
        assertTrue(Item.natural("a", "B") < 0);
        assertEquals(0, Item.natural("Cap 7", "cap 7"));
    }

    @Test public void typesAndHiddenFiles() {
        assertEquals(Item.VIDEO, Item.typeOf("Peli.MKV"));
        assertEquals(Item.PHOTO, Item.typeOf("IMG_1.JPeG"));
        assertEquals(Item.MUSIC, Item.typeOf("a.flac"));
        assertEquals(-1, Item.typeOf("._Peli.mkv"));
        assertEquals(-1, Item.typeOf("notas.txt"));
    }

    @Test public void names() {
        assertEquals("La pelicula 1080p", Item.pretty("La.pelicula_1080p.mkv"));
        assertEquals("Sr. y Sra. Smith", Item.pretty("Sr. y Sra. Smith.mp4"));
    }

    @Test public void subtitleEncoding() {
        assertTrue(Subs.isUtf8("canción".getBytes(StandardCharsets.UTF_8)));
        assertFalse(Subs.isUtf8("canción".getBytes(Charset.forName("windows-1252"))));
    }
}
