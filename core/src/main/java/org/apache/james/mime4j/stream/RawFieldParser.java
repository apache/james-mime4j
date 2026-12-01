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

package org.apache.james.mime4j.stream;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.codec.DecodeMonitor;
import org.apache.james.mime4j.codec.DecoderUtil;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.CharsetUtil;
import org.apache.james.mime4j.util.ContentUtil;

/**
 * <p>
 * Low level parser for header field elements. The parsing routines of this class are designed
 * to produce near zero intermediate garbage and make no intermediate copies of input data.
 * </p>
 * <p>
 * This class is immutable and thread safe.
 * </p>
 */
public class RawFieldParser {

    // Reused per-thread byte accumulation buffer for non-ASCII / quoted-string content.
    // Safe because copyContent, copyUnquotedContent and copyQuotedContent are leaf methods
    // that never call each other, so the buffer is never accessed re-entrantly.
    private static final ThreadLocal<ByteArrayBuffer> DECODE_BUFFER =
            ThreadLocal.withInitial(() -> new ByteArrayBuffer(256));

    /**
     * A mutable set of these chars. A set that does not change is better built with
     * {@link Delimiters#of(int...)}: the parser reads the delimiters of a plain BitSet again
     * on every call.
     */
    public static BitSet INIT_BITSET(int ... b) {
        BitSet bitset = new BitSet(b.length);
        for (int aB : b) {
            bitset.set(aB);
        }
        return bitset;
    }

    static final BitSet COLON                   = Delimiters.of(':');
    static final BitSet EQUAL_OR_SEMICOLON      = Delimiters.of('=', ';');
    static final BitSet SEMICOLON               = Delimiters.of(';');

    /**
     * A delimiter set that cannot change, with its ASCII delimiters precomputed as bit masks.
     * The parser reads a word up to these delimiters with two mask tests per byte, where a
     * plain {@link BitSet}, which its owner may change between two calls, has its masks
     * computed again on every call. Every method that would change the set throws
     * {@link UnsupportedOperationException}. {@link #clone()} gives a plain, mutable
     * {@link BitSet} copy, not a Delimiters.
     */
    public static final class Delimiters extends BitSet {
        private static final long serialVersionUID = 1L;

        private final long low;
        private final long high;
        private final boolean nonAscii;

        private Delimiters(final BitSet delimiters) {
            super();
            super.or(delimiters);
            long low = 0L;
            long high = 0L;
            for (int d = super.nextSetBit(0); d >= 0 && d < 128; d = super.nextSetBit(d + 1)) {
                if (d < 64) {
                    low |= 1L << d;
                } else {
                    high |= 1L << (d - 64);
                }
            }
            this.low = low;
            this.high = high;
            this.nonAscii = super.nextSetBit(128) >= 0;
        }

        /** The delimiters holding these chars. */
        public static Delimiters of(final int... chars) {
            BitSet bitset = new BitSet();
            for (int c : chars) {
                bitset.set(c);
            }
            return new Delimiters(bitset);
        }

        /** The delimiters of this set as it is now: later changes to it are not seen. */
        public static Delimiters of(final BitSet delimiters) {
            if (delimiters instanceof Delimiters) {
                return (Delimiters) delimiters;
            }
            return new Delimiters(delimiters);
        }

        @Override
        public boolean get(final int bitIndex) {
            if (bitIndex >= 0 && bitIndex < 64) {
                return (low >>> bitIndex & 1L) != 0;
            }
            if (bitIndex >= 64 && bitIndex < 128) {
                return (high >>> (bitIndex - 64) & 1L) != 0;
            }
            return super.get(bitIndex);
        }

        @Override
        public Object clone() {
            BitSet copy = new BitSet();
            copy.or(this);
            return copy;
        }

        private static UnsupportedOperationException immutable() {
            return new UnsupportedOperationException("Delimiters cannot be changed");
        }

        @Override
        public void set(int bitIndex) {
            throw immutable();
        }

