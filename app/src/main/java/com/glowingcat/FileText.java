/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads and writes text files in a chosen character encoding and line ending. */
final class FileText {

    static final String LF = "\n";
    static final String CR = "\r";
    static final String CRLF = "\r\n";

    private FileText() {}

    /** A file's text with line breaks normalized to {@code \n}, and how it was stored. */
    record Decoded(String text, Charset charset, String lineEnding) {}

    /** The line ending a new document starts with on this system. */
    static String systemLineEnding() {
        return System.lineSeparator().equals(CRLF) ? CRLF : LF;
    }

    static Decoded read(Path path) throws IOException {
        return decode(Files.readAllBytes(path));
    }

    /**
     * Works out the encoding from a byte order mark, then by whether the bytes are valid UTF-8,
     * and otherwise assumes Windows Latin-1.
     */
    static Decoded decode(byte[] bytes) {
        Charset cs;
        int skip = 0;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            cs = StandardCharsets.UTF_8;
            skip = 3;
        } else if (bytes.length >= 2 && (((bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF)
                || ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE))) {
            cs = StandardCharsets.UTF_16;
        } else if (isValidUtf8(bytes)) {
            cs = StandardCharsets.UTF_8;
        } else {
            cs = Charset.forName("windows-1252");
        }
        String text = new String(bytes, skip, bytes.length - skip, cs);
        if (cs == StandardCharsets.UTF_16 && text.startsWith("\uFEFF")) text = text.substring(1);
        String eol = text.contains(CRLF) ? CRLF : text.contains(CR) ? CR : text.contains(LF) ? LF : systemLineEnding();
        return new Decoded(text.replace(CRLF, LF).replace(CR, LF), cs, eol);
    }

    private static boolean isValidUtf8(byte[] bytes) {
        try {
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    /** True if every character of the text exists in the character set. */
    static boolean canEncode(String text, Charset cs) {
        return cs.newEncoder().canEncode(text);
    }

    /** The bytes to store for text whose line breaks are {@code \n}. Unmappable characters become '?'. */
    static byte[] encode(String text, Charset cs, String lineEnding) {
        String s = LF.equals(lineEnding) ? text : text.replace(LF, lineEnding);
        try {
            java.nio.charset.CharsetEncoder encoder = cs.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE);
            // '?' as a single byte is not valid in every encoding (UTF-16 needs two bytes); those keep
            // the encoder's own replacement character
            byte[] question = {'?'};
            if (encoder.isLegalReplacement(question)) encoder.replaceWith(question);
            ByteBuffer buf = encoder.encode(java.nio.CharBuffer.wrap(s));
            byte[] out = new byte[buf.remaining()];
            buf.get(out);
            return out;
        } catch (CharacterCodingException e) {
            return s.getBytes(cs);
        }
    }
}
