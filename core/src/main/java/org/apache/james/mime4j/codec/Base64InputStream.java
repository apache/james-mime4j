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
import java.util.Arrays;
import java.util.Base64;

import org.apache.james.mime4j.util.BufferRecycler;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.RecycledByteArrayBuffer;

/**
 * Performs Base-64 decoding on an underlying stream.
 */
public class Base64InputStream extends InputStream {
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
    private static final int ENCODED_BUFFER_SIZE = 1536;

    private static final int[] BASE64_DECODE = new int[256];

    static {
        for (int i = 0; i < 256; i++)
            BASE64_DECODE[i] = -1;
        for (int i = 0; i < Base64OutputStream.BASE64_TABLE.length; i++)
            BASE64_DECODE[Base64OutputStream.BASE64_TABLE[i] & 0xff] = i;
    }

    private static final byte BASE64_PAD = '=';

    /**
     * From Java 21 the JDK decodes Base64 with vector instructions (an intrinsic of
     * {@code Base64.Decoder}, on x86 with AVX2 and on AArch64), several times faster than the
     * table lookups below: whole lines are then handed to it. Before, its decoder is slower than
     * ours and is not used. The version is a heuristic: where the intrinsic is missing (an older
     * CPU, another VM, {@code -XX:-UseBase64Intrinsics}), set
     * {@code james.mime4j.base64.jdk.decoder.enabled} to {@code false}.
     */
    private static final boolean JDK_DECODER = javaVersion() >= 21
        && Boolean.parseBoolean(System.getProperty("james.mime4j.base64.jdk.decoder.enabled", "true"));
    private static final Base64.Decoder BASIC_DECODER = Base64.getDecoder();
    /** The longest line, in chars, a batch takes. */
    private static final int MAX_LINE = 1000;
    /** About how many chars a batch of lines holds. */
    private static final int BATCH_CHARS = 4096;
    /** The fewest chars worth a call to the JDK. */
    private static final int MIN_BATCH_CHARS = 256;
    private static final int LEARNING_ATTEMPTS = 4;
    /** Line starts with no batch before the length of the lines is learnt again. */
    private static final int MAX_MISSES = 4;
    /** Clean batches in a row, after a failure, before the next ones go to the JDK unchecked. */
    private static final int CHECKED_BATCHES = 4;
    /** Batches that are not only chars of the alphabet before no other is tried. */
    private static final int MAX_FAILURES = 8;

    private static int javaVersion() {
        return javaVersion(System.getProperty("java.specification.version", "1.8"));
    }

    static int javaVersion(String specificationVersion) {
        String version = specificationVersion;
        if (version.startsWith("1.")) {
            version = version.substring(2);
        }
        try {
            int dot = version.indexOf('.');
            return Integer.parseInt(dot < 0 ? version : version.substring(0, dot));
        } catch (NumberFormatException e) {
            return 8;
        }
    }

    /**
     * The two arrays of a stream that decodes batches of lines, kept for the next one of the thread. They do not
     * come from the {@link BufferRecycler}: the JDK decodes the whole of the first one, which therefore only holds
     * chars of the alphabet, whatever the lengths of the lines it was used for.
     */
    private static final class Batch {
        final byte[] chars;
        final byte[] decoded;
        // the only thread that used them, or null: they are then never kept for another stream
        Thread owner = Thread.currentThread();

        Batch(int length) {
            chars = new byte[length];
            Arrays.fill(chars, (byte) 'A');
            decoded = new byte[length / 4 * 3];
        }
    }

    private static final ThreadLocal<SoftReference<Batch>> _batchRef = new ThreadLocal<>();

    /** The arrays left by a stream closed on this thread if they are long enough, or new ones. */
    private static Batch takeBatch(int minLength, int newLength) {
        SoftReference<Batch> ref = _batchRef.get();
        Batch cached = ref == null ? null : ref.get();
        if (cached != null && cached.chars.length >= minLength) {
            // another stream may be opened before this one is closed
            _batchRef.remove();
            return cached;
        }
        return new Batch(newLength);
    }

    private static final int EOF = -1;

    private final byte[] singleByte = new byte[1];

