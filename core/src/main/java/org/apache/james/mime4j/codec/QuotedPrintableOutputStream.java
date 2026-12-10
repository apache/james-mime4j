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

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;


/**
 * Performs Quoted-Printable encoding on an underlying stream.
 *
 * Encodes every "required" char plus the dot ".". We encode the dot
 * by default because this is a workaround for some "filter"/"antivirus"
 * "old mua" having issues with dots at the beginning or the end of a
 * qp encode line (maybe a bad dot-destuffing algo).
 *
 * A dash "-" that would start an output line is encoded too, so that the
 * encoded data never holds a multipart delimiter, whatever the boundary
 * (RFC 2046 section 5.1.1).
 */
public class QuotedPrintableOutputStream extends FilterOutputStream {

    private static final int DEFAULT_BUFFER_SIZE = 1024 * 3;

    private static final byte TB = 0x09;
    private static final byte SP = 0x20;
    private static final byte EQ = 0x3D;
    private static final byte DOT = 0x2E;
    private static final byte DASH = 0x2D;
    private static final byte CR = 0x0D;
    private static final byte LF = 0x0A;
    private static final byte QUOTED_PRINTABLE_LAST_PLAIN = 0x7E;
    private static final int QUOTED_PRINTABLE_MAX_LINE_LENGTH = 76;
    // the slot QuotedPrintableInputStream takes its encoded bytes from
    private static final int RECYCLER_SLOT = 1;
    // a larger buffer is not taken from the pool nor given back to it: it would stay there
    private static final int MAX_RECYCLED_SIZE = 8192;
    private static final int QUOTED_PRINTABLE_OCTETS_PER_ESCAPE = 3;
    private static final byte[] HEX_DIGITS = {
        '0','1','2','3','4','5','6','7','8','9','A','B','C','D','E','F'};

    // From the per-thread pool of QuotedPrintableInputStream, given back on close(): it may be
    // longer than asked and hold bytes of an earlier stream past outputIndex
    private final byte[] outBuffer;
    // bytes written to out at once, the size asked for
    private final int capacity;
    private final boolean binary;

    private boolean pendingSpace;
    private boolean pendingTab;
    private boolean pendingCR;
    private int nextSoftBreak;
    private int outputIndex;
    // nothing written yet on the current output line
    private boolean lineStart = true;

    private boolean closed = false;

    private final byte[] singleByte = new byte[1];

    public QuotedPrintableOutputStream(int bufsize, OutputStream out, boolean binary) {
        super(out);
        if (bufsize <= 0) {
            throw new IllegalArgumentException("Buffer size must be positive: " + bufsize);
        }
        this.outBuffer = bufsize <= MAX_RECYCLED_SIZE
            ? QuotedPrintableInputStream.getBufferRecycler().allocByteBuffer(RECYCLER_SLOT, bufsize)
            : new byte[bufsize];
        this.capacity = bufsize;
        this.binary = binary;
        this.pendingSpace = false;
        this.pendingTab = false;
        this.pendingCR = false;
        this.outputIndex = 0;
        this.nextSoftBreak = QUOTED_PRINTABLE_MAX_LINE_LENGTH + 1;
    }

    public QuotedPrintableOutputStream(OutputStream out, boolean binary) {
        this(DEFAULT_BUFFER_SIZE, out, binary);
    }

    private void encodeChunk(byte[] buffer, int off, int len) throws IOException {
        final int end = off + len;
        int i = off;
        while (i < end) {
            if (!pendingSpace && !pendingTab && !pendingCR) {
                i = copyPlainRun(buffer, i, end);
                if (i == end) {
                    break;
                }
            }
            encode(buffer[i++]);
        }
    }

    /**
     * Copies the run of plain bytes starting at buffer[i], with nothing pending, the way plain()
     * would one by one, and returns the index of the first byte left to encode(). The run stops
     * before any byte plain() does not write as it is (blanks, line breaks, controls, non
     * US-ASCII, '=', '.', a dash that would start a line) and before a soft break is due, so
     * that these keep their single place in encode().
     */
    private int copyPlainRun(byte[] buffer, int i, int end) throws IOException {
        final byte[] ob = outBuffer;
        int o = outputIndex;
        int softBreakIn = nextSoftBreak;
        boolean atLineStart = lineStart;
        while (i < end) {
            final byte c = buffer[i];
            // a byte of 0x80 or more is negative: c <= SP sends it to encode() too
            if (c <= SP || c > QUOTED_PRINTABLE_LAST_PLAIN || c == EQ || c == DOT
                    || (c == DASH && atLineStart) || softBreakIn <= 2) {
                break;
            }
            ob[o++] = c;
            softBreakIn--;
            atLineStart = false;
            i++;
            if (o == capacity) {
                outputIndex = o;
                nextSoftBreak = softBreakIn;
                lineStart = atLineStart;
                flushOutput();
                o = 0;
            }
        }
        outputIndex = o;
        nextSoftBreak = softBreakIn;
        lineStart = atLineStart;
        return i;
    }

