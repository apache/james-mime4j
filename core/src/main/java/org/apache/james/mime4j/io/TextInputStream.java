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

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;

/**
 * {@link InputStream} backed by {@link CharSequence}.
 */
class TextInputStream extends InputStream {

    // chars copied at once from the text into the window: enough to amortize an encode call,
    // small enough not to weigh on the allocation of each body written
    private static final int WINDOW_SIZE = 256;
    // chars available() looks at: a bounded cost per call, whatever the length of the text
    private static final int AVAILABLE_HORIZON = 64 * 1024;

    private final CharsetEncoder encoder;
    private final CharSequence text;
    private final int length;
    // The encoder reads an array-backed window rather than CharBuffer.wrap(text): for a read-only
    // CharBuffer the JDK encoders take their char-by-char loop, without the ASCII fast path.
    private final char[] window;
    // the chars of the window not encoded yet
    private final CharBuffer cbuf;
    // index in text of the first char not copied into the window
    private int textPos;
    // grown when it cannot hold the bytes of a single char, or the end of a stateful encoding
    private ByteBuffer bbuf;

    // bytes read or skipped since the start of the text
    private long bytePos;
    // bytePos at mark(), -1 when none
    private long mark = -1;
    // encode(..., true) consumed all the input
    private boolean encoded;
    // flush wrote the final bytes of a stateful encoding, such as the ESC ( B of ISO-2022-JP
    private boolean flushed;