        @Override
        public void set(int bitIndex, boolean value) {
            throw immutable();
        }

        @Override
        public void set(int fromIndex, int toIndex) {
            throw immutable();
        }

        @Override
        public void set(int fromIndex, int toIndex, boolean value) {
            throw immutable();
        }

        @Override
        public void clear(int bitIndex) {
            throw immutable();
        }

        @Override
        public void clear(int fromIndex, int toIndex) {
            throw immutable();
        }

        @Override
        public void clear() {
            throw immutable();
        }

        @Override
        public void flip(int bitIndex) {
            throw immutable();
        }

        @Override
        public void flip(int fromIndex, int toIndex) {
            throw immutable();
        }

        @Override
        public void and(BitSet set) {
            throw immutable();
        }

        @Override
        public void or(BitSet set) {
            throw immutable();
        }

        @Override
        public void xor(BitSet set) {
            throw immutable();
        }

        @Override
        public void andNot(BitSet set) {
            throw immutable();
        }
    }

    public static final RawFieldParser DEFAULT = new RawFieldParser();

    /**
     * Parses the sequence of bytes into {@link RawField}.
     *
     * @throws MimeException if the input data does not contain a valid MIME field.
     */
    public RawField parseField(final ByteSequence raw) throws MimeException {
        if (raw == null) {
            return null;
        }
        // The name is the exact text before the first colon: no comment nor whitespace handling,
        // otherwise "Subj(x)ect" would be read as "Subject"
        int length = raw.length();
        int colon = 0;
        while (colon < length && raw.byteAt(colon) != ':') {
            colon++;
        }
        if (colon == length) {
            throw new MimeException("Invalid MIME field: no name/value separator found: " +
                    raw.toString());
        }
        // obs-optional: whitespace allowed between the name and the colon
        int nameEnd = colon;
        while (nameEnd > 0 && (raw.byteAt(nameEnd - 1) == ' ' || raw.byteAt(nameEnd - 1) == '\t')) {
            nameEnd--;
        }
        int nameStart = 0;
        while (nameStart < nameEnd && (raw.byteAt(nameStart) == ' ' || raw.byteAt(nameStart) == '\t')) {
            nameStart++;
        }
        String name = ContentUtil.decode(raw, nameStart, nameEnd - nameStart, StandardCharsets.UTF_8);
        return new RawField(raw, colon, name, null);
    }

    /**
     * Parses the field body containing a value with parameters into {@link RawBody}.
     *
     * @param field unstructured (raw) field
     */
    public RawBody parseRawBody(final RawField field) {
        ByteSequence buf = field.getRaw();
        int pos = field.getDelimiterIdx() + 1;
        if (buf == null) {
            String body = field.getBody();
            if (body == null) {
                return new RawBody("", null);
            }
            buf = ContentUtil.encode(body);
            pos = 0;
        }
        ParserCursor cursor = new ParserCursor(pos, buf.length());
        return parseRawBody(buf, cursor);
    }

    /**
     * Parses the sequence of bytes containing a value with parameters into {@link RawBody}.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     */
    public RawBody parseRawBody(final ByteSequence buf, final ParserCursor cursor) {
        String value = parseToken(buf, cursor, SEMICOLON);
        if (cursor.atEnd()) {
            return new RawBody(value, new ArrayList<NameValuePair>());
        }
        cursor.updatePos(cursor.getPos() + 1);
        List<NameValuePair> params = parseParameters(buf, cursor);
        return new RawBody(value, params);
    }

    /**
     * Parses the sequence of bytes containing field parameters delimited with semicolon into
     * a list of {@link NameValuePair}s.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     */
    public List<NameValuePair> parseParameters(final ByteSequence buf, final ParserCursor cursor) {
        List<NameValuePair> params = new ArrayList<NameValuePair>();
        skipWhiteSpace(buf, cursor);
        while (!cursor.atEnd()) {
            NameValuePair param = parseParameter(buf, cursor);
            params.add(param);
        }
        return params;
    }

