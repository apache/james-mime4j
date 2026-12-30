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

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import org.apache.commons.io.IOUtils;
import org.apache.commons.io.output.NullOutputStream;
import org.apache.james.mime4j.io.InputStreams;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Assert;
import org.junit.Test;

public class Base64InputStreamTest {

    private static Base64InputStream create(final String s) {
        return new Base64InputStream(InputStreams.createAscii(s));
    }

    private static Base64InputStream createStrict(final String s) {
        return new Base64InputStream(InputStreams.createAscii(s), true);
    }

    private static Base64InputStream create(final byte[] b) {
        return new Base64InputStream(InputStreams.create(b));
    }

    private static byte[] readBin(final InputStream is) throws IOException {
        return IOUtils.toByteArray(is);
    }

    private static String readText(final InputStream is) throws IOException {
        return ContentUtil.toAsciiString(IOUtils.toByteArray(is));
    }

    @Test
    public void testDecode() throws IOException {
        Base64InputStream decoder;

        /*
         * Simple initial test.
         */
        decoder = create("VGhpcyBpcyB0aGUgcGxhaW4gdGV4dCBtZXNzYWdlIQ==");
        Assert.assertEquals("This is the plain text message!", readText(decoder));

        /*
         * Test encoded text padded once, twice and not at all.
         */
        decoder = create(("VGhpcyBpcyBhIHRleHQgd2hpY2ggaGFzIHRvIGJl"
                        + "IHBhZGRlZCBvbmNlLi4="));
        Assert.assertEquals("This is a text which has to be padded once..", readText(decoder));
        decoder = create(("VGhpcyBpcyBhIHRleHQgd2hpY2ggaGFzIHRvIGJl"
                        + "IHBhZGRlZCB0d2ljZQ=="));
        Assert.assertEquals("This is a text which has to be padded twice", readText(decoder));
        decoder = create(("VGhpcyBpcyBhIHRleHQgd2hpY2ggd2lsbCBub3Qg"
                        + "YmUgcGFkZGVk"));
        Assert.assertEquals("This is a text which will not be padded", readText(decoder));

        /*
         * Test that non base64 characters are ignored.
         */
        decoder = create((" &% VGhp\r\ncyBp\r\ncyB0aGUgcGxhaW4g "
                        + " \tdGV4dCBtZ?!XNzY*WdlIQ=="));
        Assert.assertEquals("This is the plain text message!", readText(decoder));

        /*
         * Test that the bytes 0-255 shifted 0, 1 and 2 positions are
         * decoded properly.
         */
        String s1 = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8gISIjJCU"
                + "mJygpKissLS4vMDEyMzQ1Njc4OTo7PD0+P0BBQkNERUZHSElKS0"
                + "xNTk9QUVJTVFVWV1hZWltcXV5fYGFiY2RlZmdoaWprbG1ub3Bxc"
                + "nN0dXZ3eHl6e3x9fn+AgYKDhIWGh4iJiouMjY6PkJGSk5SVlpeY"
                + "mZqbnJ2en6ChoqOkpaanqKmqq6ytrq+wsbKztLW2t7i5uru8vb6"
                + "/wMHCw8TFxsfIycrLzM3Oz9DR0tPU1dbX2Nna29zd3t/g4eLj5O"
                + "Xm5+jp6uvs7e7v8PHy8/T19vf4+fr7/P3+/w==";

        String s2 = "AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyAhIiMkJSY"
                + "nKCkqKywtLi8wMTIzNDU2Nzg5Ojs8PT4/QEFCQ0RFRkdISUpLTE"
                + "1OT1BRUlNUVVZXWFlaW1xdXl9gYWJjZGVmZ2hpamtsbW5vcHFyc"
                + "3R1dnd4eXp7fH1+f4CBgoOEhYaHiImKi4yNjo+QkZKTlJWWl5iZ"
                + "mpucnZ6foKGio6SlpqeoqaqrrK2ur7CxsrO0tba3uLm6u7y9vr/"
                + "AwcLDxMXGx8jJysvMzc7P0NHS09TV1tfY2drb3N3e3+Dh4uPk5e"
                + "bn6Onq6+zt7u/w8fLz9PX29/j5+vv8/f7/AA==";

        String s3 = "AgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fICEiIyQlJic"
                + "oKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj9AQUJDREVGR0hJSktMTU"
                + "5PUFFSU1RVVldYWVpbXF1eX2BhYmNkZWZnaGlqa2xtbm9wcXJzd"
                + "HV2d3h5ent8fX5/gIGCg4SFhoeIiYqLjI2Oj5CRkpOUlZaXmJma"
                + "m5ydnp+goaKjpKWmp6ipqqusra6vsLGys7S1tre4ubq7vL2+v8D"
                + "BwsPExcbHyMnKy8zNzs/Q0dLT1NXW19jZ2tvc3d7f4OHi4+Tl5u"
                + "fo6err7O3u7/Dx8vP09fb3+Pn6+/z9/v8AAQ==";

        byte[] bytes;

        decoder = create(s1);
        bytes = readBin(decoder);

        for (int i = 0; i < bytes.length; i++) {
            Assert.assertEquals("Position " + i, bytes[i], (byte) i);
        }

        decoder = create(s2);
        bytes = readBin(decoder);

        for (int i = 0; i < bytes.length; i++) {
            Assert.assertEquals("Position " + i, bytes[i], (byte) (i + 1));
        }

        decoder = create(s3);
        bytes = readBin(decoder);

        for (int i = 0; i < bytes.length; i++) {
            Assert.assertEquals("Position " + i, bytes[i], (byte) (i + 2));
        }
    }