    private void completeEncoding() throws IOException {
        if (!pendingCR && (pendingSpace || pendingTab)) {
            // whitespace that ends the content ends an encoded line: it must be encoded
            escape(pendingSpace ? SP : TB);
            clearPending();
        }
        writePending();
        flushOutput();
    }

    private void writePending() throws IOException {
        if (!pendingSpace && !pendingTab && !pendingCR) {
            return;
        }
        if (pendingSpace) {
            plain(SP);
        } else if (pendingTab) {
            plain(TB);
        }
        if (pendingCR) {
            // a CR that is not followed by LF is not a line break
            escape(CR);
        }
        clearPending();
    }

    private void clearPending() throws IOException {
        pendingSpace  = false;
        pendingTab = false;
        pendingCR = false;
    }

    private void encode(byte next) throws IOException {
        if (next == LF) {
            if (binary) {
                writePending();
                escape(next);
            } else {
                if (pendingCR) {
                    // Expect either space or tab pending
                    // but not both
                    if (pendingSpace) {
                        escape(SP);
                    } else if (pendingTab) {
                        escape(TB);
                    }
                    lineBreak();
                    clearPending();
                } else {
                    // a LF that is not preceded by CR is not a line break
                    writePending();
                    escape(next);
                }
            }
        } else if (next == CR) {
            if (binary)  {
                escape(next);
            } else {
                if (pendingCR) {
                    writePending();
                }
                pendingCR = true;
            }
        } else {
            writePending();
            if (next == SP) {
                if (binary)  {
                    escape(next);
                } else {
                    pendingSpace = true;
                }
            } else if (next == TB) {
                if (binary)  {
                    escape(next);
                } else {
                    pendingTab = true;
                }
            } else if (next < SP) {
                escape(next);
            } else if (next > QUOTED_PRINTABLE_LAST_PLAIN) {
                escape(next);
            } else if (next == EQ || next == DOT) {
                escape(next);
            } else {
                plain(next);
            }
        }
    }

    private void plain(byte next) throws IOException {
        // A line starting with "--" may be read as a multipart delimiter (RFC 2046 5.1.1): a dash
        // never starts an output line, whether the line follows a line break or a soft break
        if (next == DASH && lineStart) {
            escape(next);
            return;
        }
        if (--nextSoftBreak <= 1) {
            softBreak();
            if (next == DASH) {
                escape(next);
                return;
            }
        }
        write(next);
        lineStart = false;
    }

    private void escape(byte next) throws IOException {
        if (--nextSoftBreak <= QUOTED_PRINTABLE_OCTETS_PER_ESCAPE) {
            softBreak();
        }

        int nextUnsigned = next & 0xff;

        write(EQ);
        --nextSoftBreak;
        write(HEX_DIGITS[nextUnsigned >> 4]);
        --nextSoftBreak;
        write(HEX_DIGITS[nextUnsigned % 0x10]);
        lineStart = false;
    }

    private void write(byte next) throws IOException {
        outBuffer[outputIndex++] = next;
        if (outputIndex >= capacity) {
            flushOutput();
        }
    }

    private void softBreak() throws IOException {
        write(EQ);
        lineBreak();
    }

    private void lineBreak() throws IOException {
        write(CR);
        write(LF);
        nextSoftBreak = QUOTED_PRINTABLE_MAX_LINE_LENGTH;
        lineStart = true;
    }

    void flushOutput() throws IOException {
        out.write(outBuffer, 0, outputIndex);
        outputIndex = 0;
    }

    @Override
    public void close() throws IOException {
        if (closed)
            return;

        try {
            completeEncoding();
            // do not close the wrapped stream
        } finally {
            closed = true;
            // the buffer may be another stream's from now on: never write it out again
            outputIndex = 0;
            if (outBuffer.length <= MAX_RECYCLED_SIZE) {
                QuotedPrintableInputStream.getBufferRecycler().releaseByteBuffer(RECYCLER_SLOT, outBuffer);
            }
        }
    }

    @Override
    public void flush() throws IOException {
        if (closed) {
            return;
        }
        flushOutput();
    }

    @Override
    public void write(int b) throws IOException {
        singleByte[0] = (byte) b;
        this.write(singleByte, 0, 1);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        if (closed) {
            throw new IOException("Stream has been closed");
        }
        encodeChunk(b, off, len);
    }

}
