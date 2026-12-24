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

import java.lang.ref.SoftReference;
import java.util.BitSet;

import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.io.MaxHeaderLengthLimitException;
import org.apache.james.mime4j.util.BufferRecycler;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.CharsetUtil;
import org.apache.james.mime4j.util.RecycledByteArrayBuffer;

/**
 * Default implementation of {@link FieldBuilder}.
 *
 */
public class DefaultFieldBuilder implements FieldBuilder {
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

    private static final BitSet FIELD_CHARS = new BitSet();

    static {
        for (int i = 0x21; i <= 0x39; i++) {
            FIELD_CHARS.set(i);
        }
        for (int i = 0x3b; i <= 0x7e; i++) {
            FIELD_CHARS.set(i);
        }
    }

    private static final int BUFFER_CAPACITY = 4096;

    private RecycledByteArrayBuffer buf;
    // The recycler buf came from: that of the thread that took it
    private BufferRecycler recycler;
    private boolean released;
    private final int maxlen;
    private int measuredLength;

    public DefaultFieldBuilder(int maxlen) {
        takeBuffer();
        this.maxlen = maxlen;
    }

    private void takeBuffer() {
        this.recycler = getBufferRecycler();
        this.buf = new RecycledByteArrayBuffer(this.recycler, BUFFER_CAPACITY);
    }

    public void reset() {
        if (this.released) {
            // Released at the end of a parse, which a new one follows: take a buffer from the
            // recycler again, rather than growing the released one as plain arrays
            takeBuffer();
            this.released = false;
        } else {
            this.buf.clear();
        }
        this.measuredLength = 0;
    }

    public void append(final ByteArrayBuffer line) throws MaxHeaderLengthLimitException {
        if (line == null) {
            return;
        }
        int len = line.length();
        // Count each line as if it ended with a single LF: a field accepted with LF line ends
        // is also accepted once written with CRLF
        int measured = len;
        if (len > 1 && line.byteAt(len - 1) == '\n' && line.byteAt(len - 2) == '\r') {
            measured--;
        }
        // A field of exactly maxlen bytes is accepted
        if (this.maxlen > 0 && this.measuredLength + measured > this.maxlen) {
            throw new MaxHeaderLengthLimitException("Maximum header length limit (" + this.maxlen + ") exceeded");
        }
        this.measuredLength += measured;
        this.buf.append(line.buffer(), 0, line.length());
    }

    public RawField build() throws MimeException {
        int len = this.buf.length();
        if (len > 0) {
            if (this.buf.byteAt(len - 1) == '\n') {
                len --;
            }
            if (this.buf.byteAt(len - 1) == '\r') {
                len --;
            }
        }
        if (len > 0 && CharsetUtil.isWhitespace((char) (this.buf.byteAt(0) & 0xff))) {
            // Only the first line of a header can start a field with whitespace: it continues no field
            throw new MimeException("Folded line without a MIME field to continue");
        }
        ByteArrayBuffer copy = new ByteArrayBuffer(this.buf.buffer(), len, false);
        RawField field = RawFieldParser.DEFAULT.parseField(copy);
        String name = field.getName();
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (!FIELD_CHARS.get(ch)) {
                throw new MimeException("MIME field name contains illegal characters: "
                        + field.getName());
            }
        }
        return field;
    }

    public RecycledByteArrayBuffer getRaw() {
        return this.buf;
    }

    /**
     * Gives the buffer back to the recycler: it is called once a parse is over, at the end of the
     * stream or on stop. It may be called more than once, and the next {@link #reset()} takes a
     * buffer again. The recycler belongs to the thread the buffer was taken on and is not thread
     * safe: on another thread, such as a parse handed to an executor, the buffer is dropped.
     */
    public void release() {
        this.released = true;
        SoftReference<BufferRecycler> ref = _recyclerRef.get();
        if (ref != null && ref.get() == this.recycler) {
            this.buf.release();
        } else {
            this.buf.discard();
        }
    }

}