    @Test
    public void testDecodePrematureClose() throws IOException {
        Base64InputStream decoder = create("VGhpcyBpcyB0aGUgcGxhaW4gdGV4dCBtZXNzYWdlIQ==");
        Assert.assertEquals('T', decoder.read());
        Assert.assertEquals('h', decoder.read());
        decoder.close();

        try {
            decoder.read();
            Assert.fail();
        } catch (IOException expected) {
        }
    }

    @Test
    public void testRoundtripWithVariousBufferSizes() throws Exception {
        byte[] data = new byte[3719];
        new Random(0).nextBytes(data);

        ByteArrayOutputStream eOut = new ByteArrayOutputStream();
        EncoderUtil.encodeB(InputStreams.create(data), eOut);
        byte[] encoded = eOut.toByteArray();

        for (int bufferSize = 1; bufferSize <= 1009; bufferSize++) {
            Base64InputStream decoder = create(encoded);
            ByteArrayOutputStream dOut = new ByteArrayOutputStream();

            final byte[] buffer = new byte[bufferSize];
            int inputLength;
            while (-1 != (inputLength = decoder.read(buffer))) {
                dOut.write(buffer, 0, inputLength);
            }

            byte[] decoded = dOut.toByteArray();

            Assert.assertEquals(data.length, decoded.length);
            for (int i = 0; i < data.length; i++) {
                Assert.assertEquals(data[i], decoded[i]);
            }
            decoder.close();
        }
    }

    /**
     * Tests {@link InputStream#read()}
     */
    @Test
    public void testReadInt() throws Exception {
        Base64InputStream decoder = create("VGhpcyBpcyB0aGUgcGxhaW4gdGV4dCBtZXNzYWdlIQ==");
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        while (true) {
            int x = decoder.read();
            if (x == -1)
                break;
            out.write(x);
        }
        decoder.close();

        Assert.assertEquals("This is the plain text message!",
                ContentUtil.toAsciiString(out.toByteArray()));
    }

    /**
     * Tests {@link InputStream#read(byte[], int, int)} with various offsets
     */
    @Test
    public void testReadOffset() throws Exception {
        Base64InputStream decoder = create("VGhpcyBpcyB0aGUgcGxhaW4gdGV4dCBtZXNzYWdlIQ==");
        byte[] data = new byte[36];
        for (int i = 0; ; ) {
            int bytes = decoder.read(data, i, 5);
            if (bytes == -1)
                break;
            i += bytes;
        }
        decoder.close();

        Assert.assertEquals("This is the plain text message!\0\0\0\0\0",
                ContentUtil.toAsciiString(data));
    }