    /**
     * Parses the sequence of bytes containing a field parameter delimited with semicolon into
     * {@link NameValuePair}.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     */
    public NameValuePair parseParameter(final ByteSequence buf, final ParserCursor cursor) {
        String name = parseToken(buf, cursor, EQUAL_OR_SEMICOLON);
        if (cursor.atEnd()) {
            return new NameValuePair(name, null);
        }
        int delim = buf.byteAt(cursor.getPos());
        cursor.updatePos(cursor.getPos() + 1);
        if (delim == ';') {
            return new NameValuePair(name, null);
        }
        // The boundary is a byte exact delimiter: never decode it as an encoded word,
        // and a quoted pair always stands for the escaped character alone
        boolean boundary = "boundary".equalsIgnoreCase(name);
        // Nor can a charset name hold a backslash (RFC 2978 mime-charset)
        boolean unescape = boundary || "charset".equalsIgnoreCase(name);
        String value = parseValue(buf, cursor, SEMICOLON, boundary, unescape);
        if (!cursor.atEnd()) {
            cursor.updatePos(cursor.getPos() + 1);
        }
        return new NameValuePair(name, value);
    }

    /**
     * Extracts from the sequence of bytes a token terminated with any of the given delimiters
     * discarding semantically insignificant whitespace characters and comments.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the token
     *  is not delimited by any character.
     */
    public String parseToken(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        StringBuilder dst = new StringBuilder();
        boolean whitespace = false;
        while (!cursor.atEnd()) {
            char current = (char) (buf.byteAt(cursor.getPos()) & 0xff);
            if (delimiters != null && delimiters.get(current)) {
                break;
            } else if (isLineBreak(current)) {
                // As MimeUtil#unfold, which the strict parsers read: CR and LF are deleted, only
                // the WSP of a fold separates words
                cursor.updatePos(cursor.getPos() + 1);
            } else if (CharsetUtil.isWhitespace(current)) {
                skipWhiteSpace(buf, cursor);
                whitespace = true;
            } else if (current == '(') {
                skipComment(buf, cursor);
            } else {
                if (dst.length() > 0 && whitespace) {
                    dst.append(' ');
                }
                copyContent(buf, cursor, delimiters, dst);
                whitespace = false;
            }
        }
        return dst.toString();
    }

    /**
     * Extracts from the sequence of bytes a value which can be enclosed in quote marks and
     * terminated with any of the given delimiters discarding semantically insignificant
     * whitespace characters and comments.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the value
     *  is not delimited by any character.
     */
    public String parseValue(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return parseValue(buf, cursor, delimiters, false, false);
    }

    /**
     * Like {@link #parseValue(ByteSequence, ParserCursor, BitSet)}, for a value of an address (a display
     * name, a group name, a local part): as in RFC 5322 section 3.2.4, a quoted pair in a quoted string
     * stands for the escaped character, no backslash is kept.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the value
     *  is not delimited by any character.
     */
    public String parseAddressValue(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return parseValue(buf, cursor, delimiters, false, true);
    }

    private String parseValue(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
            final boolean boundary, final boolean unescape) {
        StringBuilder dst = new StringBuilder(initialCapacity(cursor));
        boolean whitespace = false;
        while (!cursor.atEnd()) {
            char current = (char) (buf.byteAt(cursor.getPos()) & 0xff);
            if (delimiters != null && delimiters.get(current)) {
                break;
            } else if (isLineBreak(current)) {
                // As MimeUtil#unfold, which the strict parsers read: CR and LF are deleted, only
                // the WSP of a fold separates words
                cursor.updatePos(cursor.getPos() + 1);
            } else if (CharsetUtil.isWhitespace(current)) {
                skipWhiteSpace(buf, cursor);
                whitespace = true;
            } else if (current == '(') {
                skipComment(buf, cursor);
            } else if (current == '\"') {
                if (dst.length() > 0 && whitespace) {
                    dst.append(' ');
                }
                copyQuotedContent(buf, cursor, dst, boundary, unescape);
                whitespace = false;
            } else {
                if (dst.length() > 0 && whitespace) {
                    dst.append(' ');
                }
                copyUnquotedContent(buf, cursor, delimiters, dst);
                whitespace = false;
            }
        }
        return dst.toString();
    }

