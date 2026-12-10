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

import org.junit.Assert;
import static org.junit.Assert.fail;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;

public class QuotedPrintableOutputStreamTest {

    @Test
    public void testEncode() throws IOException {
        ByteArrayOutputStream bos;
        QuotedPrintableOutputStream encoder;

        /*
         * Simple initial test.
         */
        bos = new ByteArrayOutputStream();
        encoder = new QuotedPrintableOutputStream(bos, false);
        encoder.write(fromString("This is the plain text message containing a few euros: 100 \u20ac!"));
        encoder.close();
        Assert.assertEquals("This is the plain text message containing a few euros: 100 =E2=82=AC!",
                toString(bos.toByteArray()));
    }

    @Test
    public void testEncodeUnderlyingStreamStaysOpen() throws IOException {
        ByteArrayOutputStream bos;
        QuotedPrintableOutputStream encoder;

        bos = new ByteArrayOutputStream();
        encoder = new QuotedPrintableOutputStream(bos, false);
        encoder.write(fromString("This is the plain text message containing a few euros: 100 \u20ac!"));
        encoder.close();

        try {
            encoder.write('b');
            Assert.fail();
        } catch (IOException expected) {
        }

        bos.write('y');
        bos.write('a');
        bos.write('d');
        bos.write('a');
        Assert.assertEquals("This is the plain text message containing a few euros: 100 =E2=82=AC!yada",
                toString(bos.toByteArray()));
    }

    @Test
    public void testEncodeSpecials() throws IOException {
        ByteArrayOutputStream bos;
        QuotedPrintableOutputStream encoder;

        bos = new ByteArrayOutputStream();
        encoder = new QuotedPrintableOutputStream(bos, false);
        encoder.write(fromString("Testing \u20ac special . chars = also at the end ="));
        encoder.close();
        Assert.assertEquals("Testing =E2=82=AC special =2E chars =3D also at the end =3D",
                toString(bos.toByteArray()));
    }

    @Test
    public void testEncodeWrapping() throws IOException {
        ByteArrayOutputStream bos;
        QuotedPrintableOutputStream encoder;

        bos = new ByteArrayOutputStream();
        encoder = new QuotedPrintableOutputStream(bos, false);
        encoder.write(fromString("This is a very very very very very very very very very very very very very very very long line"));
        encoder.close();
        Assert.assertEquals("This is a very very very very very very very very very very very very very =\r\nvery very long line",
                toString(bos.toByteArray()));
    }