    private final InputStream in;
    private final byte[] encoded;
    private final RecycledByteArrayBuffer decodedBuf;

    private int position = 0; // current index into encoded buffer
    private int size = 0; // current size of encoded buffer

    private boolean closed = false;
    private boolean eof; // end of file or pad character reached

    private final DecodeMonitor monitor;

    // Lines decoded by the JDK (see decodeLines)
    private int lineLength; // the chars of a line, separator excluded; 0: unknown yet, -1: no batch for this stream
    private int separatorLength; // 2 for CRLF, 1 for LF
    private int learningAttempts;
    private boolean fillStartsLine = true; // the previous fill, if any, ended with LF
    private Batch batch; // the lines of a batch without their separators, and what they decode to
    private int pendingPosition;
    private int pendingLength;
    private boolean checkFirst = true; // check a batch against the alphabet before the JDK: the first one, and the next ones after a failure
    private int failures; // batches the JDK could not take
    private int checkedBatches; // clean batches in a row since checkFirst was set
    private int misses; // line starts where the lines had not the length learnt
    private boolean exhausted; // the end of the underlying stream was met by carryPartialLine
    private int noBatchBefore; // in encoded: the lines of a failed batch, left to the loops
    int batchesDecoded; // package private for tests

    public Base64InputStream(InputStream in, DecodeMonitor monitor) {
        this(ENCODED_BUFFER_SIZE, in, monitor);
    }

    protected Base64InputStream(int bufsize, InputStream in, DecodeMonitor monitor) {
        this(bufsize, in, monitor, JDK_DECODER);
    }

    Base64InputStream(int bufsize, InputStream in, DecodeMonitor monitor, boolean batchLines) {
        if (in == null)
            throw new IllegalArgumentException();
        this.encoded = getBufferRecycler().allocByteBuffer(1, bufsize);
        this.decodedBuf = new RecycledByteArrayBuffer(getBufferRecycler(), 512);
        this.in = in;
        this.monitor = monitor;
        this.lineLength = batchLines ? 0 : -1;
    }

    public Base64InputStream(InputStream in) {
        this(in, false);
    }

    public Base64InputStream(InputStream in, boolean strict) {
        this(ENCODED_BUFFER_SIZE, in, strict ? DecodeMonitor.STRICT : DecodeMonitor.SILENT);
    }

    @Override
    public int read() throws IOException {
        if (closed)
            throw new IOException("Stream has been closed");

        while (true) {
            int bytes = read0(singleByte, 0, 1);
            if (bytes == EOF)
                return EOF;

            if (bytes == 1)
                return singleByte[0] & 0xff;
        }
    }

    @Override
    public int read(byte[] buffer) throws IOException {
        if (closed)
            throw new IOException("Stream has been closed");

        if (buffer == null)
            throw new NullPointerException();

        if (buffer.length == 0)
            return 0;

        return read0(buffer, 0, buffer.length);
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (closed)
            throw new IOException("Stream has been closed");

        if (buffer == null)
            throw new NullPointerException();

        if (offset < 0 || length < 0 || offset + length > buffer.length)
            throw new IndexOutOfBoundsException();

        if (length == 0)
            return 0;

        return read0(buffer, offset, length);
    }

    @Override
    public void close() throws IOException {
        if (closed)
            return;

        closed = true;
        getBufferRecycler().releaseByteBuffer(1, encoded);
        decodedBuf.release();
        // Another thread may still be in a read: its arrays are neither recycled nor taken from it
        if (batch != null && batch.owner == Thread.currentThread()) {
            if (BufferRecycler.isEnabled()) {
                _batchRef.set(new SoftReference<>(batch));
            }
            batch = null;
        }
    }