    /**
     * Skips semantically insignificant whitespace characters and moves the cursor to the closest
     * non-whitespace character.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     */
    public void skipWhiteSpace(final ByteSequence buf, final ParserCursor cursor) {
        int pos = cursor.getPos();
        int indexFrom = cursor.getPos();
        int indexTo = cursor.getUpperBound();
        for (int i = indexFrom; i < indexTo; i++) {
            char current = (char) (buf.byteAt(i) & 0xff);
            if (!CharsetUtil.isWhitespace(current)) {
                break;
            } else {
                pos++;
            }
        }
        cursor.updatePos(pos);
    }

    /**
     * Skips semantically insignificant content if the current position is positioned at the
     * beginning of a comment and moves the cursor past the end of the comment.
     * Nested comments and escaped characters are recognized and handled appropriately.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     */
    public void skipComment(final ByteSequence buf, final ParserCursor cursor) {
        if (cursor.atEnd()) {
            return;
        }
        int pos = cursor.getPos();
        int indexFrom = cursor.getPos();
        int indexTo = cursor.getUpperBound();
        char current = (char) (buf.byteAt(pos) & 0xff);
        if (current != '(') {
            return;
        }
        pos++;
        indexFrom++;

        int level = 1;
        boolean escaped = false;
        for (int i = indexFrom; i < indexTo; i++, pos++) {
            current = (char) (buf.byteAt(i) & 0xff);
            if (escaped) {
                if (isLineBreak(current)) {
                    // Deleted, as by MimeUtil#unfold (a fold or a bare CR / LF): the quoted pair
                    // applies to the character after it, as in copyQuotedContent
                    continue;
                }
                escaped = false;
            } else {
                if (current == '\\') {
                    escaped = true;
                } else if (current == '(') {
                    level++;
                } else if (current == ')') {
                    level--;
                }
            }
            if (level <= 0) {
                pos++;
                break;
            }
        }
        cursor.updatePos(pos);
    }

    /**
     * Skips semantically insignificant whitespace characters and comments and moves the cursor
     * to the closest semantically significant non-whitespace character.
     * Nested comments and escaped characters are recognized and handled appropriately.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     */
    public void skipAllWhiteSpace(final ByteSequence buf, final ParserCursor cursor) {
        while (!cursor.atEnd()) {
            char current = (char) (buf.byteAt(cursor.getPos()) & 0xff);
            if (CharsetUtil.isWhitespace(current)) {
                skipWhiteSpace(buf, cursor);
            } else if (current == '(') {
                skipComment(buf, cursor);
            } else {
                break;
            }
        }
    }

    /**
     * Transfers content into the destination buffer until a whitespace character, a comment,
     * or any of the given delimiters is encountered.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the value
     *  is delimited by a whitespace or a comment only.
     * @param dst destination buffer
     */
    public void copyContent(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
            final StringBuilder dst) {
        copyRun(buf, cursor, delimiters, dst, false);
    }

    /**
     * Transfers content into the destination buffer until a whitespace character, a comment,
     * a quote, or any of the given delimiters is encountered.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the value
     *  is delimited by a whitespace, a quote or a comment only.
     * @param dst destination buffer
     */
    public void copyUnquotedContent(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
                            final StringBuilder dst) {
        copyRun(buf, cursor, delimiters, dst, true);
    }

    // Bits of the stop chars below 64 that are not delimiters: whitespace (CR and LF are deleted
    // before this test) and '('
    private static final long WSP_OR_COMMENT = 1L << ' ' | 1L << '\t' | 1L << '(';
    private static final long QUOTE = 1L << '\"';

