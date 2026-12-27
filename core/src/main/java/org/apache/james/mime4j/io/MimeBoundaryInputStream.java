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

package org.apache.james.mime4j.io;

import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.MimeIOException;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.CharsetUtil;
import org.apache.james.mime4j.util.ContentUtil;
import org.apache.james.mime4j.util.RecycledByteArrayBuffer;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Stream that constrains itself to a single MIME body part.
 * After the stream ends (i.e. read() returns -1) {@link #isLastPart()}
 * can be used to determine if a final boundary has been seen or not.
 */
public class MimeBoundaryInputStream extends LineReaderInputStream {

    private final byte[] boundary;
    private final ByteBuffer boundaryLongs;
    private final boolean boundaryHasLf;
    private final boolean strict;

    private boolean eof;
    private int limit;
    private boolean atBoundary;
    private int boundaryLen;
    private boolean lastPart;
    private boolean completed;
    private boolean delimiterLineMalformed;

    /**
     * Delimiter search state, kept across refills so that no byte is compared twice.
     * {@code searchPos} is the first buffer position not yet ruled out as a delimiter start.
     * When {@code searchAtLineStart} is set, it starts a line and its first {@code matched}
     * bytes already equal the delimiter; otherwise the line it is in has no delimiter.
     */
    private int searchPos;
    private boolean searchAtLineStart;
    private int matched;

    private final BufferedLineReaderInputStream buffer;

    /**
     * Store the first buffer length.
     * Used to distinguish between an empty preamble and
     * no preamble.
     */
    private int initialLength;

    /**
     * Creates a new MimeBoundaryInputStream.
     *
     * @param inbuffer The underlying stream.
     * @param boundary Boundary string (not including leading hyphens).
     * @throws IllegalArgumentException when boundary is too long
     */
    public MimeBoundaryInputStream(
            final BufferedLineReaderInputStream inbuffer,
            final String boundary,
            final boolean strict) throws IOException {
        super(inbuffer);
        // Same bytes as the writer (and the UTF-8 decoding of the header): not the low byte of each char
        ByteSequence boundaryBytes = ContentUtil.encode(boundary);
        int bufferSize = 2 * boundaryBytes.length();
        if (bufferSize < 4096) {
            bufferSize = 4096;
        }
        inbuffer.ensureCapacity(bufferSize);
        this.buffer = inbuffer;
        this.eof = false;
        this.limit = -1;
        this.atBoundary = false;
        this.boundaryLen = 0;
        this.lastPart = false;
        this.initialLength = -1;
        this.completed = false;
        this.searchPos = inbuffer.pos();
        this.searchAtLineStart = true;
        this.matched = 0;

        this.strict = strict;
        this.boundary = new byte[boundaryBytes.length() + 2];
        this.boundary[0] = (byte) '-';
        this.boundary[1] = (byte) '-';
        for (int i = 0; i < boundaryBytes.length(); i++) {
            this.boundary[i + 2] = boundaryBytes.byteAt(i);
        }
        this.boundaryLongs = BufferedLineReaderInputStream.longs(this.boundary);
        boolean hasLf = false;
        for (byte b : this.boundary) {
            hasLf |= b == '\n';
        }
        this.boundaryHasLf = hasLf;

        if (inbuffer.hasBufferedData()) {
            // Scan the bytes already buffered before reading more: the enclosing part may hold no more
            findLimit();
        } else {
            fillBuffer();
        }
        // Read until we know whether the stream is empty, whatever the size of the reads
        while (!atBoundary && !eof && !hasData()) {
            fillBuffer();
        }
    }

    /**
     * Creates a new MimeBoundaryInputStream.
     *
     * @param inbuffer The underlying stream.
     * @param boundary Boundary string (not including leading hyphens).
     * @throws IllegalArgumentException when boundary is too long
     */
    public MimeBoundaryInputStream(
            final BufferedLineReaderInputStream inbuffer,
            final String boundary) throws IOException {
        this(inbuffer, boundary, false);
    }

    /**
     * Closes the underlying stream.
     *
     * @throws IOException on I/O errors.
     */
    @Override
    public void close() throws IOException {
    }

    /**
     * @see java.io.InputStream#markSupported()
     */
    @Override
    public boolean markSupported() {
        return false;
    }

    public boolean readAllowed() throws IOException {
        if (completed) {
            return false;
        }
        if (!buffer.readAllowed()) {
            // The buffer was truncated by stop(): the part ends here, without its delimiter
            eof = true;
            completed = true;
            return false;
        }
        if (endOfStream() && !hasData()) {
            skipBoundary();
            verifyEndOfStream();
            return false;
        }
        return true;
    }

    /**
     * @see java.io.InputStream#read()
     */
    @Override
    public int read() throws IOException {
        for (;;) {
            if (!readAllowed()) return -1;
            if (hasData()) {
                return buffer.read();
            }
            fillBuffer();
        }
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        for (;;) {
            if (!readAllowed()) return -1;
            if (hasData()) {
                int chunk = Math.min(len, limit - buffer.pos());
                return buffer.read(b, off, chunk);
            }
            fillBuffer();
        }
    }

    @Override
    public int readLine(final ByteArrayBuffer dst) throws IOException {
        return readLine(dst, -1);
    }

    @Override
    public int readLine(final ByteArrayBuffer dst, int maxLen) throws IOException {
        if (dst == null) {
            throw new IllegalArgumentException("Destination buffer may not be null");
        }
        if (!readAllowed()) return -1;

        int total = 0;
        boolean found = false;
        int bytesRead = 0;
        this.buffer.startLine();
        while (!found) {
            if (!hasData()) {
                bytesRead = fillBuffer();
                if (endOfStream() && !hasData()) {
                    skipBoundary();
                    verifyEndOfStream();
                    bytesRead = -1;
                    break;
                }
            }
            int len = this.limit - this.buffer.pos();
            int i = this.buffer.endOfLine(len);
            int chunk;
            if (i != -1) {
                found = true;
                chunk = i + 1 - this.buffer.pos();
            } else {
                chunk = len;
            }
            if (chunk > 0) {
                dst.append(this.buffer.buf(), this.buffer.pos(), chunk);
                this.buffer.skip(chunk);
                total += chunk;
            }
            if (!found && maxLen > 0 && dst.length() > maxLen) {
                break;
            }
        }
        if (total == 0 && bytesRead == -1) {
            return -1;
        } else {
            return total;
        }
    }

    @Override
    public boolean mayHoldBareCr() {
        return this.buffer.mayHoldBareCr();
    }

    private void verifyEndOfStream() throws IOException {
        if (strict && eof && !atBoundary) {
            throw new MimeIOException(new MimeException("Unexpected end of stream"));
        }
    }

    private boolean endOfStream() {
        return eof || atBoundary;
    }

    private boolean hasData() {
        return limit > buffer.pos() && limit <= buffer.limit();
    }

    private int fillBuffer() throws IOException {
        if (eof) {
            return -1;
        }
        if (!buffer.readAllowed()) {
            // Truncated by stop(): the buffered bytes are gone and no more are read
            eof = true;
            return -1;
        }
        int bytesRead;
        if (!hasData()) {
            int before = buffer.pos();
            bytesRead = buffer.fillBuffer();
            // the refill may have compacted the buffer: follow the bytes
            int shift = buffer.pos() - before;
            searchPos += shift;
            if (atBoundary) {
                limit += shift;
            }
            if (bytesRead == -1) {
                eof = true;
            }
        } else {
            bytesRead = 0;
        }
        if (!atBoundary) {
            findLimit();
        }
        return bytesRead;
    }

    /**
     * Sets the limit of the readable data from the buffered bytes: up to the delimiter if they hold it.
     */
    private void findLimit() throws IOException {
        int i = findDelimiter();
        if (i != -1) {
            limit = i;
            atBoundary = true;
            calculateBoundaryLen();
        } else if (eof) {
            limit = buffer.limit();
        } else {
            // Hold back what may still turn out to be a delimiter, with the line break before it
            int end = searchAtLineStart ? searchPos : buffer.limit();
            if (searchAtLineStart && end > buffer.pos() && buffer.byteAt(end - 1) == '\n') {
                end--;
            }
            if (end > buffer.pos() && buffer.byteAt(end - 1) == '\r') {
                end--;
            }
            limit = end;
        }
    }

    // Before Java 9, HeapByteBuffer#getLong assembles the long from single byte reads
    private static final boolean FAST_LONG_READS = !System.getProperty("java.specification.version", "1.8").startsWith("1.");

    /**
     * The number of equal bytes at the start of a[aOff, aOff + n) and b[bOff, bOff + n), arrays given
     * by their {@link BufferedLineReaderInputStream#longs(byte[])}. The
     * first 16 bytes are compared one by one: an ordinary line differs from the delimiter at
     * once. A longer stretch, such as a line of dashes against a boundary of dashes, is compared
     * eight bytes at a time where the JDK reads a long at once: Arrays#mismatch would do it, but
     * it is Java 9.
     */
    static int commonPrefixLength(ByteBuffer aLongs, int aOff, ByteBuffer bLongs, int bOff, int n) {
        final byte[] a = aLongs.array();
        final byte[] b = bLongs.array();
        int k = 0;
        int head = Math.min(n, 16);
        while (k < head && a[aOff + k] == b[bOff + k]) {
            k++;
        }
        if (k < head) {
            return k;
        }
        if (FAST_LONG_READS && n - k >= 8) {
            for (; k <= n - 8; k += 8) {
                long diff = aLongs.getLong(aOff + k) ^ bLongs.getLong(bOff + k);
                if (diff != 0) {
                    // little endian: the lowest set bit is in the first byte that differs
                    return k + (Long.numberOfTrailingZeros(diff) >>> 3);
                }
            }
        }
        while (k < n && a[aOff + k] == b[bOff + k]) {
            k++;
        }
        return k;
    }

    /**
     * Looks for the delimiter at the line starts of the buffered data, resuming where the
     * previous call stopped. Each byte is compared a bounded number of times, whatever the
     * boundary, so the search is linear in the size of the part.
     *
     * @return the position of the accepted delimiter, or -1 when the buffered data does not
     * hold one yet.
     */
    private int findDelimiter() {
        int end = buffer.limit();
        if (searchPos < buffer.pos() || searchPos > end) {
            // Bytes consumed or dropped by other means (e.g. the buffer truncated by stop()):
            // start over from the current position
            searchPos = buffer.pos();
            searchAtLineStart = false;
            matched = 0;
        }
        for (;;) {
            int lfFrom = searchPos;
            if (searchAtLineStart) {
                // On the backing array with locals: [searchPos, end) lies in [pos, limit), checked
                // above, so the range tests of byteAt and a field write per byte are not needed
                final int m = matched;
                int cur = searchPos + m;
                final int n = Math.min(boundary.length - m, end - cur);
                int k = commonPrefixLength(buffer.longs(), cur, boundaryLongs, m, n);
                matched = m + k;
                cur += k;
                if (matched < boundary.length) {
                    if (cur >= end && !eof) {
                        // Undecided: wait for more data
                        return -1;
                    }
                } else {
                    // The delimiter is terminated with EOS, a whitespace or '--'
                    int remaining = end - cur;
                    if (remaining <= 0) {
                        if (eof) {
                            return searchPos;
                        }
                        return -1;
                    }
                    int ch = buffer.byteAt(cur);
                    if (CharsetUtil.isWhitespace((char) ch)) {
                        return searchPos;
                    }
                    if (ch == '-') {
                        if (remaining > 1) {
                            if (buffer.byteAt(cur + 1) == '-') {
                                return searchPos;
                            }
                        } else if (!eof) {
                            return -1;
                        }
                    }
                }
                // Not a delimiter. The bytes matched equal the start of the delimiter, which holds no
                // LF in any real boundary: look for the next line start after them
                if (!boundaryHasLf) {
                    lfFrom = searchPos + matched;
                }
                searchAtLineStart = false;
                matched = 0;
            }
            // Every delimiter starts with '-': skip the line starts that do not
            int lf = BufferedLineReaderInputStream.indexOfLfDash(buffer.longs(), lfFrom, end);
            if (lf == -1) {
                searchPos = end;
                // The byte after a final LF is not known yet: test that line start on the next fill
                searchAtLineStart = !eof && end > lfFrom && buffer.buf()[end - 1] == '\n';
                matched = 0;
                return -1;
            }
            searchPos = lf + 1;
            searchAtLineStart = true;
            matched = 0;
        }
    }

    public boolean isEmptyStream() {
        return initialLength == 0;
    }

    public boolean isFullyConsumed() throws IOException {
        if (!completed) {
            return false;
        }
        // Read until we know whether data follows, whatever the size of the reads
        while (!buffer.hasBufferedData()) {
            if (!buffer.readAllowed() || buffer.fillBuffer() == -1) {
                return true;
            }
        }
        return false;
    }

    private void calculateBoundaryLen() throws IOException {
        boundaryLen = boundary.length;
        int len = limit - buffer.pos();
        if (len >= 0 && initialLength == -1) initialLength = len;
        if (len > 0) {
            if (buffer.byteAt(limit - 1) == '\n') {
                boundaryLen++;
                limit--;
            }
        }
        if (len > 1) {
            if (buffer.byteAt(limit - 1) == '\r') {
                boundaryLen++;
                limit--;
            }
        }
    }

    private void skipBoundary() throws IOException {
        if (!completed) {
            completed = true;
            if (!buffer.readAllowed()) {
                // Truncated by stop(): no delimiter left to skip
                eof = true;
                return;
            }
            buffer.skip(boundaryLen);
            boolean checkForLastPart = true;
            // RFC 2046 allows only transport padding (SP / HTAB) after "--boundary" or "--boundary--"
            boolean padding = false;
            for (;;) {
                if (buffer.length() > 1) {
                    int ch1 = buffer.byteAt(buffer.pos());
                    int ch2 = buffer.byteAt(buffer.pos() + 1);

                    if (checkForLastPart) if (ch1 == '-' && ch2 == '-') {
                        this.lastPart = true;
                        // "--" closes the multipart right after the boundary only
                        delimiterLineMalformed |= padding;
                        buffer.skip(2);
                        checkForLastPart = false;
                        continue;
                    }

                    if (ch1 == '\r' && ch2 == '\n') {
                        buffer.skip(2);
                        break;
                    } else if (ch1 == '\n') {
                        buffer.skip(1);
                        break;
                    } else {
                        // ignoring everything in a line starting with a boundary, as RFC 2046 asks of
                        // receivers: report whatever is not transport padding
                        delimiterLineMalformed |= ch1 != ' ' && ch1 != '\t';
                        padding = true;
                        buffer.skip(1);
                    }

                } else {
                    if (eof) {
                        if (buffer.length() == 1) {
                            // a last byte ends the delimiter line (LF) or belongs to it
                            int ch = buffer.byteAt(buffer.pos());
                            delimiterLineMalformed |= !CharsetUtil.isWhitespace((char) ch);
                            buffer.skip(1);
                        }
                        break;
                    }
                    fillBuffer();
                }
            }
            if (!eof && !buffer.hasBufferedData()) {
                // Find out whether anything follows the delimiter line
                fillBuffer();
            }
        }
    }

    /**
     * Whether the bytes of a line from an index are a delimiter of this stream, by the rules of its own search.
     */
    public boolean isDelimiter(ByteArrayBuffer line, int from) {
        int end = from + boundary.length;
        if (end > line.length()) {
            return false;
        }
        for (int i = 0; i < boundary.length; i++) {
            if (line.byteAt(from + i) != boundary[i]) {
                return false;
            }
        }
        return end == line.length()
            || CharsetUtil.isWhitespace((char) (line.byteAt(end) & 0xff))
            || (line.byteAt(end) == '-' && end + 1 < line.length() && line.byteAt(end + 1) == '-');
    }

    public boolean isLastPart() {
        return lastPart;
    }

    /**
     * Whether the delimiter line that ended this part holds more than transport padding after the
     * boundary, as {@code --boundary x} or {@code --boundary--x}. Such a line is still read as a
     * delimiter, the rest of it being ignored, but RFC 2046 does not allow it.
     *
     * @return true once a malformed delimiter line has been skipped
     */
    public boolean isDelimiterLineMalformed() {
        return delimiterLineMalformed;
    }

    public boolean eof() {
        return eof && !buffer.hasBufferedData();
    }

    @Override
    public String toString() {
        final StringBuilder buffer = new StringBuilder("MimeBoundaryInputStream, boundary ");
        for (byte b : boundary) {
            buffer.append((char) b);
        }
        return buffer.toString();
    }

    @Override
    public boolean unread(ByteArrayBuffer buf) {
        return false;
    }

    @Override
    public boolean unread(RecycledByteArrayBuffer buf) {
        return false;
    }
}
