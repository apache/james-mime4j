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
import java.util.Locale;

import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.CharsetUtil;
import org.apache.james.mime4j.util.ContentUtil;
import org.apache.james.mime4j.util.MimeUtil;

/**
 * <p>
 * Raw (unstructured) MIME field. The field's body is unparsed and possibly encoded.
 * </p>
 * <p>
 * Instances of this class can be created by using
 * {@link RawFieldParser#parseField(ByteSequence)} method.
 * </p>
 */
public final class RawField implements Field {

    private final ByteSequence raw;
    private final int delimiterIdx;
    private final String name;
    private final String body;
    private String nameLowerCase;

    RawField(ByteSequence raw, int delimiterIdx, String name, String body) {
        this(raw, delimiterIdx, name, null, body);
    }

    /**
     * @param nameLowerCase the name in lower case, when the caller already holds it (a shared
     *   constant), otherwise <code>null</code>: computed on the first call to
     *   {@link #getNameLowerCase()}
     */
    RawField(ByteSequence raw, int delimiterIdx, String name, String nameLowerCase, String body) {
        if (name == null) {
            throw new IllegalArgumentException("Field may not be null");
        }
        this.raw = raw;
        this.delimiterIdx = delimiterIdx;
        this.name = name;
        this.nameLowerCase = nameLowerCase;
        this.body = body;
    }

    public RawField(String name, String body) {
        // Only whitespace: a control character makes the name invalid
        this(null, -1, name == null ? null : CharsetUtil.trimWhitespace(name), body);

        checkName(this.name);
        if (body != null) {
            checkLineBreaks(body);
        }
    }

    /**
     * RFC 5322 field-name = 1*ftext, ftext = %d33-57 / %d59-126: a ":", a whitespace or a line
     * break in the name would change the fields of the header once written.
     */
    private static void checkName(String name) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Empty header field name");
        }
        for (int pos = 0; pos < name.length(); pos++) {
            char c = name.charAt(pos);
            if (c < 33 || c > 126 || c == ':') {
                throw new IllegalArgumentException("Invalid header field name: " + name);
            }
        }
    }

    /**
     * Only folds (CRLF followed by SP or HTAB) are allowed: a bare CR, a bare LF or a CRLF not
     * followed by whitespace (including at the end of the body) would start a new header line or
     * end the header block once written.
     */
    private static void checkLineBreaks(String body) {
        int length = body.length();
        for (int pos = 0; pos < length; pos++) {
            char c = body.charAt(pos);
            if (c == '\n') {
                throw new IllegalArgumentException("Injection of un-encoded line breaks inside header field could be assimilated to header injection");
            }
            if (c == '\r') {
                if (pos + 2 >= length
                    || body.charAt(pos + 1) != '\n'
                    || !isSpace(body, pos + 2)) {
                    throw new IllegalArgumentException("Injection of un-encoded line breaks inside header field could be assimilated to header injection");
                }
                // The continuation line must hold more than whitespace: a whitespace only line
                // would be written, which some readers take as the end of the header block
                int next = pos + 2;
                while (next < length && isSpace(body, next)) {
                    next++;
                }
                if (next == length || body.charAt(next) == '\r') {
                    throw new IllegalArgumentException("A folded header field line holds only whitespace");
                }
                // Skip the LF of the fold
                pos++;
            }
        }
    }

    private static boolean isSpace(String body, int pos) {
        return body.charAt(pos) == ' '
            || body.charAt(pos) == '\t';
    }

    public ByteSequence getRaw() {
        return raw;
    }

    /**
     * Gets original (raw) representation of the field, if available,
     * or compute it lazily otherwise.
     */
    public ByteSequence getSafeRaw() {
        if (raw == null) {
            String name = getName();
            String body = getBody();
            StringBuilder buf = new StringBuilder(name.length() + 2 + (body == null ? 0 : body.length()));
            buf.append(name);
            buf.append(": ");
            if (body != null) {
                buf.append(body);
            }
            // a String: ContentUtil.encode has its fast path for it, the JDK UTF-8 encoder
            return ContentUtil.encode(MimeUtil.fold(buf.toString(), 0));
        }
        return raw;
    }

    public String getName() {
        return name;
    }

    @Override
    public String getNameLowerCase() {
        if (nameLowerCase == null) {
            nameLowerCase = name.toLowerCase(Locale.US);
        }
        return nameLowerCase;
    }

    public String getBody() {
        if (body != null) {
            return body;
        }
        if (raw != null) {
            int len = raw.length();
            int off = delimiterIdx + 1;
            // A fold right after the colon ("Subject:" CRLF SP "word") separates the name from
            // the body as a single whitespace does: its line break is deleted by unfolding anyway
            while (len > off && (raw.byteAt(off) == '\r' || raw.byteAt(off) == '\n')) {
                off++;
            }
            if (len > off && (CharsetUtil.isWhitespace((char) (raw.byteAt(off) & 0xff)))) {
                off++;
            }
            return decodeUnfolded(raw, off, len);
        }
        return null;
    }

    /**
     * Deletes CR and LF from the bytes before decoding, as RawFieldParser does: a line break inside
     * a multi-byte sequence must not split it.
     */
    private static String decodeUnfolded(ByteSequence raw, int off, int len) {
        if (raw instanceof ByteArrayBuffer) {
            return decodeUnfolded((ByteArrayBuffer) raw, off, len);
        }
        ByteArrayBuffer unfolded = null;
        for (int i = off; i < len; i++) {
            byte b = raw.byteAt(i);
            if (b == '\r' || b == '\n') {
                if (unfolded == null) {
                    unfolded = new ByteArrayBuffer(len - off);
                    for (int j = off; j < i; j++) {
                        unfolded.append(raw.byteAt(j));
                    }
                }
            } else if (unfolded != null) {
                unfolded.append(b);
            }
        }
        if (unfolded == null) {
            return ContentUtil.decode(raw, off, len - off, StandardCharsets.UTF_8);
        }
        return ContentUtil.decode(unfolded, 0, unfolded.length(), StandardCharsets.UTF_8);
    }

    /**
     * The same on the backing array: each line between two line breaks is copied at once.
     */
    private static String decodeUnfolded(ByteArrayBuffer rawBuffer, int off, int len) {
        final byte[] raw = rawBuffer.buffer();
        ByteArrayBuffer unfolded = null;
        int segmentStart = off;
        for (int i = off; i < len; i++) {
            byte b = raw[i];
            if (b == '\r' || b == '\n') {
                if (unfolded == null) {
                    unfolded = new ByteArrayBuffer(len - off);
                }
                unfolded.append(raw, segmentStart, i - segmentStart);
                segmentStart = i + 1;
            }
        }
        if (unfolded == null) {
            return ContentUtil.decode(rawBuffer, off, len - off, StandardCharsets.UTF_8);
        }
        unfolded.append(raw, segmentStart, len - segmentStart);
        return ContentUtil.decode(unfolded, 0, unfolded.length(), StandardCharsets.UTF_8);
    }

    public int getDelimiterIdx() {
        return delimiterIdx;
    }

    @Override
    public String toString() {
        if (raw != null) {
            return ContentUtil.decode(raw);
        } else {
            StringBuilder buf = new StringBuilder();
            buf.append(name);
            buf.append(": ");
            if (body != null) {
                buf.append(body);
            }
            return buf.toString();
        }
    }

}