    private int read0(final byte[] buffer, final int off, final int len) throws IOException {
        int to = off + len;
        int index = off;
        if (batch != null && batch.owner != Thread.currentThread()) {
            batch.owner = null;
        }

        // check if a previous invocation left decoded content
        if (decodedBuf.length() > 0) {
            int chunk = Math.min(decodedBuf.length(), len);
            System.arraycopy(decodedBuf.buffer(), 0, buffer, index, chunk);
            decodedBuf.remove(0, chunk);
            index += chunk;
        }

        // or a batch of lines
        if (pendingPosition < pendingLength && index < to) {
            int chunk = Math.min(pendingLength - pendingPosition, to - index);
            System.arraycopy(batch.decoded, pendingPosition, buffer, index, chunk);
            pendingPosition += chunk;
            index += chunk;
        }

        // eof or pad reached?

        if (eof)
            return index == off ? EOF : index - off;

        // decode into given buffer

        int data = 0; // holds decoded data; up to four sextets
        int sextets = 0; // number of sextets

        while (index < to) {
            // make sure buffer not empty

            while (position == size) {
                if (size > 0) {
                    fillStartsLine = encoded[size - 1] == 0x0A;
                }
                noBatchBefore = 0;
                int n = exhausted ? EOF : in.read(encoded, 0, encoded.length);
                if (n == EOF) {
                    eof = true;

                    if (sextets != 0) {
                        // error in encoded data
                        handleUnexpectedEof(sextets);
                    }

                    return index == off ? EOF : index - off;
                } else if (n > 0) {
                    position = 0;
                    size = n;
                } else {
                    assert n == 0;
                }
            }

            // decode buffer

            while (position < size && index < to) {
                if (sextets == 0 && lineLength >= 0) {
                    index = decodeLines(buffer, index, to);
                    if (index == to) {
                        return to - off;
                    }
                }
                if (sextets == 0) {
                    // fast path: four chars of the alphabet give three bytes
                    final byte[] enc = encoded;
                    final int[] table = BASE64_DECODE;
                    final int n = size - 3;
                    final int last = to - 3;
                    int p = position;
                    while (p < n && index <= last) {
                        int bits = table[enc[p] & 0xff] << 18 | table[enc[p + 1] & 0xff] << 12
                                | table[enc[p + 2] & 0xff] << 6 | table[enc[p + 3] & 0xff];
                        if (bits < 0) {
                            // a pad, a line break, a blank or a bad byte: the per-char loop handles it
                            break;
                        }
                        buffer[index++] = (byte) (bits >> 16);
                        buffer[index++] = (byte) (bits >> 8);
                        buffer[index++] = (byte) bits;
                        p += 4;
                    }
                    position = p;
                    if (position == size || index == to) {
                        break;
                    }
                }

                int value = encoded[position++] & 0xff;

                if (value == BASE64_PAD) {
                    index = decodePad(data, sextets, buffer, index, to);
                    // nothing decoded by this call: the pad ends the stream, never return 0
                    return index == off ? EOF : index - off;
                }

                int decoded = BASE64_DECODE[value];
                if (decoded < 0) { // -1: not a base64 char
                    if (value != 0x0D && value != 0x0A && value != 0x20) {
                        if (monitor.warn("Unexpected base64 byte: "+(byte) value, "ignoring."))
                            throw new IOException("Unexpected base64 byte");
                    }
                    continue;
                }

                data = (data << 6) | decoded;
                sextets++;

                if (sextets == 4) {
                    sextets = 0;

                    byte b1 = (byte) (data >>> 16);
                    byte b2 = (byte) (data >>> 8);
                    byte b3 = (byte) data;

                    if (index < to - 2) {
                        buffer[index++] = b1;
                        buffer[index++] = b2;
                        buffer[index++] = b3;
                    } else {
                        if (index < to - 1) {
                            buffer[index++] = b1;
                            buffer[index++] = b2;
                            decodedBuf.append(b3);
                        } else if (index < to) {
                            buffer[index++] = b1;
                            decodedBuf.append(b2);
                            decodedBuf.append(b3);
                        } else {
                            decodedBuf.append(b1);
                            decodedBuf.append(b2);
                            decodedBuf.append(b3);
                        }

                        assert index == to;
                        return to - off;
                    }
                }
            }
        }

        assert sextets == 0;
        assert index == to;
        return to - off;
    }

