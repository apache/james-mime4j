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
import java.util.Locale;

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
     * The names of the common header fields, spelled as most mails spell them. A field name of
     * exactly these bytes, case included, is given these shared Strings and their shared lower
     * case form, whose hashes are computed once: no String is built per field, and the lookups
     * by lower case name do not hash a new String. Any other name or spelling is decoded as before.
     */
    private static final String[] KNOWN_FIELD_NAMES = {
        "Received", "X-Received", "Return-Path", "Delivered-To", "Received-SPF",
        "DKIM-Signature", "X-Google-DKIM-Signature", "ARC-Seal", "ARC-Message-Signature",
        "ARC-Authentication-Results", "Authentication-Results",
        "From", "Sender", "To", "Cc", "Bcc", "Reply-To", "Subject", "Date",
        "Message-ID", "Message-Id", "In-Reply-To", "References",
        "MIME-Version", "Mime-Version", "Content-Type", "Content-Transfer-Encoding",
        "Content-Disposition", "Content-ID", "Content-Id", "Content-Description",
        "Content-Language", "Content-Location",
        "List-Unsubscribe", "List-Unsubscribe-Post", "List-Id", "Precedence", "Auto-Submitted",
        "User-Agent", "X-Mailer", "X-Priority", "Importance", "Organization",
        "Thread-Topic", "Thread-Index", "Accept-Language", "Feedback-ID",
    };

    private static final class KnownFieldName {
        final byte[] bytes;
        final String name;
        final String lowerCase;

        KnownFieldName(final String name) {
            this.bytes = name.getBytes(StandardCharsets.US_ASCII);
            this.name = name;
            this.lowerCase = name.toLowerCase(Locale.US);
            // computed once, kept by the String
            name.hashCode();
            lowerCase.hashCode();
        }

        boolean matches(final ByteSequence raw, final int from) {
            for (int i = 0; i < bytes.length; i++) {
                if (raw.byteAt(from + i) != bytes[i]) {
                    return false;
                }
            }
            return true;
        }
    }

    // the known names by length
    private static final KnownFieldName[][] KNOWN_FIELD_NAMES_BY_LENGTH;

    static {
        int maxLength = 0;
        for (String name : KNOWN_FIELD_NAMES) {
            maxLength = Math.max(maxLength, name.length());
        }
        List<List<KnownFieldName>> byLength = new ArrayList<>();
        for (int i = 0; i <= maxLength; i++) {
            byLength.add(new ArrayList<>());
        }
        for (String name : KNOWN_FIELD_NAMES) {
            byLength.get(name.length()).add(new KnownFieldName(name));
        }
        KNOWN_FIELD_NAMES_BY_LENGTH = new KnownFieldName[maxLength + 1][];
        for (int i = 0; i <= maxLength; i++) {
            KNOWN_FIELD_NAMES_BY_LENGTH[i] = byLength.get(i).toArray(new KnownFieldName[0]);
        }
    }

    /** The known name of exactly the bytes from <code>from</code> to <code>to</code>, or null. */
    private static KnownFieldName knownFieldName(final ByteSequence raw, final int from, final int to) {
        int length = to - from;
        if (length >= KNOWN_FIELD_NAMES_BY_LENGTH.length) {
            return null;
        }
        for (KnownFieldName known : KNOWN_FIELD_NAMES_BY_LENGTH[length]) {
            if (known.matches(raw, from)) {
                return known;
            }
        }
        return null;
    }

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
        if (raw instanceof ByteArrayBuffer) {
            final byte[] bytes = ((ByteArrayBuffer) raw).buffer();
            while (colon < length && bytes[colon] != ':') {
                colon++;
            }
        } else {
            while (colon < length && raw.byteAt(colon) != ':') {
                colon++;
            }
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
        // Line breaks too, for a text given as a field: DefaultFieldBuilder rejects them in a message
        while (nameStart < nameEnd && CharsetUtil.isWhitespace((char) (raw.byteAt(nameStart) & 0xff))) {
            nameStart++;
        }
        KnownFieldName known = knownFieldName(raw, nameStart, nameEnd);
        if (known != null) {
            return new RawField(raw, colon, known.name, known.lowerCase, null);
        }
        for (int i = nameStart; i < nameEnd; i++) {
            byte b = raw.byteAt(i);
            // Not the bytes from 0x80, negative: DefaultFieldBuilder rejects them in a message
            if ((b >= 0 && b < 0x20) || b == 0x7f) {
                throw new MimeException("MIME field name contains control characters: " + raw.toString());
            }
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
     * discarding semantically insignificant whitespace characters and comments. The words that
     * whitespace or a comment separates are joined with one space.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the token
     *  is not delimited by any character.
     */
    public String parseToken(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        // The first word is kept as a String, read from the bytes in one copy: a builder is
        // created only when a second word comes
        String first = null;
        StringBuilder dst = null;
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
                // RFC 2045 and RFC 5322: a comment stands between two tokens, never inside one
                whitespace = true;
            } else if (first == null) {
                first = copyRun(buf, cursor, delimiters, null, false);
                whitespace = false;
            } else {
                if (dst == null) {
                    dst = builderOf(first, cursor);
                }
                if (dst.length() > 0 && whitespace) {
                    dst.append(' ');
                }
                copyContent(buf, cursor, delimiters, dst);
                whitespace = false;
            }
        }
        return joined(first, dst);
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

    /**
     * Moves the cursor where {@link #parseAddressValue(ByteSequence, ParserCursor, BitSet)} would, without
     * building the value.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the value
     *  is not delimited by any character.
     */
    public void skipAddressValue(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        final int indexTo = cursor.getUpperBound();
        int pos = cursor.getPos();
        // Within a word, line breaks are deleted before the delimiters are looked for
        boolean inWord = false;
        while (pos < indexTo) {
            int current = buf.byteAt(pos) & 0xff;
            if (inWord && isLineBreak((char) current)) {
                pos++;
            } else if (delimiters != null && delimiters.get(current)) {
                break;
            } else if (current == '(') {
                cursor.updatePos(pos);
                skipComment(buf, cursor);
                pos = cursor.getPos();
                inWord = false;
            } else if (current == '\"') {
                pos = endOfQuotedString(buf, pos, indexTo);
                inWord = false;
            } else if (isLineBreak((char) current)) {
                pos++;
            } else if (CharsetUtil.isWhitespace((char) current)) {
                // as skipWhiteSpace, whatever the delimiters
                do {
                    pos++;
                } while (pos < indexTo && CharsetUtil.isWhitespace((char) (buf.byteAt(pos) & 0xff)));
                inWord = false;
            } else {
                inWord = true;
                pos++;
            }
        }
        cursor.updatePos(pos);
    }

    /** The index after the quoted string that starts at <code>from</code>, as copyQuotedContent reads it. */
    private static int endOfQuotedString(final ByteSequence buf, final int from, final int to) {
        boolean escaped = false;
        for (int i = from + 1; i < to; i++) {
            char current = (char) (buf.byteAt(i) & 0xff);
            if (escaped) {
                // A line break is deleted: the quoted pair applies to the character after it
                escaped = isLineBreak(current);
            } else if (current == '\"') {
                return i + 1;
            } else {
                escaped = current == '\\';
            }
        }
        return to;
    }

    private String parseValue(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
            final boolean boundary, final boolean unescape) {
        // As in parseToken: a builder only to join a second word to the first
        String first = null;
        StringBuilder dst = null;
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
            } else if (first == null) {
                first = current == '\"'
                    ? copyQuotedContent(buf, cursor, null, boundary, unescape)
                    : copyRun(buf, cursor, delimiters, null, true);
                whitespace = false;
            } else {
                if (dst == null) {
                    dst = builderOf(first, cursor);
                }
                if (dst.length() > 0 && whitespace) {
                    dst.append(' ');
                }
                if (current == '\"') {
                    copyQuotedContent(buf, cursor, dst, boundary, unescape);
                } else {
                    copyUnquotedContent(buf, cursor, delimiters, dst);
                }
                whitespace = false;
            }
        }
        return joined(first, dst);
    }

    /**
     * A builder holding the first word of a token, to which more words are joined.
     */
    private static StringBuilder builderOf(final String first, final ParserCursor cursor) {
        // The capacity the builder had before it was created lazily, unless the first piece is
        // longer: a long token grows through the same sizes, no larger arrays
        return new StringBuilder(Math.max(initialCapacity(cursor), first.length() + 16)).append(first);
    }

    private static String joined(final String first, final StringBuilder dst) {
        if (dst != null) {
            return dst.toString();
        }
        return first != null ? first : "";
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

    /**
     * Like {@link #copyContent(ByteSequence, ParserCursor, BitSet, StringBuilder)}, returning the
     * content rather than appending it: a plain ASCII run is read from the bytes in one copy.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the value
     *  is delimited by a whitespace or a comment only.
     */
    public String readContent(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return copyRun(buf, cursor, delimiters, null, false);
    }

    /**
     * Like {@link #copyUnquotedContent(ByteSequence, ParserCursor, BitSet, StringBuilder)},
     * returning the content rather than appending it.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param delimiters set of delimiting characters. Can be <code>null</code> if the value
     *  is delimited by a whitespace, a quote or a comment only.
     */
    public String readUnquotedContent(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return copyRun(buf, cursor, delimiters, null, true);
    }

    /**
     * Like {@link #copyQuotedContent(ByteSequence, ParserCursor, StringBuilder, boolean)},
     * returning the content rather than appending it: the empty string when the cursor is not on
     * a quote.
     *
     * @param buf buffer with the sequence of bytes to be parsed
     * @param cursor defines the bounds and current position of the buffer
     * @param decodeEncodedWords whether a content starting with <code>=?</code> is decoded
     */
    public String readQuotedContent(final ByteSequence buf, final ParserCursor cursor,
            final boolean decodeEncodedWords) {
        return copyQuotedContent(buf, cursor, null, !decodeEncodedWords, true);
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
     *
     * @param dst the builder the run is appended to, or <code>null</code> to have it returned
     * @return the run when <code>dst</code> is <code>null</code>, otherwise <code>null</code>
     */
    private String copyRun(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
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
            return emit(ContentUtil.decode(StandardCharsets.UTF_8, dstRaw), dst);
        }
        if (!lineBreak) {
            if (dst == null) {
                return ContentUtil.decode(buf, indexFrom, end - indexFrom);
            }
            appendAscii(buf, indexFrom, end, dst);
            return null;
        }
        if (dst == null) {
            char[] chars = new char[end - indexFrom];
            int n = 0;
            for (int j = indexFrom; j < end; j++) {
                char c = (char) (buf.byteAt(j) & 0xff);
                if (!isLineBreak(c)) {
                    chars[n++] = c;
                }
            }
            return new String(chars, 0, n);
        }
        dst.ensureCapacity(dst.length() + (end - indexFrom));
        for (int j = indexFrom; j < end; j++) {
            char c = (char) (buf.byteAt(j) & 0xff);
            if (!isLineBreak(c)) {
                dst.append(c);
            }
        }
        return null;
    }

    /**
     * Returns <code>text</code> when there is no builder, otherwise appends it and returns
     * <code>null</code>.
     */
    private static String emit(final String text, final StringBuilder dst) {
        if (dst == null) {
            return text;
        }
        dst.append(text);
        return null;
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
     * @param dst the builder the content is appended to, or <code>null</code> to have it returned
     * @param boundary when set, the content is never decoded as encoded words (a boundary, an
     *   address local part)
     * @return the content when <code>dst</code> is <code>null</code>, otherwise <code>null</code>
     */
    private String copyQuotedContent(final ByteSequence buf, final ParserCursor cursor,
            final StringBuilder dst, final boolean boundary, final boolean unescape) {
        if (cursor.atEnd()) {
            return emit("", dst);
        }
        int indexFrom = cursor.getPos();
        int indexTo = cursor.getUpperBound();
        if (buf.byteAt(indexFrom) != '\"') {
            return emit("", dst);
        }
        indexFrom++;

        // The common quoted string holds no quoted pair, no line break and no non-ASCII byte: its
        // bytes up to the closing quote are its content, read once
        int end = indexFrom;
        boolean plain = true;
        for (; end < indexTo; end++) {
            byte b = buf.byteAt(end);
            if (b == '\"') {
                break;
            }
            if (b == '\\' || b == '\r' || b == '\n' || b < 0) {
                plain = false;
                break;
            }
        }
        if (plain) {
            // past the closing quote, or at the upper bound when there is none
            cursor.updatePos(end < indexTo ? end + 1 : end);
            if (!boundary && end - indexFrom > 1 && buf.byteAt(indexFrom) == '=' && buf.byteAt(indexFrom + 1) == '?') {
                String raw = ContentUtil.decode(buf, indexFrom, end - indexFrom);
                return emit(DecoderUtil.decodeEncodedWords(raw, DecodeMonitor.SILENT), dst);
            }
            if (dst == null) {
                return ContentUtil.decode(buf, indexFrom, end - indexFrom);
            }
            appendAscii(buf, indexFrom, end, dst);
            return null;
        }

        int pos = indexFrom;
        ByteArrayBuffer dstRaw = DECODE_BUFFER.get();
        dstRaw.clear();

        boolean escaped = false;
        for (int i = indexFrom; i < indexTo; i++, pos++) {
            byte currentByte = buf.byteAt(i);
            char current = (char) (currentByte & 0xff);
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

        cursor.updatePos(pos);
        if (CharsetUtil.isASCII(dstRaw)) {
            if (!boundary && dstRaw.length() > 1 && dstRaw.byteAt(0) == '=' && dstRaw.byteAt(1) == '?') {
                String raw = ContentUtil.decode(dstRaw);
                return emit(DecoderUtil.decodeEncodedWords(raw, DecodeMonitor.SILENT), dst);
            }
            if (dst == null) {
                return ContentUtil.decode(dstRaw);
            }
            appendAscii(dstRaw, 0, dstRaw.length(), dst);
            return null;
        }
        String decoded = ContentUtil.decode(StandardCharsets.UTF_8, dstRaw);
        if (!boundary && decoded.startsWith("=?")) {
            decoded = DecoderUtil.decodeEncodedWords(decoded, DecodeMonitor.SILENT);
        }
        return emit(decoded, dst);
    }

    /**
     * Appends the ASCII bytes from <code>from</code> to <code>to</code>: a long run in one copy
     * rather than a capacity check per char. Not a short one: the String would cost more than the
     * loop (10 000 one-char runs of unclosed domain literals allocated 5 times as much).
     */
    private static void appendAscii(final ByteSequence buf, final int from, final int to, final StringBuilder dst) {
        if (to - from >= BULK_APPEND_MIN && buf instanceof ByteArrayBuffer) {
            dst.append(new String(((ByteArrayBuffer) buf).buffer(), from, to - from, StandardCharsets.ISO_8859_1));
            return;
        }
        dst.ensureCapacity(dst.length() + (to - from));
        for (int j = from; j < to; j++) {
            dst.append((char) (buf.byteAt(j) & 0xff));
        }
    }

}