    // the shortest ASCII run appended through a String rather than char by char
    private static final int BULK_APPEND_MIN = 16;

    /**
     * Copies the run of bytes from the cursor to the first whitespace, '(', '"' when
     * <code>stopAtQuote</code>, or delimiter. CR and LF are deleted, as by MimeUtil#unfold: the
     * word goes on. A run holding a non-ASCII byte is decoded as UTF-8.
     * <p>
     * The run is found first, then appended at once: the stop test is two bit masks for ASCII.
     */
    private void copyRun(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
            final StringBuilder dst, final boolean stopAtQuote) {
        long low = 0L;
        long high = 0L;
        boolean nonAsciiDelimiters = false;
        if (delimiters instanceof Delimiters) {
            Delimiters masks = (Delimiters) delimiters;
            low = masks.low;
            high = masks.high;
            nonAsciiDelimiters = masks.nonAscii;
        } else if (delimiters != null) {
            // a set its caller may change between two calls: read it again
            for (int d = delimiters.nextSetBit(0); d >= 0 && d < 128; d = delimiters.nextSetBit(d + 1)) {
                if (d < 64) {
                    low |= 1L << d;
                } else {
                    high |= 1L << (d - 64);
                }
            }
            nonAsciiDelimiters = delimiters.nextSetBit(128) >= 0;
        }
        final long stopLow = low | WSP_OR_COMMENT | (stopAtQuote ? QUOTE : 0L);
        final long stopHigh = high;
        final int indexFrom = cursor.getPos();
        final int indexTo = cursor.getUpperBound();
        boolean nonAscii = false;
        boolean lineBreak = false;
        int end = indexFrom;
        for (; end < indexTo; end++) {
            int current = buf.byteAt(end) & 0xff;
            if (current == '\r' || current == '\n') {
                lineBreak = true;
                continue;
            }
            if (current < 64) {
                if ((stopLow >>> current & 1L) != 0) {
                    break;
                }
            } else if (current < 128) {
                if ((stopHigh >>> (current - 64) & 1L) != 0) {
                    break;
                }
            } else {
                if (nonAsciiDelimiters && delimiters.get(current)) {
                    break;
                }
                nonAscii = true;
            }
        }
        cursor.updatePos(end);
        if (nonAscii) {
            ByteArrayBuffer dstRaw = DECODE_BUFFER.get();
            dstRaw.clear();
            for (int j = indexFrom; j < end; j++) {
                byte bj = buf.byteAt(j);
                if (bj != '\r' && bj != '\n') {
                    dstRaw.append(bj);
                }
            }
            dst.append(ContentUtil.decode(StandardCharsets.UTF_8, dstRaw));
            return;
        }
        if (!lineBreak) {
            if (end == indexFrom) {
                return;
            }
            if (end - indexFrom >= BULK_APPEND_MIN && buf instanceof ByteArrayBuffer) {
                // a long ASCII run appended in one copy rather than a capacity check per char. Not
                // a short one: the String would cost more than the loop (10 000 one-char runs of
                // unclosed domain literals allocated 5 times as much)
                dst.append(new String(((ByteArrayBuffer) buf).buffer(), indexFrom, end - indexFrom,
                    StandardCharsets.ISO_8859_1));
                return;
            }
            dst.ensureCapacity(dst.length() + (end - indexFrom));
            for (int j = indexFrom; j < end; j++) {
                dst.append((char) (buf.byteAt(j) & 0xff));
            }
            return;
        }
        dst.ensureCapacity(dst.length() + (end - indexFrom));
        for (int j = indexFrom; j < end; j++) {
            char c = (char) (buf.byteAt(j) & 0xff);
            if (!isLineBreak(c)) {
                dst.append(c);
            }
        }
    }

    /**
     * Transfers content enclosed with quote marks into the destination buffer.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param dst destination buffer
     */
    public void copyQuotedContent(final ByteSequence buf, final ParserCursor cursor,
            final StringBuilder dst) {
        copyQuotedContent(buf, cursor, dst, false, false);
    }