    /**
     * Decodes, from a quad boundary, a batch of whole lines with the JDK's decoder: lines of the
     * same length, a multiple of four, each followed by its CRLF (or LF), the last one not
     * ending with a pad. Their chars are copied without the line breaks, which the per-char loop
     * skips anyway, and handed to the JDK at once: four chars of the alphabet give three bytes as
     * below. It rejects anything else (a pad, a blank, a char out of the alphabet): the batch is
     * then left to the loops below, which decode it and warn the monitor as they always did.
     * The first batch of a stream, and the batches after such a failure until a few in a row
     * are clean, are checked against the alphabet before: a body malformed from its start costs
     * no exception, and the JDK throws a few times at most per stream, since after a few
     * failures no batch is tried. What does not fit in {@code buffer} is kept for the next
     * read.
     *
     * The length of the lines is learnt at a line start: the first line, or one of the next few.
     *
     * @return the new index in {@code buffer}; {@code position} moved past the lines decoded
     */
    private int decodeLines(final byte[] buffer, int index, final int to) throws IOException {
        // Only when this read needs the next fill anyway: it neither blocks nor fails earlier
        if (lineLength > 0 && position > 0 && position >= noBatchBefore && to - index > size - position
                && size - position < Math.max(MIN_BATCH_CHARS, lineLength + separatorLength)) {
            carryPartialLine();
        }
        final byte[] enc = encoded;
        final int p = position;
        if (size - p < MIN_BATCH_CHARS || p < noBatchBefore || lineLength == 0 && !learnLineLength(p)) {
            return index;
        }
        final int length = lineLength;
        final int stride = length + separatorLength;
        // no more than a fill holds
        final int maxLines = Math.max(1, Math.min(BATCH_CHARS / length, encoded.length / stride));
        int lines = 0;
        for (int q = p; lines < maxLines && q + stride <= size; q += stride) {
            if (separatorLength == 2 ? enc[q + length] != 0x0D || enc[q + length + 1] != 0x0A
                    : enc[q + length] != 0x0A) {
                break;
            }
            if (enc[q + length - 1] == BASE64_PAD) {
                break;
            }
            lines++;
        }
        if (lines == 0 && p + stride <= size && atLineStart(p) && ++misses >= MAX_MISSES) {
            // the lines no longer have the length learnt: learn it again
            misses = 0;
            lineLength = ++learningAttempts >= LEARNING_ATTEMPTS ? -1 : 0;
            return index;
        }
        if (lines == 0 || lines * length < Math.min(MIN_BATCH_CHARS, maxLines * length)) {
            return index;
        }
        misses = 0;
        if (checkFirst && !inAlphabet(enc, p, lines, length, stride)) {
            checkedBatches = 0;
            return failed(index, p + lines * stride);
        }
        if (batch == null || batch.chars.length < lines * length) {
            batch = takeBatch(lines * length, maxLines * length);
        }
        // the JDK decodes the whole array: after these lines, chars it already took, or 'A's
        final byte[] chars = batch.chars;
        for (int i = 0; i < lines; i++) {
            System.arraycopy(enc, p + i * stride, chars, i * length, length);
        }
        try {
            BASIC_DECODER.decode(chars, batch.decoded);
        } catch (IllegalArgumentException e) {
            // not only chars of the alphabet: the next batches are checked before
            checkFirst = true;
            checkedBatches = 0;
            Arrays.fill(chars, (byte) 'A');
            return failed(index, p + lines * stride);
        }
        final int decoded = lines * length / 4 * 3;
        if (checkFirst && (failures == 0 || ++checkedBatches >= CHECKED_BATCHES)) {
            // clean again: the JDK alone; MAX_FAILURES still bounds what it may throw
            checkFirst = false;
            checkedBatches = 0;
        }
        position = p + lines * stride;
        batchesDecoded++;
        int chunk = Math.min(decoded, to - index);
        System.arraycopy(batch.decoded, 0, buffer, index, chunk);
        pendingPosition = chunk;
        pendingLength = decoded;
        return index + chunk;
    }

