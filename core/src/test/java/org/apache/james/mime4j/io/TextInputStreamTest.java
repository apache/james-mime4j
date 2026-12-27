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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;
import java.nio.charset.Charset;
import java.security.SecureRandom;

import org.apache.james.mime4j.Charsets;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Assert;
import org.junit.Test;

public class TextInputStreamTest {

    private static final String SWISS_GERMAN_HELLO = "Gr\374ezi_z\344m\344";
    private static final String RUSSIAN_HELLO = "\u0412\u0441\u0435\u043C_\u043F\u0440\u0438\u0432\u0435\u0442";
    private static final String TEST_STRING = "Hello and stuff " + SWISS_GERMAN_HELLO + " " + RUSSIAN_HELLO;
    private static final String LARGE_TEST_STRING;

    static {
        StringBuilder buffer = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            buffer.append(TEST_STRING);
        }
        LARGE_TEST_STRING = buffer.toString();
    }

    private static void singleByteReadTest(final String testString) throws IOException {
        byte[] bytes = ContentUtil.toByteArray(testString, Charsets.UTF_8);
        InputStream in = new TextInputStream(testString, Charsets.UTF_8, 1024);
        for (byte b : bytes) {
            int read = in.read();
            assertTrue(read >= 0);
            assertTrue(read <= 255);
            assertEquals(b, (byte) read);
        }
        in.close();
        assertEquals(-1, in.read());
    }

    private static void bufferedReadTest(final String testString) throws IOException {
        SecureRandom rnd = new SecureRandom();
        byte[] expected = ContentUtil.toByteArray(testString, Charsets.UTF_8);
        InputStream in = new TextInputStream(testString, Charsets.UTF_8, 1024);
        byte[] buffer = new byte[128];
        int offset = 0;
        while (true) {
            int bufferOffset = rnd.nextInt(64);
            int bufferLength = rnd.nextInt(64);
            int read = in.read(buffer, bufferOffset, bufferLength);
            if (read == -1) {
                assertEquals(offset, expected.length);
                break;
            } else {
                assertTrue(read <= bufferLength);
                while (read > 0) {
                    assertTrue(offset < expected.length);
                    assertEquals(expected[offset], buffer[bufferOffset]);
                    offset++;
                    bufferOffset++;
                    read--;
                }
            }
        }
        in.close();
    }

    @Test
    public void testSingleByteRead() throws IOException {
        singleByteReadTest(TEST_STRING);
    }

    @Test
    public void testLargeSingleByteRead() throws IOException {
        singleByteReadTest(LARGE_TEST_STRING);
    }

    @Test
    public void testBufferedRead() throws IOException {
        bufferedReadTest(TEST_STRING);
    }

    @Test
    public void testLargeBufferedRead() throws IOException {
        bufferedReadTest(LARGE_TEST_STRING);
    }

    @Test
    public void testReadZero() throws Exception {
        InputStream r = new TextInputStream("test", Charsets.UTF_8, 1024);
        byte[] bytes = new byte[30];
        Assert.assertEquals(0, r.read(bytes, 0, 0));
        r.close();
    }

    @Test
    public void testReadZero2() throws Exception {
        InputStream r = new TextInputStream("test", Charsets.US_ASCII, 1024);
        byte[] bytes = new byte[30];
        assertEquals(2, r.read(bytes, 0, 2));
        assertEquals(0, r.read(bytes, 2, 0));
        assertEquals(0, r.read(bytes, 2, 0));
        assertEquals(2, r.read(bytes, 2, 2));
        assertEquals(-1, r.read(bytes, 4, 0));
        assertEquals(-1, r.read(bytes, 4, 2));
    }

    @Test
    public void testSkip() throws Exception {
        InputStream r = new TextInputStream("test", Charsets.UTF_8, 1024);
        r.skip(1);
        r.skip(2);
        Assert.assertEquals('t', r.read());
        r.skip(100);
        Assert.assertEquals(-1, r.read());
        r.close();
    }

    @Test
    public void testMarkReset() throws Exception {
        InputStream r = new TextInputStream("test", Charsets.UTF_8, 1024);
        r.skip(2);
        r.mark(0);
        Assert.assertEquals('s', r.read());
        Assert.assertEquals('t', r.read());
        Assert.assertEquals(-1, r.read());
        r.reset();
        Assert.assertEquals('s', r.read());
        Assert.assertEquals('t', r.read());
        Assert.assertEquals(-1, r.read());
        r.reset();
        r.reset();
        r.close();
    }

    @Test
    public void testStatefulCharsetEndsInInitialState() throws Exception {
        Charset iso2022jp = Charset.forName("ISO-2022-JP");
        String text = "\u3053\u3093";
        byte[] expected = text.getBytes(iso2022jp); // ESC $ B $3$s ESC ( B

        InputStream in = new TextInputStream(text, iso2022jp, 1024);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        Assert.assertArrayEquals(expected, out.toByteArray());

        // byte by byte, with a buffer too small for the final escape sequence
        in = new TextInputStream(text, iso2022jp, 4);
        out.reset();
        int b;
        while ((b = in.read()) != -1) {
            out.write(b);
        }
        Assert.assertArrayEquals(expected, out.toByteArray());

        // re-read after a reset
        in = new TextInputStream(text, iso2022jp, 1024);
        in.mark(0);
        while (in.read() != -1) {
            // drain
        }
        in.reset();
        out.reset();
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        Assert.assertArrayEquals(expected, out.toByteArray());
    }

    // The encoder reads the text through a window of 256 chars: what crosses it must not change
    @Test
    public void shouldEncodeAsStringGetBytesAcrossWindows() throws Exception {
        java.util.Random random = new java.util.Random(42);
        String alphabet = "aZ0 \u00e9\u20ac\ud83d\ude00\ud83d\ude00\ud800\udc00\u3053";
        Charset[] charsets = {Charsets.UTF_8, Charsets.ISO_8859_1, Charsets.US_ASCII, Charset.forName("UTF-16"),
            Charset.forName("ISO-2022-JP")};
        int[] lengths = {0, 1, 255, 256, 257, 511, 1023, 1024, 1025, 3000};
        for (Charset charset : charsets) {
            for (int length : lengths) {
                StringBuilder sb = new StringBuilder(length);
                for (int i = 0; i < length; i++) {
                    sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
                }
                String text = sb.toString();
                byte[] expected = text.getBytes(charset);
                Assert.assertArrayEquals(charset + " " + length, expected,
                    drain(new TextInputStream(text, charset, 1024)));
                Assert.assertArrayEquals(charset + " " + length + " small buffer", expected,
                    drain(new TextInputStream(text, charset, 7)));
                Assert.assertArrayEquals(charset + " " + length + " StringBuilder", expected,
                    drain(new TextInputStream(new StringBuilder(text), charset, 1024)));
            }
        }
    }

    @Test
    public void shouldEncodeASurrogatePairSplitByTheWindow() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 255; i++) {
            sb.append('a');
        }
        String text = sb.append("\ud83d\ude00b").toString();
        Assert.assertArrayEquals(text.getBytes(Charsets.UTF_8), drain(new TextInputStream(text, Charsets.UTF_8, 1024)));
    }

    @Test
    public void skipAndMarkShouldWorkAcrossWindows() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            sb.append((char) ('a' + i % 26));
        }
        String text = sb.toString();
        InputStream in = new TextInputStream(text, Charsets.US_ASCII, 16);
        Assert.assertEquals(1500, in.available());
        Assert.assertEquals(2000, in.skip(2000));
        Assert.assertEquals(500, in.available());
        in.mark(0);
        Assert.assertEquals(text.substring(2000), new String(drain(in), Charsets.US_ASCII));
        in.reset();
        Assert.assertEquals(text.substring(2000), new String(drain(in), Charsets.US_ASCII));
        Assert.assertEquals(0, in.skip(10));
    }

    // A buffer smaller than the bytes of one char made read() loop forever
    @Test(timeout = 10000)
    public void shouldEncodeACharLargerThanTheBuffer() throws Exception {
        String text = "a\u20ac\ud83d\ude00b";
        Assert.assertArrayEquals(text.getBytes(Charsets.UTF_8), drain(new TextInputStream(text, Charsets.UTF_8, 1)));

        InputStream in = new TextInputStream(text, Charsets.UTF_8, 2);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            out.write(b);
        }
        Assert.assertArrayEquals(text.getBytes(Charsets.UTF_8), out.toByteArray());

        Charset iso2022jp = Charset.forName("ISO-2022-JP");
        String kanji = "\u3053\u3093";
        Assert.assertArrayEquals(kanji.getBytes(iso2022jp), drain(new TextInputStream(kanji, iso2022jp, 1)));
    }

    // skip counted chars not encoded yet: the encoded bytes were still read, the chars after
    // them dropped, and a multi-byte char counted as one
    @Test
    public void skipShouldSkipBytes() throws Exception {
        InputStream in = new TextInputStream("\u20acabc", Charsets.UTF_8, 1024);
        Assert.assertEquals(1, in.skip(1));
        Assert.assertEquals(0x82, in.read());
        Assert.assertEquals(2, in.skip(2));
        Assert.assertEquals('b', in.read());
        Assert.assertEquals(1, in.skip(10));
        Assert.assertEquals(-1, in.read());
        Assert.assertEquals(0, in.skip(10));
    }

    @Test
    public void skipShouldNotLoseTheBytesAlreadyEncoded() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            sb.append((char) ('a' + i % 26));
        }
        String text = sb.toString();
        InputStream in = new TextInputStream(text, Charsets.US_ASCII, 1024);
        Assert.assertEquals(text.charAt(0), in.read());
        Assert.assertEquals(10, in.skip(10));
        Assert.assertEquals(text.substring(11), new String(drain(in), Charsets.US_ASCII));
    }

    @Test
    public void availableShouldNotExceedTheBytesLeft() throws Exception {
        String text = "\u20acabc";
        InputStream in = new TextInputStream(text, Charsets.UTF_8, 1024);
        int left = text.getBytes(Charsets.UTF_8).length;
        while (true) {
            int available = in.available();
            Assert.assertTrue(available + " > " + left, available <= left);
            if (in.read() == -1) {
                break;
            }
            left--;
        }
        Assert.assertEquals(0, in.available());
    }

    // mark() recorded the position of the encoder, ahead of the reader by the bytes encoded but
    // not read: reset() replayed them before the text again
    @Test
    public void resetShouldReturnToTheMarkedByte() throws Exception {
        InputStream in = new TextInputStream("abcdef", Charsets.US_ASCII, 1024);
        in.mark(0);
        byte[] buf = new byte[3];
        Assert.assertEquals(3, in.read(buf));
        in.reset();
        Assert.assertEquals("abcdef", new String(drain(in), Charsets.US_ASCII));

        in = new TextInputStream("abcdef", Charsets.US_ASCII, 1024);
        Assert.assertEquals('a', in.read());
        in.mark(0);
        Assert.assertEquals('b', in.read());
        in.reset();
        Assert.assertEquals("bcdef", new String(drain(in), Charsets.US_ASCII));
    }

    @Test
    public void resetShouldReturnToTheMarkedByteOfAStatefulCharset() throws Exception {
        Charset iso2022jp = Charset.forName("ISO-2022-JP");
        String text = "a\u3053\u3093b\u3053";
        byte[] expected = text.getBytes(iso2022jp);
        for (int markAt = 0; markAt <= expected.length; markAt++) {
            InputStream in = new TextInputStream(text, iso2022jp, 4);
            Assert.assertEquals(markAt, in.skip(markAt));
            in.mark(0);
            drain(in);
            in.reset();
            Assert.assertArrayEquals("mark at " + markAt,
                java.util.Arrays.copyOfRange(expected, markAt, expected.length), drain(in));
        }
    }

    private static byte[] drain(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[100];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    @Test
    public void zeroLengthReadAtTheEndShouldReturnEndOfStreamAsByteArrayInputStream() throws IOException {
        // MIME4J-241: -1, as ByteArrayInputStream, rather than the 0 InputStream#read specifies
        InputStream in = new TextInputStream("a", Charsets.US_ASCII, 1024);
        Assert.assertEquals(0, in.read(new byte[4], 0, 0));
        Assert.assertEquals('a', in.read());
        Assert.assertEquals(-1, in.read(new byte[4], 0, 0));
        Assert.assertEquals(new java.io.ByteArrayInputStream(new byte[0]).read(new byte[4], 0, 0),
            in.read(new byte[4], 0, 0));
    }

    @Test
    public void secondResetShouldGoBackToTheSameMark() throws IOException {
        InputStream in = new TextInputStream("abc", Charsets.US_ASCII, 1024);
        in.mark(10);
        Assert.assertEquals('a', in.read());
        in.reset();
        Assert.assertEquals('a', in.read());
        in.reset();
        Assert.assertEquals('a', in.read());
        Assert.assertEquals('b', in.read());
        in.reset();
        Assert.assertEquals("abc", new String(drain(in), Charsets.US_ASCII));
    }

    @Test
    public void readWithOverflowingOffsetAndLengthShouldThrowWithoutConsuming() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            text.append('a');
        }
        // buffer size 1: the bytes were copied one chunk at a time until off reached b.length
        InputStream in = new TextInputStream(text.toString(), Charsets.US_ASCII, 1);
        try {
            in.read(new byte[17], 1, Integer.MAX_VALUE);
            Assert.fail("IndexOutOfBoundsException expected");
        } catch (IndexOutOfBoundsException expected) {
            // len > b.length - off
        }
        Assert.assertEquals(100, drain(in).length);
    }

    @Test
    public void readWithOverflowingOffsetAndLengthShouldThrowOnAShortText() throws IOException {
        InputStream in = new TextInputStream("a", Charsets.US_ASCII, 1024);
        try {
            in.read(new byte[4], 1, Integer.MAX_VALUE);
            Assert.fail("IndexOutOfBoundsException expected");
        } catch (IndexOutOfBoundsException expected) {
            // len > b.length - off
        }
        Assert.assertEquals('a', in.read());
    }

    @Test
    public void availableShouldNotExceedTheBytesLeftWhenASurrogatePairIsReplaced() throws IOException {
        InputStream in = new TextInputStream("a\uD83D\uDE00", Charsets.US_ASCII, 1024);
        Assert.assertEquals(2, in.available());
        Assert.assertArrayEquals("a?".getBytes(Charsets.US_ASCII), drain(in));
    }

    @Test
    public void availableShouldNotExceedTheBytesLeftAtAnyPosition() throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            sb.append(i % 7 == 0 ? "\uD83D\uDE00" : "a");
        }
        sb.append('\uD800'); // a lone surrogate, malformed: replaced by one byte
        String text = sb.toString();
        byte[] expected = drain(new TextInputStream(text, Charsets.US_ASCII, 16));
        InputStream in = new TextInputStream(text, Charsets.US_ASCII, 16);
        for (int read = 0; read <= expected.length; read++) {
            int available = in.available();
            Assert.assertTrue(available + " > " + (expected.length - read) + " at " + read,
                available <= expected.length - read);
            // a lower bound, but not a useless one: half of what is left at least
            Assert.assertTrue(available + " < half of " + (expected.length - read) + " at " + read,
                2 * available >= expected.length - read);
            if (read == 100) {
                in.mark(0);
            }
            if (in.read() == -1) {
                break;
            }
        }
        in.reset();
        int available = in.available();
        Assert.assertTrue(available <= expected.length - 100 && 2 * available >= expected.length - 100);
        Assert.assertEquals(expected.length - 100, drain(in).length);
    }


    @Test
    public void closedStreamShouldNotBeRead() throws Exception {
        InputStream in = new TextInputStream("test", Charsets.UTF_8, 1024);
        in.mark(0);
        Assert.assertEquals('t', in.read());
        in.close();
        in.close();
        Assert.assertThrows(IOException.class, in::read);
        Assert.assertThrows(IOException.class, () -> in.read(new byte[4]));
        Assert.assertThrows(IOException.class, () -> in.skip(1));
        Assert.assertThrows(IOException.class, in::available);
        Assert.assertThrows(IOException.class, in::reset);
    }

    @Test
    public void streamClosedAtItsEndShouldStayAtItsEnd() throws Exception {
        InputStream in = new TextInputStream("test", Charsets.UTF_8, 1024);
        drain(in);
        in.close();
        Assert.assertEquals(-1, in.read());
        Assert.assertEquals(-1, in.read(new byte[4]));
        Assert.assertEquals(0, in.skip(1));
        Assert.assertEquals(0, in.available());
    }

    @Test
    public void streamsOpenTogetherShouldNotShareTheBuffersOfAClosedOne() throws Exception {
        InputStream closed = new TextInputStream("closed", Charsets.UTF_8, 1024);
        Assert.assertEquals('c', closed.read());
        closed.close();
        closed.close();

        InputStream first = new TextInputStream("first", Charsets.UTF_8, 1024);
        InputStream second = new TextInputStream("second", Charsets.UTF_8, 1024);
        Assert.assertEquals('f', first.read());
        Assert.assertEquals('s', second.read());
        Assert.assertEquals("irst", new String(drain(first), Charsets.UTF_8));
        Assert.assertEquals("econd", new String(drain(second), Charsets.UTF_8));
        first.close();
        second.close();
    }

    @Test
    public void buffersOfAStreamUsedOnAnotherThreadShouldNotBeReused() throws Exception {
        // Closed on another thread: the arrays stay those of the stream
        TextInputStream closedElsewhere = new TextInputStream("first", Charsets.UTF_8, 1024);
        Assert.assertEquals('f', closedElsewhere.read());
        Object buffer = bufferOf(closedElsewhere);
        CompletableFuture.supplyAsync(() -> {
            try {
                closedElsewhere.close();
                return bufferOf(new TextInputStream("second", Charsets.UTF_8, 1024));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }, task -> new Thread(task).start()).thenAccept(other -> Assert.assertNotSame(buffer, other)).get();
        closedElsewhere.close();
        Assert.assertNotSame(buffer, bufferOf(new TextInputStream("third", Charsets.UTF_8, 1024)));

        // Read on another thread, closed here
        TextInputStream readElsewhere = new TextInputStream("first", Charsets.UTF_8, 1024);
        Object readBuffer = bufferOf(readElsewhere);
        CompletableFuture.runAsync(() -> {
            try {
                Assert.assertEquals('f', readElsewhere.read());
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }, task -> new Thread(task).start()).get();
        readElsewhere.close();
        Assert.assertNotSame(readBuffer, bufferOf(new TextInputStream("second", Charsets.UTF_8, 1024)));

        // Used and closed here
        TextInputStream local = new TextInputStream("first", Charsets.UTF_8, 1024);
        Object localBuffer = bufferOf(local);
        local.close();
        Assert.assertSame(localBuffer, bufferOf(new TextInputStream("second", Charsets.UTF_8, 1024)));
    }

    private static Object bufferOf(TextInputStream in) throws Exception {
        Field bbuf = TextInputStream.class.getDeclaredField("bbuf");
        bbuf.setAccessible(true);
        return ((ByteBuffer) bbuf.get(in)).array();
    }
}
