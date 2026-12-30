/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class FileTextTest {

    @Test
    public void utf8TextIsDetectedAndLineEndingsAreNormalized() {
        FileText.Decoded d = FileText.decode("a\r\nb\r\n\u00e9".getBytes(StandardCharsets.UTF_8));
        assertEquals("a\nb\n\u00e9", d.text());
        assertEquals(StandardCharsets.UTF_8, d.charset());
        assertEquals(FileText.CRLF, d.lineEnding());
    }

    @Test
    public void oldMacAndUnixLineEndingsAreDetected() {
        assertEquals(FileText.CR, FileText.decode("a\rb\rc".getBytes(StandardCharsets.UTF_8)).lineEnding());
        assertEquals("a\nb\nc", FileText.decode("a\rb\rc".getBytes(StandardCharsets.UTF_8)).text());
        assertEquals(FileText.LF, FileText.decode("a\nb".getBytes(StandardCharsets.UTF_8)).lineEnding());
    }

    @Test
    public void bytesThatAreNotUtf8AreReadAsWindowsLatin1() {
        FileText.Decoded d = FileText.decode(new byte[]{'c', 'a', 'f', (byte) 0xE9});
        assertEquals("caf\u00e9", d.text());
        assertEquals(Charset.forName("windows-1252"), d.charset());
    }

    @Test
    public void aUtf8ByteOrderMarkIsDroppedAndUtf16IsRecognized() {
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'h', 'i'};
        assertEquals("hi", FileText.decode(bom).text());
        byte[] utf16 = "hi".getBytes(StandardCharsets.UTF_16LE);
        byte[] withBom = new byte[utf16.length + 2];
        withBom[0] = (byte) 0xFF;
        withBom[1] = (byte) 0xFE;
        System.arraycopy(utf16, 0, withBom, 2, utf16.length);
        FileText.Decoded d = FileText.decode(withBom);
        assertEquals("hi", d.text());
        assertEquals(StandardCharsets.UTF_16, d.charset());
    }

    @Test
    public void textIsSavedInTheChosenEncodingAndLineEnding() {
        byte[] latin1 = FileText.encode("caf\u00e9\nx", StandardCharsets.ISO_8859_1, FileText.CRLF);
        assertArrayEquals(new byte[]{'c', 'a', 'f', (byte) 0xE9, '\r', '\n', 'x'}, latin1);
        assertArrayEquals("a\rb".getBytes(StandardCharsets.UTF_8),
                FileText.encode("a\nb", StandardCharsets.UTF_8, FileText.CR));
    }

    @Test
    public void charactersMissingFromAnEncodingAreDetectedAndReplaced() {
        assertTrue(FileText.canEncode("abc", StandardCharsets.US_ASCII));
        assertFalse(FileText.canEncode("caf\u00e9", StandardCharsets.US_ASCII));
        assertArrayEquals(new byte[]{'c', 'a', 'f', '?'}, FileText.encode("caf\u00e9", StandardCharsets.US_ASCII, FileText.LF));
    }

    @Test
    public void utf16TextIsSavedAndReadBack() {
        byte[] bytes = FileText.encode("caf\u00e9 \uD83D\uDE00\nx", StandardCharsets.UTF_16, FileText.CRLF);
        FileText.Decoded d = FileText.decode(bytes);
        assertEquals("caf\u00e9 \uD83D\uDE00\nx", d.text());
        assertEquals(StandardCharsets.UTF_16, d.charset());
        assertEquals(FileText.CRLF, d.lineEnding());
    }

    @Test
    public void everyEncodingInTheStatusBarCanSave() {
        for (com.glowingcat.html.HtmlDocument.Charset c : com.glowingcat.html.HtmlDocument.CHARSETS) {
            if (!Charset.isSupported(c.value())) continue;
            FileText.encode("plain caf\u00e9 \u4e2d \uD83D\uDE00", Charset.forName(c.value()), FileText.LF);
        }
    }
}