    @Test
    public void testStrictUnexpectedEof() throws Exception {
        Base64InputStream decoder = createStrict("VGhpcyBpcyB0aGUgcGxhaW4gdGV4dCBtZXNzYWdlI");
        try {
            ContentUtil.copy(decoder, new NullOutputStream());
            Assert.fail();
        } catch (IOException expected) {
            Assert.assertTrue(expected.getMessage().toLowerCase().contains(
                    "end of base64 stream"));
        }
    }

    @Test
    public void testLenientUnexpectedEof() throws Exception {
        Base64InputStream decoder = create("VGhpcyBpcyB0aGUgcGxhaW4gdGV4dCBtZXNzYWdlI");
        byte[] buf = ContentUtil.buffer(decoder);
        Assert.assertEquals("This is the plain text message", ContentUtil.toAsciiString(buf));
    }

    @Test
    public void testStrictUnexpectedPad() throws Exception {
        Base64InputStream decoder = createStrict("VGhpcyBpcyB0aGUgcGxhaW4gdGV4dCBtZXNzYWdlI=");
        try {
            ContentUtil.copy(decoder, new NullOutputStream());
            Assert.fail();
        } catch (IOException expected) {
            Assert.assertTrue(expected.getMessage().toLowerCase().contains("pad"));
        }
    }

    @Test
    public void testLenientUnexpectedPad() throws Exception {
        Base64InputStream decoder = create("VGhpcyBpcyB0aGUgcGxhaW4gdGV4dCBtZXNzYWdlI=");
        byte[] buf = ContentUtil.buffer(decoder);
        Assert.assertEquals("This is the plain text message", ContentUtil.toAsciiString(buf));
    }

    @Test
    public void readShouldNotReturnZeroOnALeadingPad() throws Exception {
        Base64InputStream in = new Base64InputStream(InputStreams.createAscii("=AAAA"), DecodeMonitor.SILENT);

        Assert.assertEquals(-1, in.read(new byte[16], 0, 16));
    }

