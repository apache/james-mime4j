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

import org.apache.james.mime4j.util.BufferRecycler;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.RecycledByteArrayBuffer;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Input buffer that can be used to search for patterns using Quick Search
 * algorithm in data read from an {@link InputStream}.
 */
public class BufferedLineReaderInputStream extends LineReaderInputStream {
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

    private static final byte[] EMPTY_BYTES = new byte[0];
    private static final ByteBuffer EMPTY_LONGS = longs(EMPTY_BYTES);

    private boolean truncated;
    private boolean released;

    private byte[] buffer;
    // buffer as longs, for the scans: made once per array, a view per scan would only be free when the JIT removes it
    private ByteBuffer longs;
    // the last line read may hold a CR that does not end it
    private boolean bareCr;
    private int bufpos;
    private int buflen;
    private int[] shiftTable;
    private byte[] cachedShiftPattern;

    private final int maxLineLen;

    public BufferedLineReaderInputStream(
            final InputStream instream,
            int buffersize,
            int maxLineLen) {
        super(instream);
        if (instream == null) {
            throw new IllegalArgumentException("Input stream may not be null");
        }
        if (buffersize <= 0) {
            throw new IllegalArgumentException("Buffer size may not be negative or zero");
        }
        BufferRecycler bufferRecycler = getBufferRecycler();
        setBuffer(bufferRecycler.allocByteBuffer(0, buffersize));
        this.bufpos = 0;
        this.buflen = 0;
        this.maxLineLen = maxLineLen;
        this.truncated = false;
        this.shiftTable = bufferRecycler.allocintBuffer(256);
    }

    public BufferedLineReaderInputStream(
            final InputStream instream,
            int buffersize) {
        this(instream, buffersize, -1);
    }

    private void expand(int newlen) {
        byte newbuffer[] = new byte[newlen];
        int len = bufferLen();
        if (len > 0) {
            System.arraycopy(this.buffer, this.bufpos, newbuffer, this.bufpos, len);
        }
        setBuffer(newbuffer);
    }

    private void setBuffer(byte[] newbuffer) {
        this.buffer = newbuffer;
        this.longs = longs(newbuffer);
    }

    /** The view of an array that {@link #indexOf(ByteBuffer, byte, int, int)} and the like read. */
    static ByteBuffer longs(byte[] array) {
        return ByteBuffer.wrap(array).order(ByteOrder.LITTLE_ENDIAN);
    }

    public void ensureCapacity(int len) {
        if (len > this.buffer.length) {
            expand(len);
        }
    }

    public int fillBuffer() throws IOException {
        if (this.truncated) {
            // stop(): nothing more is read from the source
            return -1;
        }
        // compact the buffer if necessary
        if (this.bufpos > 0) { // could swtich to (this.buffer.length / 2) but needs a 4*boundary capacity, then (instead of 2).
            int len = bufferLen();
            if (len > 0) {
                System.arraycopy(this.buffer, this.bufpos, this.buffer, 0, len);
            }
            this.bufpos = 0;
            this.buflen = len;
        }
        int l;
        int off = this.buflen;
        int len = this.buffer.length - off;
        l = in.read(this.buffer, off, len);
        if (l == -1) {
            return -1;
        } else {
            this.buflen = off + l;
            return l;
        }
    }

    private int bufferLen() {
        return this.buflen - this.bufpos;
    }

    public boolean hasBufferedData() {
        return bufferLen() > 0;
    }

    public void truncate() {
        clear();
        this.truncated = true;
    }

    public void release() {
        if (released) {
            return;
        }
        released = true;
        BufferRecycler bufferRecycler = getBufferRecycler();
        bufferRecycler.releaseByteBuffer(0, buffer);
        bufferRecycler.releaseIntBuffer(shiftTable);
        // The arrays may now be handed to another stream: never read nor write them again
        this.buffer = EMPTY_BYTES;
        this.longs = EMPTY_LONGS;
        // No new table: a released stream searches nothing (see indexOf)
        this.shiftTable = null;
        this.cachedShiftPattern = null;
        this.bufpos = 0;
        this.buflen = 0;
        this.truncated = true;
    }

    protected boolean readAllowed() {
        return !this.truncated;
    }

