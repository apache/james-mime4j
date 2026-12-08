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

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;

import org.apache.james.mime4j.util.BufferRecycler;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.RecycledByteArrayBuffer;

/**
 * Performs Quoted-Printable decoding on an underlying stream.
 */
public class QuotedPrintableInputStream extends InputStream {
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

    private static final int DEFAULT_BUFFER_SIZE = 1024 * 2;

    // Blanks listed in the "ignored blanks" warning, at most
    private static final int MAX_IGNORED_BLANKS_SHOWN = 64;

    private static final byte EQ = 0x3D;
    private static final byte CR = 0x0D;
    private static final byte LF = 0x0A;
    private static final byte SP = 0x20;

    // the value of each hexadecimal digit, as convert gives it; -1 for any other byte
    private static final int[] HEX = new int[256];

    static {
        for (int c = 0; c < 256; c++) {
            HEX[c] = -1;
        }
        for (int c = '0'; c <= '9'; c++) {
            HEX[c] = c - '0';
        }
        for (int c = 'A'; c <= 'F'; c++) {
            HEX[c] = 0xA + (c - 'A');
            HEX[c + ('a' - 'A')] = 0xA + (c - 'A');
        }
    }

    // Character.isWhitespace for each byte value, without the Unicode lookup
    private static final boolean[] WHITESPACE = new boolean[256];

    static {
        for (int i = 0; i < WHITESPACE.length; i++) {
            WHITESPACE[i] = Character.isWhitespace(i);
        }
    }

    private final byte[] singleByte = new byte[1];

    private final InputStream in;
    private final RecycledByteArrayBuffer decodedBuf;
    // next byte of decodedBuf to serve: draining from the front does not shift the buffer
    private int decodedPos = 0;
    private final RecycledByteArrayBuffer blanks;

    private final byte[] encoded;
    private int pos = 0; // current index into encoded buffer
    private int limit = 0; // current size of encoded buffer

    private boolean lastWasCR = false;
    private boolean closed;

    private final DecodeMonitor monitor;

    public QuotedPrintableInputStream(final InputStream in, DecodeMonitor monitor) {
        this(DEFAULT_BUFFER_SIZE, in, monitor);
    }

    protected QuotedPrintableInputStream(final int bufsize, final InputStream in, DecodeMonitor monitor) {
        super();
        this.in = in;
        BufferRecycler recycler = getBufferRecycler();
        this.encoded = recycler.allocByteBuffer(1, bufsize);
        this.decodedBuf = new RecycledByteArrayBuffer(recycler, 512);
        this.blanks = new RecycledByteArrayBuffer(recycler, 512);
        this.closed = false;
        this.monitor = monitor;
    }

    protected QuotedPrintableInputStream(final int bufsize, final InputStream in, boolean strict) {
        this(bufsize, in, strict ? DecodeMonitor.STRICT : DecodeMonitor.SILENT);
    }

    public QuotedPrintableInputStream(final InputStream in, boolean strict) {
        this(DEFAULT_BUFFER_SIZE, in, strict);
    }

    public QuotedPrintableInputStream(final InputStream in) {
        this(in, false);
    }

    /**
     * Terminates Quoted-Printable coded content. This method does NOT close
     * the underlying input stream.
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        getBufferRecycler().releaseByteBuffer(1, encoded);
        decodedBuf.release();
        blanks.release();
    }

    private int fillBuffer() throws IOException {
        // Compact buffer if needed
        if (pos < limit) {
            System.arraycopy(encoded, pos, encoded, 0, limit - pos);
            limit -= pos;
            pos = 0;
        } else {
            limit = 0;
            pos = 0;
        }

        int capacity = encoded.length - limit;
        if (capacity > 0) {
            int bytesRead = in.read(encoded, limit, capacity);
            if (bytesRead > 0) {
                limit += bytesRead;
            }
            return bytesRead;
        } else {
            return 0;
        }
    }

    private int getnext() {
        if (pos < limit) {
            byte b =  encoded[pos];
            pos++;
            return b & 0xFF;
        } else {
            return -1;
        }
    }

    private int peek(int i) {
        if (pos + i < limit) {
            return encoded[pos + i] & 0xFF;
        } else {
            return -1;
        }
    }

    private int transfer(
            final int b, final byte[] buffer, final int from, final int to, boolean keepblanks) throws IOException {
        int index = from;
        if (keepblanks && blanks.length() > 0) {
            int chunk = Math.min(blanks.length(), to - index);
            System.arraycopy(blanks.buffer(), 0, buffer, index, chunk);
            index += chunk;
            int remaining = blanks.length() - chunk;
            if (remaining > 0) {
                compactDecoded();
                decodedBuf.append(blanks.buffer(), chunk, remaining);
            }
            blanks.clear();
        } else if (blanks.length() > 0 && !keepblanks) {
            // The blanks stay pending: each bare CR comes here again with all of them, so the
            // message shows a bounded number of them, not the whole run each time
            int shown = Math.min(blanks.length(), MAX_IGNORED_BLANKS_SHOWN);
            StringBuilder sb = new StringBuilder(shown * 4 + 4);
            for (int i = 0; i < shown; i++) sb.append(" ").append(blanks.byteAt(i));
            if (shown < blanks.length()) sb.append(" ...");
            if (monitor.warn("ignored blanks", sb.toString()))
                throw new IOException("ignored blanks");
        }
        if (b != -1) {
            if (index < to) {
                buffer[index++] = (byte) b;
            } else {
                compactDecoded();
                decodedBuf.append(b);
            }
        }
        return index;
    }

    /**
     * Drops the bytes of decodedBuf already served. decodedBuf is only appended to once the
     * caller's buffer is full, after read0 drained it, so this moves nothing in practice.
     */
    private void compactDecoded() {
        if (decodedPos > 0) {
            decodedBuf.remove(0, decodedPos);
            decodedPos = 0;
        }
    }