    /**
     * Transfers the quoted string of an address into the destination buffer, decoding the
     * RFC 2047 encoded words it starts with only when asked to. RFC 2047 section 5 forbids encoded
     * words in an addr-spec and in a quoted-string: an address local part must not be decoded.
     * As in RFC 5322 section 3.2.4, a quoted pair stands for the escaped character: unlike
     * {@link #copyQuotedContent(ByteSequence, ParserCursor, StringBuilder)}, no backslash is kept.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param dst destination buffer
     * @param decodeEncodedWords whether a content starting with <code>=?</code> is decoded
     */
    public void copyQuotedContent(final ByteSequence buf, final ParserCursor cursor,
            final StringBuilder dst, final boolean decodeEncodedWords) {
        copyQuotedContent(buf, cursor, dst, !decodeEncodedWords, true);
    }

    /**
     * The capacity of a builder for what is left under the cursor, capped: most values are short.
     */
    private static int initialCapacity(final ParserCursor cursor) {
        return Math.max(16, Math.min(64, cursor.getUpperBound() - cursor.getPos()));
    }

    private static boolean isLineBreak(final char c) {
        return c == '\r' || c == '\n';
    }

    /**
     * @param boundary when set, the content is never decoded as encoded words (a boundary, an
     *   address local part)
     */
    private void copyQuotedContent(final ByteSequence buf, final ParserCursor cursor,
            final StringBuilder dst, final boolean boundary, final boolean unescape) {
        if (cursor.atEnd()) {
            return;
        }
        int pos = cursor.getPos();
        int indexFrom = cursor.getPos();
        int indexTo = cursor.getUpperBound();
        char current = (char) (buf.byteAt(pos) & 0xff);
        if (current != '\"') {
            return;
        }
        pos++;
        indexFrom++;

        ByteArrayBuffer dstRaw = DECODE_BUFFER.get();
        dstRaw.clear();

        boolean escaped = false;
        for (int i = indexFrom; i < indexTo; i++, pos++) {
            byte currentByte = buf.byteAt(i);
            current = (char) (currentByte & 0xff);
            if (escaped) {
                if (isLineBreak(current)) {
                    // Deleted, as by MimeUtil#unfold (a fold or a bare CR / LF): the quoted pair
                    // applies to the character after it
                    continue;
                }
                // A boundary, a charset, an address: the quoted pair is unescaped. Elsewhere, a
                // quoted pair other than \" and \\ keeps its backslash
                if (!unescape && current != '\"' && current != '\\') {
                    dstRaw.append('\\');
                }
                dstRaw.append(currentByte);
                escaped = false;
            } else {
                if (current == '\"') {
                    pos++;
                    break;
                }
                if (current == '\\') {
                    escaped = true;
                } else if (current != '\r' && current != '\n') {
                    dstRaw.append(currentByte);
                }
            }
        }

        if (CharsetUtil.isASCII(dstRaw)) {
            // Check for encoded word directly on bytes — avoids an intermediate String
            if (!boundary && dstRaw.length() > 1 && dstRaw.byteAt(0) == '=' && dstRaw.byteAt(1) == '?') {
                String raw = ContentUtil.decode(dstRaw);
                dst.append(DecoderUtil.decodeEncodedWords(raw, DecodeMonitor.SILENT));
            } else {
                // Pure ASCII, not encoded: append bytes as chars — no String allocation
                for (int i = 0; i < dstRaw.length(); i++) {
                    dst.append((char) (dstRaw.byteAt(i) & 0xff));
                }
            }
        } else {
            String decoded = ContentUtil.decode(StandardCharsets.UTF_8, dstRaw);
            if (!boundary && decoded.startsWith("=?")) {
                decoded = DecoderUtil.decodeEncodedWords(decoded, DecodeMonitor.SILENT);
            }
            dst.append(decoded);
        }

        cursor.updatePos(pos);
    }

}
