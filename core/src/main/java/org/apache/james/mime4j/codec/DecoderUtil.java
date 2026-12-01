/****************************************************************
 * Licensed to the Apache Software Foundation (ASF) under one   *
 * or more contributor license agreements.  See the NOTICE file *
 * distributed with this work for additional information        *
 * regarding copyright ownership.  The ASF licenses this file   *
 * to you under the Apache License, Version 2.0 (the            *
 * "License"); you may not use this file except in compliance   *
 * with the License.  You may obtain a copy of the License at   *
 *                                                              *
 *   http://www.apache.org/licenses/LICENSE-2.0                 *
 *                                                              *
 * Unless required by applicable law or agreed to in writing,   *
 * software distributed under the License is distributed on an  *
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY       *
 * KIND, either express or implied.  See the License for the    *
 * specific language governing permissions and limitations      *
 * under the License.                                           *
 ****************************************************************/

package org.apache.james.mime4j.codec;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.lang.ref.SoftReference;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import org.apache.james.mime4j.util.BufferRecycler;
import org.apache.james.mime4j.util.CharsetUtil;

/**
 * Static methods for decoding strings, byte arrays and encoded words.
 */
public class DecoderUtil {
    protected static final ThreadLocal<SoftReference<BufferRecycler>> _recyclerRef = new ThreadLocal<>();

    public static BufferRecycler getBufferRecycler() {
        SoftReference<BufferRecycler> ref = _recyclerRef.get();
        BufferRecycler br = (ref == null) ? null : ref.get();

        if (br == null) {
            br = new BufferRecycler();
            ref = new SoftReference<>(br);
            _recyclerRef.set(ref);
        }
        return br;
    }

    private static final int[] BASE64_DECODE = new int[128];

    static {
        Arrays.fill(BASE64_DECODE, -1);
        for (int i = 0; i < Base64OutputStream.BASE64_TABLE.length; i++) {
            BASE64_DECODE[Base64OutputStream.BASE64_TABLE[i]] = i;
        }
    }

    /**
     * The decoded bytes of the adjacent encoded words of a same charset. Unlike a
     * ByteArrayOutputStream, it is not synchronized and its content is turned into a String
     * without being copied first.
     */
    private static final class ByteSink {
        private byte[] buf = new byte[64];
        private int len = 0;

        void ensure(int extra) {
            if (len + extra > buf.length) {
                buf = Arrays.copyOf(buf, Math.max(buf.length * 2, len + extra));
            }
        }

        void write(byte[] bytes) {
            ensure(bytes.length);
            System.arraycopy(bytes, 0, buf, len, bytes.length);
            len += bytes.length;
        }

        String drainToString(Charset charset) {
            String s = new String(buf, 0, len, charset);
            len = 0;
            return s;
        }
    }