    private int read0(final byte[] buffer, final int off, final int len) throws IOException {
        boolean eof = false;
        int to = off + len;
        int index = off;

        // check if a previous invocation left decoded content
        // Served from decodedPos: removing the served bytes from the front on every read moved
        // what is left each time, quadratic in a long run of blanks
        int available = decodedBuf.length() - decodedPos;
        if (available > 0) {
            int chunk = Math.min(available, to - index);
            System.arraycopy(decodedBuf.buffer(), decodedPos, buffer, index, chunk);
            decodedPos += chunk;
            index += chunk;
            if (decodedPos == decodedBuf.length()) {
                decodedBuf.clear();
                decodedPos = 0;
            }
        }

        while (index < to) {

            // '=' needs up to 3 bytes of look-ahead ("==" followed by CRLF)
            if (limit - pos < 4) {
                int bytesRead = fillBuffer();
                eof = bytesRead == -1;
            }

            // end of stream?
            if (limit - pos == 0 && eof) {
                return index == off ? -1 : index - off;
            }

            while (pos < limit && index < to) {
                if (!lastWasCR && blanks.length() == 0) {
                    // The common case: a run of plain bytes (neither blank, control nor '='), single
                    // spaces between them and well-formed escapes, with no blank held back, decoded
                    // with locals only. The byte that ends the run takes the general path below.
                    final byte[] src = encoded;
                    final int lim = limit;
                    int p = pos;
                    int i = index;
                    while (p < lim && i < to) {
                        int c = src[p] & 0xFF;
                        if (c > SP && c != EQ) {
                            buffer[i++] = (byte) c;
                            p++;
                        } else if (c == EQ) {
                            // "=XY" with both digits buffered: its value does not depend on what
                            // follows, so on the read sizes neither
                            if (p + 2 >= lim) {
                                break;
                            }
                            int upper = HEX[src[p + 1] & 0xFF];
                            int lower = HEX[src[p + 2] & 0xFF];
                            if ((upper | lower) < 0) {
                                break;
                            }
                            buffer[i++] = (byte) ((upper << 4) | lower);
                            p += 3;
                        } else if (c == SP && p + 1 < lim && i + 1 < to) {
                            // a single space between two plain bytes is not trailing
                            int next = src[p + 1] & 0xFF;
                            if (next <= SP || next == EQ) {
                                break;
                            }
                            buffer[i++] = SP;
                            buffer[i++] = (byte) next;
                            p += 2;
                        } else {
                            break;
                        }
                    }
                    pos = p;
                    index = i;
                    if (p == lim || i == to) {
                        continue;
                    }
                }
                int b = encoded[pos++] & 0xFF;

                if (!lastWasCR) {
                    if (b > SP) {
                        // The common case: a plain byte (neither blank, control nor '=') with no blank
                        // held back. transfer would write it as is.
                        if (b != EQ && blanks.length() == 0) {
                            buffer[index++] = (byte) b;
                            continue;
                        }
                    } else if (b != CR && b != LF && WHITESPACE[b]) {
                        // A single space between two plain bytes is not trailing: written along with
                        // the next byte instead of being held back in blanks
                        if (b == SP && pos < limit && to - index >= 2 && blanks.length() == 0) {
                            int next = encoded[pos] & 0xFF;
                            if (next > SP && next != EQ) {
                                buffer[index++] = SP;
                                buffer[index++] = (byte) next;
                                pos++;
                                continue;
                            }
                        }
                        // a blank, as below: held back as a possible trailing blank, along with the
                        // blanks that follow it in the buffer (no CR nor LF among them)
                        int start = pos - 1;
                        while (pos < limit) {
                            int c = encoded[pos] & 0xFF;
                            if (c == CR || c == LF || !WHITESPACE[c]) {
                                break;
                            }
                            pos++;
                        }
                        blanks.append(encoded, start, pos - start);
                        continue;
                    }
                }

                if (lastWasCR && b != LF) {
                    if (monitor.warn("Found CR without LF", "Leaving it as is")) {
                        throw new IOException("Found CR without LF");
                    }
                    index = transfer(CR, buffer, index, to, false);
                } else if (!lastWasCR && b == LF) {
                    if (monitor.warn("Found LF without CR", "Translating to CRLF")) {
                        throw new IOException("Found LF without CR");
                    }
                }

                if (b == CR) {
                    lastWasCR = true;
                    continue;
                } else {
                    lastWasCR = false;
                }

                if (b == LF) {
                    // at end of line
                    if (blanks.length() == 0) {
                        index = transfer(CR, buffer, index, to, false);
                        index = transfer(LF, buffer, index, to, false);
                    } else {
                        if (blanks.byteAt(0) != EQ) {
                            // hard line break
                            index = transfer(CR, buffer, index, to, false);
                            index = transfer(LF, buffer, index, to, false);
                        }
                    }
                    blanks.clear();
                } else if (b == EQ) {
                    if (limit - pos < 3 && !eof) {
                        // not enough buffered data: the decoding must not depend on the read sizes
                        pos--;
                        break;
                    }

                    // found special char '='
                    int b2 = getnext();
                    if (b2 == EQ) {
                        index = transfer(b2, buffer, index, to, true);
                        // deal with '==\r\n' brokenness
                        int bb1 = peek(0);
                        int bb2 = peek(1);
                        if (bb1 == LF || (bb1 == CR && bb2 == LF)) {
                            monitor.warn("Unexpected ==EOL encountered", "== 0x"+bb1+" 0x"+bb2);
                            blanks.append(b2);
                        } else {
                            monitor.warn("Unexpected == encountered", "==");
                        }
                    } else if (b2 != -1 && WHITESPACE[b2]) {
                        // soft line break
                        int b3 = peek(0);
                        if (!(b2 == CR && b3 == LF)) {
                            if (monitor.warn("Found non-standard soft line break", "Translating to soft line break")) {
                                throw new IOException("Non-standard soft line break");
                            }
                        }
                        if (b3 == LF) {
                            lastWasCR = b2 == CR;
                        }
                        index = transfer(-1, buffer, index, to, true);
                        if (b2 != LF) {
                            blanks.append(b);
                            blanks.append(b2);
                        }
                    } else {
                        int b3 = getnext();
                        int upper = convert(b2);
                        int lower = convert(b3);
                        if (upper < 0 || lower < 0) {
                            monitor.warn("Malformed encoded value encountered", "leaving "+((char) EQ)+((char) b2)+((char) b3)+" as is");
                            // TODO see MIME4J-160
                            index = transfer(EQ, buffer, index, to, true);
                            index = transfer(b2, buffer, index, to, false);
                            if (b3 != -1) {
                                // b3 may be a line break or a blank: give it the usual handling
                                pos--;
                            }
                        } else {
                            index = transfer((upper << 4) | lower, buffer, index, to, true);
                        }
                    }
                } else if (WHITESPACE[b]) {
                    blanks.append(b);
                } else {
                    index = transfer(b & 0xFF, buffer, index, to, true);
                }
            }
        }
        return to - off;
    }

    /**
     * Converts '0' => 0, 'A' => 10, etc.
     * @param c ASCII character value.
     * @return Numeric value of hexadecimal character.
     */
    private int convert(int c) {
        if (c >= '0' && c <= '9') {
            return (c - '0');
        } else if (c >= 'A' && c <= 'F') {
            return (0xA + (c - 'A'));
        } else if (c >= 'a' && c <= 'f') {
            return (0xA + (c - 'a'));
        } else {
            return -1;
        }
    }

    @Override
    public int read() throws IOException {
        if (closed) {
            throw new IOException("Stream has been closed");
        }
        for (;;) {
            int bytes = read(singleByte, 0, 1);
            if (bytes == -1) {
                return -1;
            }
            if (bytes == 1) {
                return singleByte[0] & 0xff;
            }
        }
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (closed) {
            throw new IOException("Stream has been closed");
        }
        return read0(b, off, len);
    }

}