    @Test
    public void readShouldNotReturnZeroOnAPadAfterACompleteQuantum() throws Exception {
        Base64InputStream in = new Base64InputStream(InputStreams.createAscii("QUJD="), DecodeMonitor.SILENT);
        byte[] buffer = new byte[3];

        Assert.assertEquals(3, in.read(buffer, 0, 3));
        Assert.assertEquals(-1, in.read(buffer, 0, 3));
    }

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    /**
     * The decoding of the per-char loop: chars out of the alphabet skipped, a pad ends the
     * stream, a partial group at the end dropped. Returns null where strict mode throws.
     */
    private static byte[] referenceDecode(byte[] in, boolean strict) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int data = 0;
        int sextets = 0;
        for (byte b : in) {
            int c = b & 0xff;
            if (c == '=') {
                if (sextets == 2) {
                    out.write(data >>> 4);
                } else if (sextets == 3) {
                    out.write(data >>> 10);
                    out.write(data >>> 2);
                } else if (strict) {
                    return null;
                }
                return out.toByteArray();
            }
            int v = ALPHABET.indexOf(c);
            if (v < 0) {
                if (strict && c != '\r' && c != '\n' && c != ' ') {
                    return null;
                }
                continue;
            }
            data = data << 6 | v;
            if (++sextets == 4) {
                out.write(data >>> 16);
                out.write(data >>> 8);
                out.write(data);
                sextets = 0;
                data = 0;
            }
        }
        if (strict && sextets != 0) {
            return null;
        }
        return out.toByteArray();
    }

    private static InputStream chunked(final byte[] data, final int chunk) {
        return new FilterInputStream(InputStreams.create(data)) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return super.read(b, off, Math.min(len, chunk));
            }
        };
    }

    @Test
    public void decodingShouldMatchThePerCharDecoderWhateverTheReadSizes() throws Exception {
        Random random = new Random(42);
        byte[] noise = {'\r', '\n', ' ', '=', '\t', '*', (byte) 0xC3, 0};
        for (int round = 0; round < 20000; round++) {
            int length = random.nextInt(round % 10 == 0 ? 400 : 40);
            byte[] encoded = new byte[length];
            int noiseRate = 1 + random.nextInt(30);
            for (int i = 0; i < length; i++) {
                encoded[i] = random.nextInt(noiseRate) == 0
                    ? noise[random.nextInt(noise.length)]
                    : (byte) ALPHABET.charAt(random.nextInt(64));
            }
            int chunk = 1 + random.nextInt(length + 1);
            int readSize = 1 + random.nextInt(length + 4);
            for (boolean strict : new boolean[] {false, true}) {
                byte[] expected = referenceDecode(encoded, strict);
                Base64InputStream decoder = new Base64InputStream(chunked(encoded, chunk),
                    strict ? DecodeMonitor.STRICT : DecodeMonitor.SILENT);
                ByteArrayOutputStream actual = new ByteArrayOutputStream();
                byte[] buffer = new byte[readSize];
                String input = new String(encoded, StandardCharsets.ISO_8859_1);
                try {
                    int n;
                    while ((n = decoder.read(buffer, 0, readSize)) != -1) {
                        Assert.assertTrue("read returned 0 for " + input, n > 0);
                        actual.write(buffer, 0, n);
                    }
                    Assert.assertNotNull("strict decoding should fail for " + input, expected);
                    Assert.assertArrayEquals("decoding of " + input + " (chunk " + chunk + ", read " + readSize + ")",
                        expected, actual.toByteArray());
                } catch (IOException e) {
                    Assert.assertNull("unexpected failure for " + input + ": " + e, expected);
                }
                decoder.close();
            }
        }
    }

    private static final class CountingMonitor extends DecodeMonitor {
        int warnings;

        @Override
        public boolean warn(String error, String dropDesc) {
            warnings++;
            return false;
        }

        @Override
        public boolean isListening() {
            return true;
        }
    }

    private static final class Outcome {
        final byte[] decoded; // null: an IOException
        final int warnings;

        Outcome(byte[] decoded, int warnings) {
            this.decoded = decoded;
            this.warnings = warnings;
        }
    }

    /** Reads it all with reads of readSize bytes, or with read() when readSize is 0. */
    private static Outcome decode(byte[] encoded, int chunk, int readSize, boolean strict, boolean batchLines) {
        CountingMonitor counting = new CountingMonitor();
        Base64InputStream decoder = new Base64InputStream(1536, chunked(encoded, chunk),
            strict ? DecodeMonitor.STRICT : counting, batchLines);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (readSize == 0) {
                int b;
                while ((b = decoder.read()) != -1) {
                    out.write(b);
                }
            } else {
                byte[] buffer = new byte[readSize + 2];
                int n;
                while ((n = decoder.read(buffer, 1, readSize)) != -1) {
                    Assert.assertTrue("read returned 0", n > 0);
                    out.write(buffer, 1, n);
                }
            }
            return new Outcome(out.toByteArray(), counting.warnings);
        } catch (IOException e) {
            return new Outcome(null, counting.warnings);
        } finally {
            try {
                decoder.close();
            } catch (IOException ignored) {
                // closing releases the buffers only
            }
        }
    }

    private static byte[] lines(byte[] chars, int lineLength, String separator, Random random, boolean mixSeparators) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < chars.length; i += lineLength) {
            out.write(chars, i, Math.min(lineLength, chars.length - i));
            String sep = mixSeparators && random.nextInt(8) == 0 ? (separator.equals("\r\n") ? "\n" : "\r\n") : separator;
            if (i + lineLength < chars.length || random.nextBoolean()) {
                byte[] s = sep.getBytes(StandardCharsets.US_ASCII);
                out.write(s, 0, s.length);
            }
        }
        return out.toByteArray();
    }

    @Test
    public void batchesOfLinesShouldDecodeAsThePerCharLoopWhateverTheLines() throws Exception {
        Random random = new Random(7);
        int[] lineLengths = {76, 76, 64, 72, 4, 8, 60, 1000, 1004, 2000, 74, 77};
        byte[] noise = {'\r', '\n', ' ', '=', '\t', '*', '-', '_', (byte) 0xC3, 0, 'A', '/'};
        int batched = 0;
        for (int round = 0; round < 3000; round++) {
            byte[] data = new byte[random.nextInt(round % 20 == 0 ? 40000 : 6000)];
            random.nextBytes(data);
            byte[] chars = java.util.Base64.getEncoder().encode(data);
            int lineLength = random.nextInt(4) == 0 ? 1 + random.nextInt(120) : lineLengths[random.nextInt(lineLengths.length)];
            String separator = random.nextInt(4) == 0 ? "\n" : "\r\n";
            byte[] encoded = lines(chars, lineLength, separator, random, random.nextInt(10) == 0);
            int mutations = random.nextInt(3) == 0 ? 1 + random.nextInt(4) : 0;
            for (int m = 0; m < mutations && encoded.length > 0; m++) {
                int at = random.nextInt(encoded.length);
                switch (random.nextInt(3)) {
                    case 0:
                        encoded[at] = noise[random.nextInt(noise.length)];
                        break;
                    case 1: {
                        byte[] longer = new byte[encoded.length + 1];
                        System.arraycopy(encoded, 0, longer, 0, at);
                        longer[at] = noise[random.nextInt(noise.length)];
                        System.arraycopy(encoded, at, longer, at + 1, encoded.length - at);
                        encoded = longer;
                        break;
                    }
                    default: {
                        byte[] shorter = new byte[encoded.length - 1];
                        System.arraycopy(encoded, 0, shorter, 0, at);
                        System.arraycopy(encoded, at + 1, shorter, at, encoded.length - at - 1);
                        encoded = shorter;
                    }
                }
            }
            int chunk = random.nextBoolean() ? 1 + random.nextInt(encoded.length + 1) : 4096;
            int[] readSizes = {0, 1, 2, 3, 5, 100, 1000, 8192};
            int readSize = random.nextBoolean() ? readSizes[random.nextInt(readSizes.length)] : 1 + random.nextInt(4000);
            String context = "round " + round + " (line " + lineLength + ", " + mutations + " mutations, chunk " + chunk + ", read " + readSize + ")";
            for (boolean strict : new boolean[] {false, true}) {
                byte[] expected = referenceDecode(encoded, strict);
                Outcome batches = decode(encoded, chunk, readSize, strict, true);
                Outcome perChar = decode(encoded, chunk, readSize, strict, false);
                Assert.assertArrayEquals(context, expected, batches.decoded);
                Assert.assertArrayEquals(context, expected, perChar.decoded);
                Assert.assertEquals("warnings of " + context, perChar.warnings, batches.warnings);
            }
            Base64InputStream decoder = new Base64InputStream(1536, chunked(encoded, chunk), DecodeMonitor.SILENT, true);
            IOUtils.copy(decoder, NullOutputStream.INSTANCE);
            batched += decoder.batchesDecoded;
        }
        Assert.assertTrue("only " + batched + " batches", batched > 3000);
    }

    private static byte[] encodedLines(int size, String separator) {
        byte[] data = new byte[size];
        new Random(size).nextBytes(data);
        return lines(java.util.Base64.getEncoder().encode(data), 76, separator, new Random(0), false);
    }

    @Test
    public void aLongBodyShouldBeDecodedByBatchesOfLines() throws Exception {
        for (String separator : new String[] {"\r\n", "\n"}) {
            byte[] data = new byte[100000];
            new Random(100000).nextBytes(data);
            Base64InputStream decoder = new Base64InputStream(1536, InputStreams.create(encodedLines(100000, separator)), DecodeMonitor.STRICT, true);
            Assert.assertArrayEquals(data, readBin(decoder));
            Assert.assertTrue(decoder.batchesDecoded > 25);
        }
    }

    @Test
    public void aBadCharAfterSomeBatchesShouldBeWarnedAndSkippedAsWithoutBatches() throws Exception {
        byte[] encoded = encodedLines(30000, "\r\n");
        encoded[78 * 300 + 10] = '*';
        byte[] expected = referenceDecode(encoded, false);

        CountingMonitor monitor = new CountingMonitor();
        Base64InputStream decoder = new Base64InputStream(1536, InputStreams.create(encoded), monitor, true);
        Assert.assertArrayEquals(expected, readBin(decoder));
        Assert.assertTrue(decoder.batchesDecoded > 0);
        // the '*', then the last group left one sextet short by it
        Assert.assertEquals(2, monitor.warnings);
        CountingMonitor perChar = new CountingMonitor();
        readBin(new Base64InputStream(1536, InputStreams.create(encoded), perChar, false));
        Assert.assertEquals(perChar.warnings, monitor.warnings);

        try {
            readBin(new Base64InputStream(1536, InputStreams.create(encoded), DecodeMonitor.STRICT, true));
            Assert.fail("strict decoding should reject the '*'");
        } catch (IOException expectedFailure) {
            // the per-char loop throws on the bad char, as without batches
        }
    }

    @Test
    public void aPadInTheMiddleShouldEndTheStreamAsWithoutBatches() throws Exception {
        byte[] encoded = encodedLines(30000, "\r\n");
        encoded[78 * 200 + 74] = '=';
        encoded[78 * 200 + 75] = '=';
        byte[] expected = referenceDecode(encoded, false);
        Assert.assertEquals(200 * 57 + 55, expected.length);
        Assert.assertArrayEquals(expected, readBin(new Base64InputStream(1536, InputStreams.create(encoded), DecodeMonitor.SILENT, true)));
    }

    @Test
    public void aPaddedLastLineOfFullLengthShouldBeDecoded() throws Exception {
        // 57 * 40 - 1 bytes: the last line is 76 chars long and ends with a pad
        byte[] data = new byte[57 * 40 - 1];
        new Random(1).nextBytes(data);
        byte[] encoded = lines(java.util.Base64.getEncoder().encode(data), 76, "\r\n", new Random(0), false);
        byte[] withJunk = (new String(encoded, StandardCharsets.US_ASCII) + "\r\nQUJD\r\n").getBytes(StandardCharsets.US_ASCII);
        Assert.assertArrayEquals(data, readBin(new Base64InputStream(1536, InputStreams.create(withJunk), DecodeMonitor.STRICT, true)));
    }

    @Test
    public void readingByteAfterByteShouldDrainTheBatches() throws Exception {
        byte[] data = new byte[20000];
        new Random(20000).nextBytes(data);
        Base64InputStream decoder = new Base64InputStream(1536, InputStreams.create(encodedLines(20000, "\r\n")), DecodeMonitor.STRICT, true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int b;
        while ((b = decoder.read()) != -1) {
            out.write(b);
        }
        Assert.assertArrayEquals(data, out.toByteArray());
        Assert.assertTrue(decoder.batchesDecoded > 0);
    }

    @Test
    public void javaVersionShouldReadBothNumberings() {
        Assert.assertEquals(8, Base64InputStream.javaVersion("1.8"));
        Assert.assertEquals(9, Base64InputStream.javaVersion("9"));
        Assert.assertEquals(21, Base64InputStream.javaVersion("21"));
        Assert.assertEquals(25, Base64InputStream.javaVersion("25.0"));
        Assert.assertEquals(8, Base64InputStream.javaVersion("unknown"));
    }
    @Test
    public void aShortFirstLineShouldNotPreventBatches() throws Exception {
        byte[] data = new byte[30000];
        new Random(3).nextBytes(data);
        String chars = java.util.Base64.getEncoder().encodeToString(data);
        String encoded = chars.substring(0, 40) + "\r\n"
            + new String(lines(chars.substring(40).getBytes(StandardCharsets.US_ASCII), 76, "\r\n", new Random(0), false), StandardCharsets.US_ASCII);
        Base64InputStream decoder = new Base64InputStream(1536, InputStreams.createAscii(encoded), DecodeMonitor.STRICT, true);
        Assert.assertArrayEquals(data, readBin(decoder));
        Assert.assertTrue(decoder.batchesDecoded > 10);
    }

    @Test
    public void batchesShouldGoOnAfterALineTheJdkRejects() throws Exception {
        byte[] encoded = encodedLines(60000, "\r\n");
        // four bad chars inside the second batch: the quads after them stay aligned on the lines
        for (int i = 0; i < 4; i++) {
            encoded[78 * 40 + 20 + i] = '*';
        }
        byte[] expected = referenceDecode(encoded, false);
        Base64InputStream decoder = new Base64InputStream(1536, InputStreams.create(encoded), DecodeMonitor.SILENT, true);
        Assert.assertArrayEquals(expected, readBin(decoder));
        Assert.assertTrue(decoder.batchesDecoded > 10);
    }

    @Test
    public void streamsOfOneThreadShouldNotShareTheArraysOfTheirBatches() throws Exception {
        // Lines of other lengths, a rejected line, streams opened within others, left open or closed in any order:
        // the arrays kept for the next stream never change what it decodes
        Random random = new Random(7);
        for (int i = 0; i < 300; i++) {
            Base64InputStream[] streams = new Base64InputStream[3];
            byte[][] expected = new byte[streams.length][];
            ByteArrayOutputStream[] decoded = new ByteArrayOutputStream[streams.length];
            for (int s = 0; s < streams.length; s++) {
                byte[] data = new byte[random.nextInt(12000)];
                random.nextBytes(data);
                int lineLength = 4 * (1 + random.nextInt(60));
                byte[] encoded = lines(java.util.Base64.getEncoder().encode(data), lineLength, "\r\n", new Random(0), false);
                if (encoded.length > 0 && random.nextInt(3) == 0) {
                    encoded[random.nextInt(encoded.length)] = '*';
                }
                expected[s] = referenceDecode(encoded, false);
                streams[s] = new Base64InputStream(1536, InputStreams.create(encoded), DecodeMonitor.SILENT, true);
                decoded[s] = new ByteArrayOutputStream();
            }
            byte[] chunk = new byte[1 + random.nextInt(3000)];
            for (int open = streams.length; open > 0;) {
                int s = random.nextInt(streams.length);
                if (streams[s] == null) {
                    continue;
                }
                int read = streams[s].read(chunk);
                if (read > 0) {
                    decoded[s].write(chunk, 0, read);
                } else {
                    Assert.assertArrayEquals(expected[s], decoded[s].toByteArray());
                    if (random.nextInt(4) > 0) {
                        streams[s].close();
                    }
                    streams[s] = null;
                    open--;
                }
            }
        }
    }

    @Test
    public void aStreamClosedOnAnotherThreadShouldNotLeaveItsArraysToIt() throws Exception {
        byte[] first = new byte[20000];
        new Random(1).nextBytes(first);
        byte[] second = new byte[20000];
        new Random(2).nextBytes(second);
        Base64InputStream stream = new Base64InputStream(1536, InputStreams.create(lines(java.util.Base64.getEncoder().encode(first), 76, "\r\n", new Random(0), false)), DecodeMonitor.STRICT, true);
        byte[] start = new byte[100];
        Assert.assertEquals(100, stream.read(start));
        byte[][] result = new byte[1][];
        Thread thread = new Thread(() -> {
            try {
                stream.close();
                result[0] = readBin(new Base64InputStream(1536, InputStreams.create(lines(java.util.Base64.getEncoder().encode(second), 76, "\r\n", new Random(0), false)), DecodeMonitor.STRICT, true));
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        thread.start();
        thread.join();
        Assert.assertArrayEquals(second, result[0]);
        Assert.assertArrayEquals(java.util.Arrays.copyOf(first, 100), start);
    }

    @Test
    public void linesCutByTheFillsShouldBeDecodedAsWithoutBatches() throws Exception {
        Random random = new Random(11);
        for (int i = 0; i < 3000; i++) {
            byte[] data = new byte[random.nextInt(9000)];
            random.nextBytes(data);
            String separator = random.nextInt(3) == 0 ? "\n" : "\r\n";
            byte[] encoded = lines(java.util.Base64.getEncoder().encode(data), 4 * (1 + random.nextInt(40)), separator, new Random(0), false);
            if (encoded.length > 0) {
                for (int bad = random.nextInt(4); bad > 0; bad--) {
                    encoded[random.nextInt(encoded.length)] = (byte) "*= A\n".charAt(random.nextInt(5));
                }
            }
            int maxFill = 1 + random.nextInt(5000);
            int failAt = random.nextInt(3) == 0 ? random.nextInt(encoded.length + 1) : -1;
            int maxRead = 1 + random.nextInt(6000);
            long seed = random.nextLong();
            CountingMonitor withBatches = new CountingMonitor();
            CountingMonitor withoutBatches = new CountingMonitor();
            Assert.assertEquals(
                readAll(new Base64InputStream(1536, new CutStream(encoded, maxFill, failAt, seed), withoutBatches, false), maxRead, seed),
                readAll(new Base64InputStream(1536, new CutStream(encoded, maxFill, failAt, seed), withBatches, true), maxRead, seed));
            Assert.assertEquals(
                readAll(new Base64InputStream(1536, new CutStream(encoded, maxFill, failAt, seed), DecodeMonitor.STRICT, false), maxRead, seed),
                readAll(new Base64InputStream(1536, new CutStream(encoded, maxFill, failAt, seed), DecodeMonitor.STRICT, true), maxRead, seed));
            Assert.assertEquals(withoutBatches.warnings, withBatches.warnings);
        }
    }

    /** What each read returns, up to the end or the failure. */
    private static String readAll(Base64InputStream in, int maxRead, long seed) {
        Random random = new Random(seed);
        StringBuilder out = new StringBuilder();
        try {
            for (;;) {
                byte[] chunk = new byte[1 + random.nextInt(maxRead)];
                int read = in.read(chunk);
                if (read < 0) {
                    in.close();
                    return out.append("end").toString();
                }
                out.append(read).append(':').append(java.util.Arrays.hashCode(java.util.Arrays.copyOf(chunk, read))).append(' ');
            }
        } catch (IOException e) {
            return out.append(e.getMessage()).toString();
        }
    }

    /** Returns a few bytes per read, and may fail at an offset; never read again after its end. */
    private static final class CutStream extends java.io.InputStream {
        private final byte[] bytes;
        private final int maxFill;
        private final int failAt;
        private final Random random;
        private int position;
        private boolean ended;

        CutStream(byte[] bytes, int maxFill, int failAt, long seed) {
            this.bytes = bytes;
            this.maxFill = maxFill;
            this.failAt = failAt;
            this.random = new Random(seed);
        }

        @Override
        public int read() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            Assert.assertFalse(ended);
            if (position == failAt) {
                throw new IOException("cut");
            }
            if (position == bytes.length) {
                ended = true;
                return -1;
            }
            int end = position < failAt ? failAt : bytes.length;
            int n = Math.min(Math.min(len, 1 + random.nextInt(maxFill)), end - position);
            System.arraycopy(bytes, position, b, off, n);
            position += n;
            return n;
        }
    }

    @Test
    public void aStreamClosedByAnotherThreadShouldNotBreakTheReadInProgress() throws Exception {
        byte[] encoded = encodedLines(20000, "\r\n");
        Base64InputStream[] stream = new Base64InputStream[1];
        java.io.InputStream closing = new java.io.InputStream() {
            private int position;

            @Override
            public int read() {
                throw new UnsupportedOperationException();
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                if (position > 8000) {
                    Thread closer = new Thread(() -> {
                        try {
                            stream[0].close();
                        } catch (IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    });
                    closer.start();
                    try {
                        closer.join();
                    } catch (InterruptedException e) {
                        throw new IOException(e);
                    }
                }
                int n = Math.min(len, encoded.length - position);
                System.arraycopy(encoded, position, b, off, n);
                position += n;
                return n == 0 ? -1 : n;
            }
        };
        stream[0] = new Base64InputStream(1536, closing, DecodeMonitor.SILENT, true);
        byte[] data = new byte[20000];
        new Random(20000).nextBytes(data);
        byte[] decoded = new byte[20000];
        Assert.assertEquals(decoded.length, stream[0].read(decoded));
        Assert.assertArrayEquals(data, decoded);
    }

    @Test
    public void theArraysOfAStreamReadByTwoThreadsShouldNotBeKept() throws Exception {
        byte[] data = new byte[20000];
        new Random(20000).nextBytes(data);
        Base64InputStream stream = new Base64InputStream(1536, InputStreams.create(encodedLines(20000, "\r\n")), DecodeMonitor.STRICT, true);
        Assert.assertEquals(100, stream.read(new byte[100]));
        Thread other = new Thread(() -> {
            try {
                stream.read(new byte[100]);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        other.start();
        other.join();
        Object batch = stream.batch();
        Assert.assertNotNull(batch);
        stream.close();
        // still there for a read in progress, and not given to the next stream
        Assert.assertSame(batch, stream.batch());
        Base64InputStream next = new Base64InputStream(1536, InputStreams.create(encodedLines(20000, "\r\n")), DecodeMonitor.STRICT, true);
        next.read(new byte[100]);
        Assert.assertNotNull(next.batch());
        Assert.assertNotSame(batch, next.batch());
        next.close();
    }
}