    /**
     * Decodes a well-formed 'Q' encoded text straight into <code>out</code>: printable US-ASCII
     * but blanks, '_' for a space, '=' followed by two hex digits. Anything else (blanks, line
     * breaks, controls, non US-ASCII chars, a malformed or truncated '=') returns false without
     * writing anything, and is left to the stream decoder, its lenient treatment and its
     * DecodeMonitor warnings. On the text accepted here, both decode the same bytes.
     */
    private static boolean decodeQInto(String text, ByteSink out) {
        final int n = text.length();
        int decodedLen = 0;
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c == '=') {
                if (i + 2 >= n || hexValue(text.charAt(i + 1)) < 0 || hexValue(text.charAt(i + 2)) < 0) {
                    return false;
                }
                i += 2;
            } else if (c <= ' ' || c >= 0x7F) {
                return false;
            }
            decodedLen++;
        }
        out.ensure(decodedLen);
        final byte[] buf = out.buf;
        int j = out.len;
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c == '=') {
                buf[j++] = (byte) ((hexValue(text.charAt(i + 1)) << 4) | hexValue(text.charAt(i + 2)));
                i += 2;
            } else if (c == '_') {
                buf[j++] = ' ';
            } else {
                buf[j++] = (byte) c;
            }
        }
        out.len = j;
        return true;
    }

    private static int hexValue(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        } else if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        } else if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        return -1;
    }

    /**
     * Decodes a well-formed 'B' encoded text straight into <code>out</code>: groups of four
     * base64 chars, the last one possibly ending with "=" or "==". Anything else (a length that
     * is not a multiple of four, blanks, line breaks, chars out of the alphabet, a misplaced pad)
     * returns false without writing anything, and is left to the stream decoder. As the stream
     * decoder, the unused bits of a padded group are ignored.
     */
    private static boolean decodeBInto(String text, ByteSink out) {
        final int n = text.length();
        if (n == 0 || (n & 3) != 0) {
            return false;
        }
        int pad = 0;
        if (text.charAt(n - 1) == '=') {
            pad = text.charAt(n - 2) == '=' ? 2 : 1;
        }
        for (int i = 0; i < n - pad; i++) {
            char c = text.charAt(i);
            if (c >= 128 || BASE64_DECODE[c] < 0) {
                return false;
            }
        }
        out.ensure(n / 4 * 3 - pad);
        final byte[] buf = out.buf;
        int j = out.len;
        final int fullEnd = pad == 0 ? n : n - 4;
        int i = 0;
        for (; i < fullEnd; i += 4) {
            int data = BASE64_DECODE[text.charAt(i)] << 18
                    | BASE64_DECODE[text.charAt(i + 1)] << 12
                    | BASE64_DECODE[text.charAt(i + 2)] << 6
                    | BASE64_DECODE[text.charAt(i + 3)];
            buf[j++] = (byte) (data >>> 16);
            buf[j++] = (byte) (data >>> 8);
            buf[j++] = (byte) data;
        }
        if (pad == 2) {
            int data = BASE64_DECODE[text.charAt(i)] << 6 | BASE64_DECODE[text.charAt(i + 1)];
            buf[j++] = (byte) (data >>> 4);
        } else if (pad == 1) {
            int data = BASE64_DECODE[text.charAt(i)] << 12
                    | BASE64_DECODE[text.charAt(i + 1)] << 6
                    | BASE64_DECODE[text.charAt(i + 2)];
            buf[j++] = (byte) (data >>> 10);
            buf[j++] = (byte) (data >>> 2);
        }
        out.len = j;
        return true;
    }

    /**
     * Decodes quoted-printable encoded data.
     *
     * @param ascii the encoded data.
     * @return the decoded bytes.
     */
    private static byte[] decodeQuotedPrintable(byte[] ascii, DecodeMonitor monitor) {
        try (InputStream is = new QuotedPrintableInputStream(new ByteArrayInputStream(ascii), monitor)) {
            return drain(is, ascii.length);
        } catch (IOException ex) {
            // Reading from memory: only the strict DecodeMonitor makes the decoder fail
            throw new IllegalArgumentException(ex.getMessage(), ex);
        }
    }

    /**
     * Decodes a string containing base64 encoded data.
     *
     * @param s the string to decode.
     * @param monitor
     * @return the decoded bytes.
     */
    private static byte[] decodeBase64(String s, DecodeMonitor monitor) {
        byte[] ascii = toAscii(s);
        try (InputStream is = new Base64InputStream(new ByteArrayInputStream(ascii), monitor)) {
            return drain(is, ascii.length);
        } catch (IOException ex) {
            // Reading from memory: only the strict DecodeMonitor makes the decoder fail
            throw new IllegalArgumentException(ex.getMessage(), ex);
        }
    }

    /**
     * The encoded text as bytes. A char out of US-ASCII becomes '?', as the replacing encoder of
     * {@link org.apache.james.mime4j.io.InputStreams#createAscii(CharSequence)} did.
     */
    private static byte[] toAscii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Reads the decoder in bulk. Q and B never decode to more bytes than they read, so one byte
     * more than <code>expectedMax</code> (the encoded length) lets the end of stream be read
     * without growing; the buffer still grows if needed.
     */
    private static byte[] drain(InputStream is, int expectedMax) throws IOException {
        byte[] out = new byte[expectedMax + 1];
        int len = 0;
        while (true) {
            if (len == out.length) {
                out = Arrays.copyOf(out, out.length * 2);
            }
            int n = is.read(out, len, out.length - len);
            if (n == -1) {
                break;
            }
            len += n;
        }
        return len == out.length ? out : Arrays.copyOf(out, len);
    }

    /**
     * Decodes an encoded text encoded with the 'B' encoding (described in
     * RFC 2047) found in a header field body.
     *
     * @param encodedText the encoded text to decode.
     * @param charset the Java charset to use.
     * @param monitor
     * @return the decoded string.
     * @throws UnsupportedEncodingException if the given Java charset isn't
     *         supported.
     */
    static String decodeB(String encodedText, String charset, DecodeMonitor monitor)
            throws UnsupportedEncodingException {
        byte[] decodedBytes = decodeByteAryB(encodedText, monitor);
        return new String(decodedBytes, charset);
    }

    static byte[] decodeByteAryB(String encodedText, DecodeMonitor monitor) throws UnsupportedEncodingException {
        ByteSink sink = new ByteSink();
        if (decodeBInto(encodedText, sink)) {
            return Arrays.copyOf(sink.buf, sink.len);
        }
        return decodeBase64(encodedText, monitor);
    }

    /**
     * Decodes an encoded text encoded with the 'Q' encoding (described in
     * RFC 2047) found in a header field body.
     *
     * @param encodedText the encoded text to decode.
     * @param charset the Java charset to use.
     * @return the decoded string.
     * @throws UnsupportedEncodingException if the given Java charset isn't
     *         supported.
     */
    static String decodeQ(String encodedText, String charset, DecodeMonitor monitor)
            throws UnsupportedEncodingException {
        byte[] decodedBytes = decodeByteAryQ(encodedText, monitor);
        return new String(decodedBytes, charset);
    }

    static byte[] decodeByteAryQ(String encodedText, DecodeMonitor monitor) throws UnsupportedEncodingException {
        ByteSink sink = new ByteSink();
        if (decodeQInto(encodedText, sink)) {
            return Arrays.copyOf(sink.buf, sink.len);
        }
        return decodeQuotedPrintable(replaceUnderscores(encodedText), monitor);
    }

    static String decodeEncodedWords(String body)  {
        return decodeEncodedWords(body, DecodeMonitor.SILENT);
    }

    /**
     * Decodes a string containing encoded words as defined by RFC 2047. Encoded
     * words have the form =?charset?enc?encoded-text?= where enc is either 'Q'
     * or 'q' for quoted-printable and 'B' or 'b' for base64.
     *
     * @param body the string to decode
     * @param monitor the DecodeMonitor to be used.
     * @return the decoded string.
     * @throws IllegalArgumentException only if the DecodeMonitor strategy throws it (Strict parsing)
     */
    public static String decodeEncodedWords(String body, DecodeMonitor monitor) throws IllegalArgumentException {
        return decodeEncodedWords(body, monitor, null, Collections.emptyMap());
    }

    /**
     * Decodes a string containing encoded words as defined by RFC 2047. Encoded
     * words have the form =?charset?enc?encoded-text?= where enc is either 'Q'
     * or 'q' for quoted-printable and 'B' or 'b' for base64. Using fallback
     * charset if charset in encoded words is invalid.
     *
     * @param body the string to decode
     * @param fallback the fallback Charset to be used.
     * @return the decoded string.
     * @throws IllegalArgumentException only if the DecodeMonitor strategy throws it (Strict parsing)
     */
    public static String decodeEncodedWords(String body, Charset fallback) throws IllegalArgumentException {
        return decodeEncodedWords(body, null, fallback, Collections.emptyMap());
    }

    /**
     * Decodes a string containing encoded words as defined by RFC 2047. Encoded
     * words have the form =?charset?enc?encoded-text?= where enc is either 'Q'
     * or 'q' for quoted-printable and 'B' or 'b' for base64. Using fallback
     * charset if charset in encoded words is invalid.
     *
     * @param body the string to decode
     * @param monitor the DecodeMonitor to be used.
     * @param fallback the fallback Charset to be used.
     * @return the decoded string.
     * @throws IllegalArgumentException only if the DecodeMonitor strategy throws it (Strict parsing)
     */
    public static String decodeEncodedWords(String body, DecodeMonitor monitor, Charset fallback)
            throws IllegalArgumentException {
        return decodeEncodedWords(body, monitor, fallback, Collections.emptyMap());
    }

    /**
     * Decodes a string containing encoded words as defined by RFC 2047. Encoded
     * words have the form =?charset?enc?encoded-text?= where enc is either 'Q'
     * or 'q' for quoted-printable and 'B' or 'b' for base64. Using fallback
     * charset if charset in encoded words is invalid. Additionally, the found charset
     * will be overridden if a corresponding mapping is found.
     *
     * @param body the string to decode
     * @param monitor the DecodeMonitor to be used.
     * @param fallback the fallback Charset to be used.
     * @param charsetOverrides the Charsets to override and their replacements. Must not be null.
     * @return the decoded string.
     * @throws IllegalArgumentException only if the DecodeMonitor strategy throws it (Strict parsing)
     */
    public static String decodeEncodedWords(String body, DecodeMonitor monitor, Charset fallback,
            Map<Charset, Charset> charsetOverrides)
            throws IllegalArgumentException {
        if (monitor == null) {
            monitor = DecodeMonitor.SILENT;
        }

        if (body.indexOf("=?") < 0) {
            // no encoded word: nothing to allocate
            return body;
        }

        ByteSink out = new ByteSink();
        StringBuilder sb = new StringBuilder(body.length());
        int position = 0;
        String mimeCharset ="";
        String encoding ="";

        while (position < body.length()) {
            int startPattern = body.indexOf("=?", position);
            if (startPattern < 0) {
                if (position == 0) {
                    return body;
                }
                appendStringBuffer(fallback, charsetOverrides, out, sb, mimeCharset);
                sb.append(body, position, body.length());
                break;
            }

            int charsetEnd = body.indexOf('?', startPattern + 2);
            int encodingEnd = body.indexOf('?', charsetEnd + 1);
            int encodedTextEnd = body.indexOf("?=", encodingEnd + 1);

            if (charsetEnd < 0 || encodingEnd < 0 || encodedTextEnd < 0) {
                // Invalid pattern. The three searches only move forward with startPattern, so a later
                // "=?" cannot complete an encoded word either: copy the rest instead of searching again
                // from each "=?", which is quadratic.
                appendStringBuffer(fallback, charsetOverrides, out, sb, mimeCharset);
                sb.append(body, position, body.length());
                break;
            } else if (encodingEnd == encodedTextEnd) {
                appendStringBuffer(fallback, charsetOverrides, out, sb, mimeCharset);
                sb.append(body, position, Math.min(encodedTextEnd + 2, body.length()));
                position = encodedTextEnd +2;
            } else {
                String separator = body.substring(position, startPattern);
                if ((!CharsetUtil.isWhitespace(separator) || position == 0) && !separator.isEmpty()) {
                    appendStringBuffer(fallback, charsetOverrides, out, sb, mimeCharset);
                    sb.append(separator);
                }
                String mimeCurCharset = body.substring(startPattern + 2, charsetEnd);
                String curEncoding = body.substring(charsetEnd + 1, encodingEnd);
                String encodedText = body.substring(encodingEnd + 1, encodedTextEnd);

                if (!mimeCharset.isEmpty() && !mimeCurCharset.equals(mimeCharset)){
                    appendStringBuffer(fallback, charsetOverrides, out, sb, mimeCharset);
                }

                if (!encoding.isEmpty() && !curEncoding.equals(encoding)){
                    appendStringBuffer(fallback, charsetOverrides, out, sb, mimeCharset);
                }

                mimeCharset=mimeCurCharset;
                encoding=curEncoding;

                if (encodedText.isEmpty()) {
                    position = encodedTextEnd + 2;
                    continue;
                }
                if (!tryDecodeEncodedWord(mimeCurCharset, curEncoding, encodedText, monitor, fallback,
                        charsetOverrides, out)) {
                    // the words decoded before it come first
                    appendStringBuffer(fallback, charsetOverrides, out, sb, mimeCharset);
                    sb.append(body, startPattern, encodedTextEnd + 2);
                }
                position = encodedTextEnd + 2;
            }
        }
        appendStringBuffer(fallback, charsetOverrides, out, sb,mimeCharset);

        return sb.toString();
    }

    private static void appendStringBuffer(Charset fallback, Map<Charset, Charset> charsetOverrides, ByteSink out, StringBuilder sb, String mimeCharset) {
        if (0 < out.len) {
            Charset charset = lookupCharset(mimeCharset, fallback, charsetOverrides);
            sb.append(out.drainToString(charset));
        }
    }

    // Writes the decoded bytes into out; returns false on error, out left unchanged
    private static boolean tryDecodeEncodedWord(
            final String mimeCharset,
            final String encoding,
            final String encodedText,
            final DecodeMonitor monitor,
            final Charset fallback,
            final Map<Charset, Charset> charsetOverrides,
            final ByteSink out) {
        Charset charset = lookupCharset(mimeCharset, fallback, charsetOverrides);
        if (charset == null) {
            monitor(monitor, mimeCharset, encoding, encodedText, "leaving word encoded",
                    "Mime charser '", mimeCharset, "' doesn't have a corresponding Java charset");
            return false;
        }

        if (encodedText.length() == 0) {
            monitor(monitor, mimeCharset, encoding, encodedText, "leaving word encoded",
                    "Missing encoded text in encoded word");
            return false;
        }

        try {
            if (encoding.equalsIgnoreCase("Q")) {
                // well-formed words skip the stream pipeline; the others keep its lenient treatment
                if (!decodeQInto(encodedText, out)) {
                    out.write(decodeQuotedPrintable(replaceUnderscores(encodedText), monitor));
                }
                return true;
            } else if (encoding.equalsIgnoreCase("B")) {
                if (!decodeBInto(encodedText, out)) {
                    out.write(decodeBase64(encodedText, monitor));
                }
                return true;
            } else {
                monitor(monitor, mimeCharset, encoding, encodedText, "leaving word encoded",
                        "Warning: Unknown encoding in encoded word");
                return false;
            }
        } catch (RuntimeException e) {
            monitor(monitor, mimeCharset, encoding, encodedText, "leaving word encoded",
                    "Could not decode (", e.getMessage(), ") encoded word");
            return false;
        }
    }

    private static Charset lookupCharset(
            final String mimeCharset,
            final Charset fallback,
            final Map<Charset, Charset> charsetOverrides) {
        Charset charset = CharsetUtil.lookup(mimeCharset);
        if (charset == null) {
            return fallback;
        }
        Charset override = charsetOverrides.get(charset);
        return override != null ? override : charset;
    }

    private static void monitor(DecodeMonitor monitor, String mimeCharset, String encoding,
            String encodedText, String dropDesc, String... strings) throws IllegalArgumentException {
        if (monitor.isListening()) {
            String encodedWord = recombine(mimeCharset, encoding, encodedText);
            StringBuilder text = new StringBuilder();
            for (String str : strings) {
                text.append(str);
            }
            text.append(" (");
            text.append(encodedWord);
            text.append(")");
            String exceptionDesc = text.toString();
            if (monitor.warn(exceptionDesc, dropDesc))
                throw new IllegalArgumentException(text.toString());
        }
    }

    private static String recombine(final String mimeCharset,
            final String encoding, final String encodedText) {
        return "=?" + mimeCharset + "?" + encoding + "?" + encodedText + "?=";
    }

    // The encoded text as US-ASCII bytes, with _ replaced by =20
    private static byte[] replaceUnderscores(String str) {
        final byte[] ascii = toAscii(str);
        int underscores = 0;
        for (byte b : ascii) {
            if (b == '_') {
                underscores++;
            }
        }
        if (underscores == 0) {
            return ascii;
        }
        final byte[] replaced = new byte[ascii.length + 2 * underscores];
        int j = 0;
        for (byte b : ascii) {
            if (b == '_') {
                replaced[j++] = '=';
                replaced[j++] = '2';
                replaced[j++] = '0';
            } else {
                replaced[j++] = b;
            }
        }
        return replaced;
    }
}