    private byte[] fromString(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            fail(e.getMessage());
            return null;
        }
    }

    private String toString(byte[] b) {
        try {
            return new String(b, "US-ASCII");
        } catch (UnsupportedEncodingException e) {
            fail(e.getMessage());
            return null;
        }
    }

    @Test
    public void encodeShouldNeverStartALineWithADash() throws Exception {
        String a75 = new String(new char[75]).replace('\0', 'a');
        String[] inputs = {"--b\r\n" + a75 + "--b", "x\r\n--b\r\n-", a75 + "a-b", "-"};
        for (boolean binary : new boolean[] {false, true}) {
            for (String input : inputs) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                QuotedPrintableOutputStream qp = new QuotedPrintableOutputStream(out, binary);
                qp.write(input.getBytes("US-ASCII"));
                qp.close();
                String encoded = out.toString("US-ASCII");
                for (String line : encoded.split("\r\n")) {
                    Assert.assertFalse(encoded, line.startsWith("-"));
                    Assert.assertTrue(encoded, line.length() <= 76);
                }
                ByteArrayOutputStream decoded = new ByteArrayOutputStream();
                QuotedPrintableInputStream in = new QuotedPrintableInputStream(
                        new java.io.ByteArrayInputStream(out.toByteArray()));
                int b;
                while ((b = in.read()) != -1) {
                    decoded.write(b);
                }
                Assert.assertEquals(input, decoded.toString("US-ASCII"));
            }
        }
    }

    @Test
    public void encodeShouldKeepADashInsideALine() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        QuotedPrintableOutputStream qp = new QuotedPrintableOutputStream(out, false);
        qp.write("a--b\r\n-x".getBytes("US-ASCII"));
        qp.close();
        Assert.assertEquals("a--b\r\n=2Dx", out.toString("US-ASCII"));
    }

    @Test
    public void encodeShouldRoundTripRandomBytesWhateverTheChunksAndBufferSize() throws Exception {
        java.util.Random random = new java.util.Random(42);
        byte[] alphabet = "ab-.= \t\r\nZ~\u0000".getBytes("ISO-8859-1");
        for (int round = 0; round < 2000; round++) {
            byte[] input = new byte[random.nextInt(300)];
            for (int i = 0; i < input.length; i++) {
                input[i] = random.nextInt(4) == 0 ? (byte) random.nextInt(256) : alphabet[random.nextInt(alphabet.length)];
            }
            boolean binary = random.nextBoolean();
            byte[] whole = encode(input, binary, 1024, input.length + 1, random);
            byte[] chunked = encode(input, binary, 1 + random.nextInt(8), 1 + random.nextInt(10), random);
            Assert.assertArrayEquals(whole, chunked);
            String encoded = new String(whole, "ISO-8859-1");
            for (String line : encoded.split("\r\n")) {
                Assert.assertFalse(encoded, line.startsWith("-"));
                Assert.assertTrue(encoded, line.length() <= 76);
                Assert.assertFalse(encoded, line.contains("."));
            }
            ByteArrayOutputStream decoded = new ByteArrayOutputStream();
            QuotedPrintableInputStream in = new QuotedPrintableInputStream(new java.io.ByteArrayInputStream(whole));
            int b;
            while ((b = in.read()) != -1) {
                decoded.write(b);
            }
            Assert.assertArrayEquals(encoded, input, decoded.toByteArray());
        }
    }

    private static byte[] encode(byte[] input, boolean binary, int bufferSize, int maxChunk, java.util.Random random) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        QuotedPrintableOutputStream qp = new QuotedPrintableOutputStream(bufferSize, out, binary);
        int off = 0;
        while (off < input.length) {
            int len = Math.min(input.length - off, 1 + random.nextInt(maxChunk));
            qp.write(input, off, len);
            off += len;
        }
        qp.close();
        return out.toByteArray();
    }

    @Test
    public void aRecycledBufferShouldNotLeakTheBytesOfAnEarlierStream() throws IOException {
        byte[] first = new byte[5000];
        java.util.Arrays.fill(first, (byte) 'a');
        ByteArrayOutputStream ignored = new ByteArrayOutputStream();
        QuotedPrintableOutputStream encoder = new QuotedPrintableOutputStream(ignored, false);
        encoder.write(first);
        encoder.close();

        // the buffer of the first stream, given back, is taken again here
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        encoder = new QuotedPrintableOutputStream(bos, false);
        encoder.write("Hello=".getBytes("US-ASCII"));
        encoder.flush();
        Assert.assertEquals("Hello=3D", new String(bos.toByteArray(), "US-ASCII"));
        encoder.close();
        Assert.assertEquals("Hello=3D", new String(bos.toByteArray(), "US-ASCII"));
    }

    @Test
    public void writesToTheWrappedStreamShouldNotExceedTheBufferSize() throws IOException {
        final java.util.List<Integer> writes = new java.util.ArrayList<>();
        java.io.OutputStream out = new java.io.OutputStream() {
            @Override
            public void write(int b) {
                writes.add(1);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                writes.add(len);
            }
        };
        QuotedPrintableOutputStream encoder = new QuotedPrintableOutputStream(100, out, false);
        byte[] body = new byte[1000];
        java.util.Arrays.fill(body, (byte) 'a');
        encoder.write(body);
        encoder.close();
        for (int len : writes) {
            Assert.assertTrue("write of " + len + " bytes", len <= 100);
        }
    }

    @Test
    public void twoStreamsOpenAtOnceShouldNotShareTheirBuffer() throws IOException {
        ByteArrayOutputStream bos1 = new ByteArrayOutputStream();
        ByteArrayOutputStream bos2 = new ByteArrayOutputStream();
        QuotedPrintableOutputStream encoder1 = new QuotedPrintableOutputStream(bos1, false);
        QuotedPrintableOutputStream encoder2 = new QuotedPrintableOutputStream(bos2, false);
        encoder1.write("first".getBytes("US-ASCII"));
        encoder2.write("second".getBytes("US-ASCII"));
        encoder1.close();
        encoder2.close();
        Assert.assertEquals("first", new String(bos1.toByteArray(), "US-ASCII"));
        Assert.assertEquals("second", new String(bos2.toByteArray(), "US-ASCII"));
    }

    @Test
    public void flushAfterAFailedCloseShouldNotWriteTheReleasedBuffer() throws IOException {
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        java.io.OutputStream failing = new java.io.OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("broken");
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                if (len > 0) {
                    throw new IOException("broken");
                }
            }
        };
        QuotedPrintableOutputStream encoder = new QuotedPrintableOutputStream(failing, false);
        encoder.write("pending".getBytes("US-ASCII"));
        try {
            encoder.close();
            fail("close should fail");
        } catch (IOException expected) {
            // the buffer went back to the pool all the same
        }
        // takes the released buffer and fills it
        QuotedPrintableOutputStream other = new QuotedPrintableOutputStream(written, false);
        other.write("secret".getBytes("US-ASCII"));
        encoder.flush();
        other.close();
        Assert.assertEquals("secret", new String(written.toByteArray(), "US-ASCII"));
    }
}