    @Override
    public int read() throws IOException {
        if (!readAllowed()) return -1;
        int noRead;
        while (!hasBufferedData()) {
            noRead = fillBuffer();
            if (noRead == -1) {
                return -1;
            }
        }
        return this.buffer[this.bufpos++] & 0xff;
    }

    @Override
    public int read(final byte[] b, int off, int len) throws IOException {
        if (!readAllowed()) return -1;
        if (b == null) {
            return 0;
        }
        int noRead;
        while (!hasBufferedData()) {
            noRead = fillBuffer();
            if (noRead == -1) {
                return -1;
            }
        }
        int chunk = bufferLen();
        if (chunk > len) {
            chunk = len;
        }
        System.arraycopy(this.buffer, this.bufpos, b, off, chunk);
        this.bufpos += chunk;
        return chunk;
    }

    @Override
    public int read(final byte[] b) throws IOException {
        if (!readAllowed()) return -1;
        if (b == null) {
            return 0;
        }
        return read(b, 0, b.length);
    }

    @Override
    public boolean markSupported() {
        return false;
    }

    @Override
    public int readLine(final ByteArrayBuffer dst)
            throws MaxLineLimitException, IOException {
        return readLine(dst, -1);
    }

    @Override
    public int readLine(final ByteArrayBuffer dst, int maxLen)
            throws MaxLineLimitException, IOException {
        if (dst == null) {
            throw new IllegalArgumentException("Buffer may not be null");
        }
        if (!readAllowed()) return -1;

        int total = 0;
        boolean found = false;
        int bytesRead = 0;
        startLine();
        while (!found) {
            if (!hasBufferedData()) {
                bytesRead = fillBuffer();
                if (bytesRead == -1) {
                    break;
                }
            }
            int i = endOfLine(length());
            int chunk;
            if (i != -1) {
                found = true;
                chunk = i + 1 - pos();
            } else {
                chunk = length();
            }
            if (chunk > 0) {
                dst.append(buf(), pos(), chunk);
                skip(chunk);
                total += chunk;
            }
            if (exceedsMaxLineLen(dst, this.maxLineLen)) {
                throw new MaxLineLimitException("Maximum line length limit (" + this.maxLineLen +") exceeded");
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

    /**
     * Implements quick search algorithm as published by
     * <p>
     * SUNDAY D.M., 1990,
     * A very fast substring search algorithm,
     * Communications of the ACM . 33(8):132-142.
     * </p>
     */
    public int indexOf(final byte[] pattern, int off, int len) {
        if (pattern == null) {
            throw new IllegalArgumentException("Pattern may not be null");
        }
        if (off < this.bufpos || len < 0 || off + len > this.buflen) {
            throw new IndexOutOfBoundsException("looking for "+off+"("+len+")"+" in "+bufpos+"/"+buflen);
        }
        if (len < pattern.length || released) {
            // Released: the shift table went back to the recycler, and the buffer is empty
            return -1;
        }


        if (pattern != cachedShiftPattern) {
            for (int i = 0; i < shiftTable.length; i++) {
                shiftTable[i] = pattern.length + 1;
            }
            for (int i = 0; i < pattern.length; i++) {
                int x = pattern[i] & 0xff;
                shiftTable[x] = pattern.length - i;
            }
            cachedShiftPattern = pattern;
        }

        int j = 0;
        while (j <= len - pattern.length) {
            int cur = off + j;
            boolean match = true;
            for (int i = 0; i < pattern.length; i++) {
                if (this.buffer[cur + i] != pattern[i]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return cur;
            }

            int pos = cur + pattern.length;
            if (pos >= this.buffer.length) {
                break;
            }
            int x = this.buffer[pos] & 0xff;
            j += shiftTable[x];
        }
        return -1;
    }

    /**
     * Implements quick search algorithm as published by
     * <p>
     * SUNDAY D.M., 1990,
     * A very fast substring search algorithm,
     * Communications of the ACM . 33(8):132-142.
     * </p>
     */
    public int indexOf(final byte[] pattern) {
        return indexOf(pattern, this.bufpos, this.buflen - this.bufpos);
    }

    public int indexOf(byte b, int off, int len) {
        if (off < this.bufpos || len < 0 || off + len > this.buflen) {
            throw new IndexOutOfBoundsException();
        }
        return indexOf(this.longs, b, off, off + len);
    }

    private static final boolean FAST_LONG_READS = !System.getProperty("java.specification.version", "1.8").startsWith("1.");
    private static final long LOW_BITS = 0x0101010101010101L;
    private static final long HIGH_BITS = 0x8080808080808080L;

    /**
     * The index of the first b in [from, to) of an array given by its {@link #longs(byte[])}, or -1. A long stretch is scanned eight
     * bytes at a time where the JDK reads a long at once (Java 9 and later): the bytes equal
     * to b become zero bytes, and the "has a zero byte" test finds the first of them. Bytes
     * after a zero byte may test as zero too, but never the bytes before it, so the index
     * returned is exact.
     */
    static int indexOf(ByteBuffer longs, byte b, int from, int to) {
        int i = from;
        if (FAST_LONG_READS && to - from >= 16) {
            final long pattern = (b & 0xffL) * LOW_BITS;
            for (; i <= to - 8; i += 8) {
                long x = longs.getLong(i) ^ pattern;
                long t = (x - LOW_BITS) & ~x & HIGH_BITS;
                if (t != 0) {
                    // little endian: the lowest set bit is in the first matching byte
                    return i + (Long.numberOfTrailingZeros(t) >>> 3);
                }
            }
        }
        final byte[] buffer = longs.array();
        for (; i < to; i++) {
            if (buffer[i] == b) {
                return i;
            }
        }
        return -1;
    }

    private static final long CR_BYTES = '\r' * LOW_BITS;

    void startLine() {
        this.bareCr = false;
    }

    @Override
    public boolean mayHoldBareCr() {
        return this.bareCr;
    }

    /**
     * The index of the first LF of the next len bytes, or -1, as {@link #indexOf(byte, int, int)}. The
     * same pass looks for the CRs before it: {@link #mayHoldBareCr()} is then true when there is one that
     * is not right before the LF, or when there is one and no LF, which may come in the next read.
     */
    int endOfLine(int len) {
        final int from = this.bufpos;
        final int to = from + len;
        int i = from;
        // the first CR: the usual line has one, right before its LF
        int cr = -1;
        if (FAST_LONG_READS && len >= 16) {
            final ByteBuffer longs = this.longs;
            for (; i <= to - 8; i += 8) {
                long x = longs.getLong(i);
                long lf = x ^ LF_BYTES;
                long c = x ^ CR_BYTES;
                lf = (lf - LOW_BITS) & ~lf & HIGH_BITS;
                c = (c - LOW_BITS) & ~c & HIGH_BITS;
                // One test for the two bytes: it is only true at the end of the usual line
                if ((lf | c) != 0) {
                    // The lowest bit of each is exact, see indexOf
                    if (c != 0 && cr == -1) {
                        cr = i + (Long.numberOfTrailingZeros(c) >>> 3);
                    }
                    if (lf != 0) {
                        return endOfLine(i + (Long.numberOfTrailingZeros(lf) >>> 3), cr);
                    }
                }
            }
        }
        final byte[] buffer = this.buffer;
        for (; i < to; i++) {
            byte b = buffer[i];
            if (b == '\n') {
                return endOfLine(i, cr);
            }
            if (b == '\r' && cr == -1) {
                cr = i;
            }
        }
        this.bareCr |= cr != -1;
        return -1;
    }

    private int endOfLine(int lf, int cr) {
        // A CR after the LF belongs to the next line
        this.bareCr |= cr != -1 && cr < lf - 1;
        return lf;
    }

    private static final long SEVEN_BITS = 0x7f7f7f7f7f7f7f7fL;
    private static final long LF_BYTES = '\n' * LOW_BITS;
    private static final long DASH_BYTES = '-' * LOW_BITS;

    /**
     * The 0x80 bits of the zero bytes of x, and no other bit: unlike the test of
     * {@link #indexOf(ByteBuffer, byte, int, int)}, a byte after a zero byte is not flagged.
     */
    private static long zeroBytes(long x) {
        return ~(((x & SEVEN_BITS) + SEVEN_BITS) | x | SEVEN_BITS);
    }

    /**
     * The index of the first LF of [from, to - 1) followed by '-', or -1: the line starts
     * that may begin a MIME delimiter. Eight positions are tested per turn where the JDK reads a
     * long at once (Java 9 and later): the LFs of the word at i and the dashes of the word at
     * i + 1 become zero bytes, and a position holding both is a match. Most content has few dashes,
     * Base64 none: 32 positions without any are passed with one test.
     */
    static int indexOfLfDash(ByteBuffer longs, int from, int to) {
        int i = from;
        if (FAST_LONG_READS && to - from >= 17) {
            for (; i <= to - 9; i += 8) {
                while (i <= to - 33 && !mayHoldDash(longs, i + 1)) {
                    i += 32;
                }
                if (i > to - 9) {
                    break;
                }
                long t = zeroBytes(longs.getLong(i) ^ LF_BYTES) & zeroBytes(longs.getLong(i + 1) ^ DASH_BYTES);
                if (t != 0) {
                    // little endian: the lowest set bit is in the first match
                    return i + (Long.numberOfTrailingZeros(t) >>> 3);
                }
            }
        }
        final byte[] buffer = longs.array();
        for (; i < to - 1; i++) {
            if (buffer[i] == '\n' && buffer[i + 1] == '-') {
                return i;
            }
        }
        return -1;
    }

    /** Whether one of the 32 bytes from i on is a dash: never false when there is one. */
    private static boolean mayHoldDash(ByteBuffer longs, int i) {
        long a = longs.getLong(i) ^ DASH_BYTES;
        long b = longs.getLong(i + 8) ^ DASH_BYTES;
        long c = longs.getLong(i + 16) ^ DASH_BYTES;
        long d = longs.getLong(i + 24) ^ DASH_BYTES;
        return (((a - LOW_BITS) & ~a | (b - LOW_BITS) & ~b | (c - LOW_BITS) & ~c | (d - LOW_BITS) & ~d) & HIGH_BITS) != 0;
    }

    public int indexOf(byte b) {
        return indexOf(b, this.bufpos, bufferLen());
    }

    public int byteAt(int pos) {
        if (pos < this.bufpos || pos > this.buflen) {
            throw new IndexOutOfBoundsException("looking for "+pos+" in "+bufpos+"/"+buflen);
        }
        return this.buffer[pos] & 0xff;
    }

    protected byte[] buf() {
        return this.buffer;
    }

    /** The {@link #longs(byte[])} of {@link #buf()}. */
    ByteBuffer longs() {
        return this.longs;
    }

    protected int pos() {
        return this.bufpos;
    }

    protected int limit() {
        return this.buflen;
    }

    protected int length() {
        return bufferLen();
    }

    public int capacity() {
        return this.buffer.length;
    }

    protected int skip(int n) {
        int chunk = Math.min(n, bufferLen());
        this.bufpos += chunk;
        return chunk;
    }

    private void clear() {
        this.bufpos = 0;
        this.buflen = 0;
    }

    @Override
    public String toString() {
        StringBuilder buffer = new StringBuilder();
        buffer.append("[pos: ");
        buffer.append(this.bufpos);
        buffer.append("]");
        buffer.append("[limit: ");
        buffer.append(this.buflen);
        buffer.append("]");
        buffer.append("[");
        for (int i = this.bufpos; i < this.buflen; i++) {
            buffer.append((char) this.buffer[i]);
        }
        buffer.append("]");
        return buffer.toString();
    }

    @Override
    public boolean unread(ByteArrayBuffer buf) {
        if (!this.truncated) {
            prepend(buf.buffer(), buf.length());
        }
        // else truncated by stop(): the bytes are dropped, as the rest of the buffer
        return true;
    }

    @Override
    public boolean unread(RecycledByteArrayBuffer buf) {
        if (!this.truncated) {
            prepend(buf.buffer(), buf.length());
        }
        return true;
    }

    /**
     * Copies the given bytes in front of the buffered data, so that the buffer keeps owning its
     * array and the following reads and refills see one contiguous buffer.
     */
    private void prepend(byte[] bytes, int len) {
        if (len <= this.bufpos) {
            this.bufpos -= len;
        } else {
            int remaining = bufferLen();
            byte[] target = this.buffer;
            if (len + remaining > this.buffer.length) {
                target = new byte[len + remaining];
            }
            System.arraycopy(this.buffer, this.bufpos, target, len, remaining);
            if (target != this.buffer) {
                setBuffer(target);
            }
            this.bufpos = 0;
            this.buflen = len + remaining;
        }
        System.arraycopy(bytes, 0, this.buffer, this.bufpos, len);
    }

}