    /**
     * Moves the few lines left at the end of a fill, the last one often cut, before the bytes of the next fill:
     * they are then part of a batch, rather than decoded one char at a time. Only from a line start, and not
     * when they hold a pad, which ends the content, or a byte to warn the monitor of: this comes before
     * anything more is read from the underlying stream.
     */
    private void carryPartialLine() throws IOException {
        final int left = size - position;
        if (exhausted || !atLineStart(position) || left == encoded.length) {
            return;
        }
        for (int i = position; i < size; i++) {
            byte b = encoded[i];
            if (BASE64_DECODE[b & 0xff] < 0 && b != 0x0D && b != 0x0A && b != 0x20) {
                return;
            }
        }
        System.arraycopy(encoded, position, encoded, 0, left);
        position = 0;
        size = left;
        noBatchBefore = 0;
        fillStartsLine = true;
        int n = in.read(encoded, left, encoded.length - left);
        if (n == EOF) {
            exhausted = true;
        } else {
            size += n;
        }
    }

    // for tests
    Object batch() {
        return batch;
    }

    private boolean atLineStart(int p) {
        return p == 0 ? fillStartsLine : encoded[p - 1] == 0x0A;
    }

    /** The loops below decode the lines up to {@code end}, and warn the monitor of what they hold. */
    private int failed(int index, int end) {
        noBatchBefore = end;
        if (++failures >= MAX_FAILURES) {
            lineLength = -1;
        }
        return index;
    }

    private static boolean inAlphabet(byte[] enc, int p, int lines, int length, int stride) {
        int bits = 0;
        for (int line = p; line < p + lines * stride; line += stride) {
            for (int i = line; i < line + length; i++) {
                bits |= BASE64_DECODE[enc[i] & 0xff];
            }
        }
        return bits >= 0;
    }

    /**
     * Learns the length of the lines from the one starting at {@code p}, if {@code p} starts a
     * line: a multiple of four chars followed by CRLF or LF. Gives up batches for this stream
     * after a few lines that do not tell it.
     */
    private boolean learnLineLength(final int p) {
        final byte[] enc = encoded;
        if (!atLineStart(p)) {
            return false;
        }
        final int end = Math.min(size, p + MAX_LINE + 1);
        int q = p;
        while (q < end && enc[q] != 0x0D && enc[q] != 0x0A) {
            q++;
        }
        if (q == size || q + 1 == size && enc[q] == 0x0D) {
            // the line, or its CRLF, goes on in the next fill: not known yet
            return false;
        }
        int length = q - p;
        int separator = 0;
        if (q + 1 < size && enc[q] == 0x0D && enc[q + 1] == 0x0A) {
            separator = 2;
        } else if (q < size && enc[q] == 0x0A) {
            separator = 1;
        }
        if (separator > 0 && length > 0 && length % 4 == 0 && length <= MAX_LINE) {
            lineLength = length;
            separatorLength = separator;
            return true;
        }
        if (++learningAttempts >= LEARNING_ATTEMPTS) {
            lineLength = -1;
        }
        return false;
    }

    private int decodePad(int data, int sextets, final byte[] buffer,
            int index, final int end) throws IOException {
        eof = true;

        if (sextets == 2) {
            // one byte encoded as "XY=="

            byte b = (byte) (data >>> 4);
            if (index < end) {
                buffer[index++] = b;
            } else {
                decodedBuf.append(b);
            }
        } else if (sextets == 3) {
            // two bytes encoded as "XYZ="

            byte b1 = (byte) (data >>> 10);
            byte b2 = (byte) ((data >>> 2) & 0xFF);

            if (index < end - 1) {
                buffer[index++] = b1;
                buffer[index++] = b2;
            } else if (index < end) {
                buffer[index++] = b1;
                decodedBuf.append(b2);
            } else {
                decodedBuf.append(b1);
                decodedBuf.append(b2);
            }
        } else {
            // error in encoded data
            handleUnexpecedPad(sextets);
        }

        return index;
    }

    private void handleUnexpectedEof(int sextets) throws IOException {
        if (monitor.warn("Unexpected end of BASE64 stream", "dropping " + sextets + " sextet(s)"))
            throw new IOException("Unexpected end of BASE64 stream");
    }

    private void handleUnexpecedPad(int sextets) throws IOException {
        if (monitor.warn("Unexpected padding character", "dropping " + sextets + " sextet(s)"))
            throw new IOException("Unexpected padding character");
    }
}
