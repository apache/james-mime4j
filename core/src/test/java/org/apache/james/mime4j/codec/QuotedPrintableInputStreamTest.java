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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UnsupportedEncodingException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.commons.io.IOUtils;
import org.apache.james.mime4j.Charsets;
import org.apache.james.mime4j.io.InputStreams;
import org.junit.Assert;
import org.junit.Test;

public class QuotedPrintableInputStreamTest {

    private static String readText(final InputStream is) throws IOException {
        return IOUtils.toString(is, Charsets.ISO_8859_1.name());
    }

    private static String readTextByOne(final InputStream is) throws IOException {
        StringBuilder buf = new StringBuilder();
        Reader reader = new InputStreamReader(is, Charsets.ISO_8859_1.name());
        int ch;
        while ((ch = reader.read()) != -1) {
            buf.append((char) ch);
        }
        return buf.toString();
    }

    @Test
    public void testBasicDecode() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("=e1=e2=E3=E4\r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("\u00e1\u00e2\u00e3\u00e4\r\n", readText(decoder));
    }

    @Test
    public void testDecodeBufferWrapping() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("=e1=e2=E3=E4\r\n=e1=e2=E3=E4\r\n=e1=e2=E3=E4\r\n=e1=e2=E3=E4\r\n=e1=e2=E3=E4\r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("\u00e1\u00e2\u00e3\u00e4\r\n\u00e1\u00e2\u00e3\u00e4\r\n\u00e1\u00e2\u00e3" +
                "\u00e4\r\n\u00e1\u00e2\u00e3\u00e4\r\n\u00e1\u00e2\u00e3\u00e4\r\n", readText(decoder));
    }

    @Test
    public void testInvalidValueDecode() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("=e1=g2=E3=E4\r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("\u00e1=g2\u00e3\u00e4\r\n", readText(decoder));
    }

    @Test
    public void testDecodeTrailingBlanks() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("   =e1 =e2  =E3\t=E4  \t \t    \r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("   \u00e1 \u00e2  \u00e3\t\u00e4\r\n", readText(decoder));
    }

    @Test
    public void testCanonicalSoftBreakDecode() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("Soft line   =\r\nHard line   \r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("Soft line   Hard line\r\n", readText(decoder));
    }

    @Test
    public void testSoftBreakStrictMode() throws IOException {
        String input = "<?xml version=3D\"1.0\" standalone=3D\"no\"?>\r\n" +
                "<!DOCTYPE svg PUBLIC \"-//W3C//DTD SVG 1.1//EN\" \"http://www.w3.org/Graphics/=\r\n" +
                "SVG/1.1/DTD/svg11.dtd\" >\r\n";
        String expected = "<?xml version=\"1.0\" standalone=\"no\"?>\r\n" +
                "<!DOCTYPE svg PUBLIC \"-//W3C//DTD SVG 1.1//EN\" \"http://www.w3.org/Graphics/" +
                "SVG/1.1/DTD/svg11.dtd\" >\r\n";
        InputStream bis = InputStreams.createAscii(input);
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis, DecodeMonitor.STRICT);
        Assert.assertEquals(expected, readText(decoder));
    }

    @Test
    public void testInvalidCR() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("Invalid=\rCR\rHard line   \r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        // TODO is this what we really expect from decoding a stream including CR with no LF?
        Assert.assertEquals("Invalid=\rCR\rHard line\r\n", readText(decoder));
    }

    @Test
    public void testInvalidCRStrictMode() throws IOException {
        InputStream bis = InputStreams.createAscii("Invalid=\rCR\rHard line   \r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis, DecodeMonitor.STRICT);
        try {
            readText(decoder);
            Assert.fail("IOException should have been thrown");
        } catch (IOException expected) {
        }
    }

    @Test
    public void testSoftBreakLoneLFDecode() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("Soft line   =\nHard line   \r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("Soft line   Hard line\r\n", readText(decoder));
    }

    @Test
    public void testSpaceBeforeSoftBreakStrictMode() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("text before eq sign =\r\n text after LF");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis,DecodeMonitor.STRICT);
        Assert.assertEquals("text before eq sign  text after LF", readTextByOne(decoder));
    }

    @Test
    public void testSoftBreakTrailingBalnksDecode() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("Soft line   = \t \r\nHard line   \r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("Soft line   Hard line\r\n", readText(decoder));
    }

    @Test
    public void testBrokenSoftBreakDecode() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("Soft line   =\rHard line   \r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("Soft line   =\rHard line\r\n", readText(decoder));
    }

    @Test
    public void testEscapedEQDecode() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("width==340 height=3d200\r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("width=340 height=200\r\n", readText(decoder));
        // TODO this could be even decoded as width=40 height=200.
    }

    @Test
    public void testBrokenEscapedEQDecode() throws IOException, UnsupportedEncodingException {
        /*
         * This isn't valid qp (==) but it is known to occur in certain
         * messages, especially spam.
         */
        InputStream bis = InputStreams.createAscii("width==\r\n340 height=3d200\r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("width=340 height=200\r\n", readText(decoder));
    }

    @Test
    public void testSpacesBeforeEOL() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("some \r\n spaced\t\r\ncontent \t \r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals("some\r\n spaced\r\ncontent\r\n", readText(decoder));
    }


    @Test
    public void testDecodeEndOfStream1() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("01234567");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(6, bis, false);
        Assert.assertEquals("01234567", readText(decoder));
    }

    @Test
    public void testDecodeEndOfStream2() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("012345\r");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(6, bis, false);
        Assert.assertEquals("012345", readText(decoder));
    }

    @Test
    public void testDecodeEndOfStream3() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("012345\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(6, bis, false);
        Assert.assertEquals("012345\r\n", readText(decoder));
    }

    @Test
    public void testDecodeEndOfStream4() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("01234= ");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(6, bis, false);
        Assert.assertEquals("01234", readText(decoder));
    }

    @Test
    public void testDecodeEndOfStream5() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("01234=\r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(6, bis, false);
        Assert.assertEquals("01234", readText(decoder));
    }

    @Test
    public void testDecodeEndOfStream6() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("01234\r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(6, bis, false);
        Assert.assertEquals("01234\r\n", readText(decoder));
    }

    @Test
    public void testDecodePrematureClose() throws IOException, UnsupportedEncodingException {
        InputStream bis = InputStreams.createAscii("=e1=e2=E3=E4\r\n");
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bis);
        Assert.assertEquals('\u00e1', decoder.read());
        Assert.assertEquals('\u00e2', decoder.read());
        decoder.close();

        try {
            decoder.read();
            Assert.fail();
        } catch (IOException expected) {
        }
    }


    @Test
    public void closingTwiceShouldNotMakeTwoLaterStreamsShareABuffer() throws Exception {
        QuotedPrintableInputStream closed = new QuotedPrintableInputStream(InputStreams.createAscii("abc"), false);
        closed.close();
        closed.close();

        String first = "first=20text with  some   blanks=\r\n and more";
        String second = "SECOND=20TEXT WITH  SOME   BLANKS=\r\n AND MORE";
        QuotedPrintableInputStream in1 = new QuotedPrintableInputStream(InputStreams.createAscii(first), false);
        QuotedPrintableInputStream in2 = new QuotedPrintableInputStream(InputStreams.createAscii(second), false);
        StringBuilder out1 = new StringBuilder();
        StringBuilder out2 = new StringBuilder();
        int b1 = 0;
        int b2 = 0;
        while (b1 != -1 || b2 != -1) {
            if (b1 != -1 && (b1 = in1.read()) != -1) {
                out1.append((char) b1);
            }
            if (b2 != -1 && (b2 = in2.read()) != -1) {
                out2.append((char) b2);
            }
        }

        Assert.assertEquals("first text with  some   blanks and more", out1.toString());
        Assert.assertEquals("SECOND TEXT WITH  SOME   BLANKS AND MORE", out2.toString());
    }

    private static String decodeReadingAtMost(String encoded, int readSize) throws IOException {
        InputStream source = new FilterInputStream(InputStreams.createAscii(encoded)) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return super.read(b, off, Math.min(len, readSize));
            }
        };
        try (QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(source, false)) {
            return new String(IOUtils.toByteArray(decoder), "ISO-8859-1");
        }
    }

    @Test
    public void decodingShouldNotDependOnReadSizes() throws Exception {
        for (String encoded : new String[] {"7bY==\r\nYLY", "7bY==\nYLY", "a=3D=\r\nb", "a=\r\nb==c", "=4", "=", "a=\r"}) {
            String whole = decodeReadingAtMost(encoded, Integer.MAX_VALUE);
            for (int readSize = 1; readSize < 6; readSize++) {
                Assert.assertEquals(encoded + " read by " + readSize, whole, decodeReadingAtMost(encoded, readSize));
            }
        }
    }

    @Test
    public void malformedEscapeBeforeLineBreakKeepsTheLineBreak() throws Exception {
        InputStream in = new QuotedPrintableInputStream(InputStreams.createAscii("a=2\r\nb\r\n"), DecodeMonitor.SILENT);
        // "=2" is left as is (MIME4J-160), the CRLF stays one line break
        Assert.assertEquals("a=2\r\nb\r\n", readText(in));
    }

    private static byte[] blanksThenX(int blanks) {
        byte[] encoded = new byte[blanks + 1];
        Arrays.fill(encoded, 0, blanks, (byte) ' ');
        encoded[blanks] = 'x';
        return encoded;
    }

    private static byte[] decodeReadingBy(byte[] encoded, int readSize) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(encoded.length);
        try (QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(new ByteArrayInputStream(encoded), false)) {
            byte[] buffer = new byte[readSize];
            for (int n = decoder.read(buffer); n != -1; n = decoder.read(buffer)) {
                out.write(buffer, 0, n);
            }
        }
        return out.toByteArray();
    }

    @Test(timeout = 5000)
    public void longRunOfBlanksShouldDecodeInLinearTime() throws Exception {
        // Draining the blanks by removing the served bytes from the front of the buffer moved
        // about N^2 / 2L bytes: some 2 TB here, about a minute
        byte[] encoded = blanksThenX(16 * 1024 * 1024);
        Assert.assertArrayEquals(encoded, decodeReadingBy(encoded, 64));
    }

    private static String repeat(String text, int times) {
        StringBuilder sb = new StringBuilder(text.length() * times);
        for (int i = 0; i < times; i++) {
            sb.append(text);
        }
        return sb.toString();
    }

    @Test(timeout = 5000)
    public void bareCarriageReturnsAfterBlanksShouldDecodeInLinearTime() throws Exception {
        // Each bare CR listed every pending blank in a warning, even for the SILENT monitor:
        // about n^2 / 8 appends for " \r" repeated, terabytes of garbage for 1 MB
        // every byte comes out, whatever the order of the CRs and the blanks held back
        String pairs = repeat(" \r", 200000) + "x";
        Assert.assertEquals(pairs.length(),
            readText(new QuotedPrintableInputStream(InputStreams.createAscii(pairs), DecodeMonitor.SILENT)).length());

        String runs = repeat(" ", 200000) + repeat("\r", 200000) + "x";
        Assert.assertEquals(runs.length(),
            readText(new QuotedPrintableInputStream(InputStreams.createAscii(runs), DecodeMonitor.SILENT)).length());
    }

    @Test
    public void ignoredBlanksWarningShouldListABoundedNumberOfBlanks() throws Exception {
        final List<String> warnings = new ArrayList<>();
        DecodeMonitor monitor = new DecodeMonitor() {
            @Override
            public boolean warn(String error, String dropDesc) {
                if (error.equals("ignored blanks")) {
                    warnings.add(dropDesc);
                }
                return false;
            }
        };
        String encoded = repeat(" ", 1000) + "\r\rx";
        Assert.assertEquals("\r\r" + repeat(" ", 1000) + "x",
            readText(new QuotedPrintableInputStream(InputStreams.createAscii(encoded), monitor)));
        Assert.assertEquals(Arrays.asList(repeat(" 32", 64) + " ...", repeat(" 32", 64) + " ..."), warnings);

        warnings.clear();
        readText(new QuotedPrintableInputStream(InputStreams.createAscii(" \t\rx"), monitor));
        Assert.assertEquals(Arrays.asList(" 32 9"), warnings);
    }

    @Test
    public void longRunOfBlanksShouldDecodeUnchangedWhateverTheReadSize() throws Exception {
        byte[] encoded = blanksThenX(100000);
        Assert.assertArrayEquals(encoded, decodeReadingBy(encoded, 4096));
        Assert.assertArrayEquals(encoded, decodeReadingBy(encoded, 1));
        try (QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(new ByteArrayInputStream(encoded), false)) {
            Assert.assertArrayEquals(encoded, IOUtils.toByteArray(decoder));
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(new ByteArrayInputStream(encoded), false)) {
            for (int b = decoder.read(); b != -1; b = decoder.read()) {
                bytes.write(b);
            }
        }
        Assert.assertArrayEquals(encoded, bytes.toByteArray());
    }

    @Test
    public void blanksSpillingOverSeveralReadsShouldKeepTheTextAfterThem() throws Exception {
        String encoded = "a" + new String(blanksThenX(10000), "US-ASCII") + "=3D \r\n" + "  b  \r\nc";
        String expected = "a" + new String(blanksThenX(10000), "US-ASCII") + "=\r\n  b\r\nc";
        for (int readSize : new int[] {1, 3, 100, 4096, 20000}) {
            Assert.assertEquals("read by " + readSize, expected,
                new String(decodeReadingBy(encoded.getBytes("US-ASCII"), readSize), "US-ASCII"));
        }
    }

    // decodes with a buffer of bufsize bytes, reading readSize bytes at a time
    private static byte[] decodeWith(String encoded, int bufsize, int readSize, boolean strict) throws IOException {
        QuotedPrintableInputStream decoder = new QuotedPrintableInputStream(bufsize,
            new ByteArrayInputStream(encoded.getBytes(Charsets.ISO_8859_1)), strict);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[readSize];
        int n;
        while ((n = decoder.read(buf, 0, readSize)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    // The run loop of read0 decodes escapes and single spaces: an escape cut by the end of the
    // buffer, a space at the last free byte of the caller's buffer and an escape before a soft
    // line break go through the general path, with the same result
    @Test
    public void runLoopShouldDecodeTheSameWhateverTheBufferAndReadSizes() throws IOException {
        String[] encoded = {
            "R=C3=A9union de lundi =C3=A0 10h",
            "a=C3=A9=\r\nb c=E9=\r\n=E9 d=3D=3d e",
            "abc =C3=A9\r\nd  e \r\nf=\r\n g=c3=a9",
            "x=4 y=ZZ z=4\r\nw =",
        };
        // the decoded bytes, read as ISO-8859-1: "\u00c3\u00a9" is the UTF-8 of an e acute
        String[] expected = {
            "R\u00c3\u00a9union de lundi \u00c3\u00a0 10h",
            "a\u00c3\u00a9b c\u00e9\u00e9 d== e",
            "abc \u00c3\u00a9\r\nd  e\r\nf g\u00c3\u00a9",
            null,
        };
        for (int k = 0; k < encoded.length; k++) {
            byte[] reference = decodeWith(encoded[k], 1024, 1024, false);
            if (expected[k] != null) {
                Assert.assertEquals(expected[k], new String(reference, Charsets.ISO_8859_1));
            }
            for (int bufsize = 4; bufsize <= 12; bufsize++) {
                for (int readSize = 1; readSize <= 5; readSize++) {
                    Assert.assertArrayEquals(encoded[k] + " bufsize " + bufsize + " read " + readSize,
                        reference, decodeWith(encoded[k], bufsize, readSize, false));
                }
            }
        }
    }
}