    TextInputStream(final CharSequence s, final Charset charset, int bufferSize) {
        super();
        this.encoder = charset.newEncoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE);
        this.bbuf = ByteBuffer.allocate(bufferSize);
        this.bbuf.flip();
        this.text = s;
        this.length = s.length();
        this.window = new char[Math.max(2, Math.min(this.length, WINDOW_SIZE))];
        this.cbuf = CharBuffer.wrap(this.window);
        this.cbuf.limit(0);
        this.textPos = 0;
    }

    // index in text of the first char not encoded yet
    private int position() {
        return this.textPos - this.cbuf.remaining();
    }

    // Moves the chars not encoded yet (a high surrogate waiting for its low one) to the start of
    // the window, and fills the rest from the text
    private void refillWindow() {
        int remaining = this.cbuf.remaining();
        System.arraycopy(this.window, this.cbuf.position(), this.window, 0, remaining);
        int n = Math.min(this.window.length - remaining, this.length - this.textPos);
        if (this.text instanceof String) {
            ((String) this.text).getChars(this.textPos, this.textPos + n, this.window, remaining);
        } else {
            for (int i = 0; i < n; i++) {
                this.window[remaining + i] = this.text.charAt(this.textPos + i);
            }
        }
        this.textPos += n;
        this.cbuf.clear();
        this.cbuf.limit(remaining + n);
    }

    // Forgets the window and goes on encoding from the given index of the text
    private void moveTo(int pos) {
        this.textPos = pos;
        this.cbuf.clear();
        this.cbuf.limit(0);
    }

    private void fillBuffer() throws CharacterCodingException {
        this.bbuf.compact();
        while (!this.encoded) {
            if (!this.cbuf.hasRemaining()) {
                refillWindow();
            }
            boolean endOfInput = this.textPos == this.length;
            CoderResult result = this.encoder.encode(this.cbuf, this.bbuf, endOfInput);
            if (result.isError()) {
                result.throwException();
            }
            if (!result.isUnderflow()) {
                if (this.bbuf.position() == 0) {
                    // nothing written: the buffer cannot hold the bytes of the next char
                    growBuffer();
                    continue;
                }
                // the byte buffer is full
                break;
            }
            if (endOfInput) {
                this.encoded = true;
            } else {
                // the window is consumed, but for a char the encoder needs the next one for
                refillWindow();
            }
        }
        while (this.encoded && !this.flushed) {
            CoderResult result = this.encoder.flush(this.bbuf);
            if (result.isError()) {
                result.throwException();
            }
            this.flushed = result.isUnderflow();
            if (!this.flushed && this.bbuf.position() == 0) {
                // nothing written: the buffer cannot hold the final bytes
                growBuffer();
                continue;
            }
            break;
        }
        this.bbuf.flip();
    }

    // Called in write mode with nothing written: no byte is lost
    private void growBuffer() {
        this.bbuf = ByteBuffer.allocate(Math.max(8, this.bbuf.capacity() * 2));
    }

    private boolean atEnd() {
        return !this.bbuf.hasRemaining() && this.flushed;
    }

    /**
     * Reads up to len bytes. At the end of the stream this returns -1 even when len is 0, as
     * {@link java.io.ByteArrayInputStream} does (MIME4J-241); before the end, a len of 0 returns 0.
     */
    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (b == null) {
            throw new NullPointerException();
        }
        // len > b.length - off rather than off + len > b.length, which overflows
        if (off < 0 || len < 0 || len > b.length - off) {
            throw new IndexOutOfBoundsException();
        }
        if (atEnd()) {
            return -1;
        }
        int bytesRead = 0;
        while (len > 0) {
            if (this.bbuf.hasRemaining()) {
                int chunk = Math.min(this.bbuf.remaining(), len);
                this.bbuf.get(b, off, chunk);
                this.bytePos += chunk;
                off += chunk;
                len -= chunk;
                bytesRead += chunk;
            } else {
                fillBuffer();
                if (atEnd()) {
                    break;
                }
            }
        }
        if (bytesRead > 0) {
            return bytesRead;
        } else {
            if (atEnd()) {
                return -1;
            } else {
                return bytesRead;
            }
        }
    }

    @Override
    public int read() throws IOException {
        for (;;) {
            if (this.bbuf.hasRemaining()) {
                this.bytePos++;
                return this.bbuf.get() & 0xFF;
            } else {
                fillBuffer();
                if (atEnd()) {
                    return -1;
                }
            }
        }
    }

    @Override
    public int read(byte[] b) throws IOException {
        return read(b, 0, b.length);
    }

    @Override
    public long skip(long n) throws IOException {
        return discard(n);
    }

    // Skips up to n bytes: the encoded bytes not read yet, then the bytes of the chars after them
    private long discard(long n) throws IOException {
        long skipped = 0;
        while (skipped < n) {
            if (this.bbuf.hasRemaining()) {
                int chunk = (int) Math.min(this.bbuf.remaining(), n - skipped);
                this.bbuf.position(this.bbuf.position() + chunk);
                this.bytePos += chunk;
                skipped += chunk;
            } else {
                fillBuffer();
                if (atEnd()) {
                    break;
                }
            }
        }
        return skipped;
    }

    /**
     * The encoded bytes not read yet, plus one per code point of the next chars not encoded yet,
     * up to {@link #AVAILABLE_HORIZON} chars: a code point (a char, or a surrogate pair) encodes
     * to one byte at least, even when it is replaced, so this does not exceed what can be read.
     * One per char would: an unmappable surrogate pair is replaced by a single byte in US-ASCII.
     */
    @Override
    public int available() throws IOException {
        int pos = position();
        int end = (int) Math.min(this.length, (long) pos + AVAILABLE_HORIZON);
        if (end < this.length && end > pos && Character.isHighSurrogate(this.text.charAt(end - 1))) {
            // counted alone, the high surrogate of a pair cut by the horizon would add one
            end--;
        }
        long available = (long) this.bbuf.remaining() + Character.codePointCount(this.text, pos, end);
        return (int) Math.min(Integer.MAX_VALUE, available);
    }

    /**
     * Marks the byte about to be read. The bytes are not kept: {@link #reset()} encodes the
     * text again, so readlimit does not apply.
     */
    @Override
    public void mark(int readlimit) {
        this.mark = this.bytePos;
    }

    /**
     * Encodes the text again from its start and skips the bytes before the mark: the encoding
     * restarts where a stateful charset is in its initial state, and gives the same bytes. The
     * mark stays valid: each reset goes back to it, until the next {@link #mark(int)}.
     */
    @Override
    public void reset() throws IOException {
        if (this.mark != -1) {
            long target = this.mark;
            moveTo(0);
            this.encoder.reset();
            this.encoded = false;
            this.flushed = false;
            this.bbuf.clear();
            this.bbuf.flip();
            this.bytePos = 0;
            discard(target);
        }
    }

    @Override
    public boolean markSupported() {
        return true;
    }

    @Override
    public void close() throws IOException {
    }

}
