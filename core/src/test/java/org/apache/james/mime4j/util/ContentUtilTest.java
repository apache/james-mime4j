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

package org.apache.james.mime4j.util;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;

import org.junit.Assert;
import org.junit.Test;

public class ContentUtilTest {

    private static byte[] bytes(ByteSequence sequence) {
        return sequence.toByteArray();
    }

    @Test
    public void encodeShouldReturnNullForNull() {
        Assert.assertNull(ContentUtil.encode((CharSequence) null));
    }

    @Test
    public void encodeShouldGiveTheAsciiBytes() {
        Assert.assertArrayEquals("From: a@b.c".getBytes(StandardCharsets.US_ASCII),
            bytes(ContentUtil.encode("From: a@b.c")));
    }

    @Test
    public void encodeShouldGiveEmptyBytesForEmptyString() {
        Assert.assertEquals(0, ContentUtil.encode("").length());
    }

    @Test
    public void encodeShouldEncodeNonAsciiAsUtf8() {
        String value = "Frédéric <中@é.fr> 😀";
        Assert.assertArrayEquals(value.getBytes(StandardCharsets.UTF_8), bytes(ContentUtil.encode(value)));
    }

    @Test
    public void encodeShouldReplaceAnUnpairedSurrogateAsCharsetEncodeDoes() {
        String value = "a\uD800b\uDC00c\uD83D";
        Assert.assertArrayEquals(bytes(ContentUtil.encode(StandardCharsets.UTF_8, value)),
            bytes(ContentUtil.encode(value)));
        Assert.assertArrayEquals("a?b?c?".getBytes(StandardCharsets.US_ASCII), bytes(ContentUtil.encode(value)));
    }

    @Test
    public void encodeShouldAcceptAnyCharSequence() {
        StringBuilder value = new StringBuilder("To: é@x");
        Assert.assertArrayEquals("To: é@x".getBytes(StandardCharsets.UTF_8), bytes(ContentUtil.encode(value)));
    }

    @Test
    public void encodeShouldMatchCharsetEncodeOnEveryChar() {
        StringBuilder sb = new StringBuilder();
        for (char c = 0; c < Character.MAX_VALUE; c++) {
            sb.append(c);
        }
        String value = sb.toString();
        Assert.assertArrayEquals(bytes(ContentUtil.encode(StandardCharsets.UTF_8, value)),
            bytes(ContentUtil.encode(value)));
    }

    @Test
    public void toStringShouldReadAsAsciiWhenTheDecoderFails() {
        byte[] bytes = "a\u00e9".getBytes(StandardCharsets.ISO_8859_1);

        Assert.assertEquals("a\uFFFD", ContentUtil.toString(bytes, new FailingCharset()));
        Assert.assertEquals("\uFFFD", ContentUtil.toString(bytes, 1, 1, new FailingCharset()));
    }

    @Test
    public void toStringShouldReadAsAsciiWhenTheDecoderReportsMalformedBytesAtTheEnd() {
        Charset charset = new FailingCharset() {
            @Override
            public CharsetDecoder newDecoder() {
                return new CharsetDecoder(this, 1, 1) {
                    @Override
                    protected CoderResult decodeLoop(ByteBuffer in, CharBuffer out) {
                        in.position(in.limit());
                        return CoderResult.UNDERFLOW;
                    }

                    @Override
                    protected CoderResult implFlush(CharBuffer out) {
                        return CoderResult.malformedForLength(1);
                    }
                };
            }
        };

        Assert.assertEquals("a\uFFFD", ContentUtil.toString("a\u00e9".getBytes(StandardCharsets.ISO_8859_1), charset));
    }

    /** A charset whose decoder fails on every byte, as one coming from a charset provider can do. */
    public static class FailingCharset extends Charset {
        public FailingCharset() {
            super("x-failing", new String[0]);
        }

        @Override
        public boolean contains(Charset charset) {
            return false;
        }

        @Override
        public CharsetDecoder newDecoder() {
            return new CharsetDecoder(this, 1, 1) {
                @Override
                protected CoderResult decodeLoop(ByteBuffer in, CharBuffer out) {
                    throw new ArrayIndexOutOfBoundsException("expected by the test");
                }
            };
        }

        @Override
        public CharsetEncoder newEncoder() {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    public void utf8ShouldBeDecodedAsByItsDecoder() {
        java.util.Random random = new java.util.Random(5);
        int[] pieces = {'a', 0x80, 0xbf, 0xc0, 0xc3, 0xa9, 0xe0, 0xe2, 0x82, 0xac, 0xed, 0xa0, 0xf0, 0x9f, 0x98, 0xf4, 0x90, 0xff};
        for (int i = 0; i < 200000; i++) {
            byte[] bytes = new byte[random.nextInt(9)];
            for (int j = 0; j < bytes.length; j++) {
                bytes[j] = (byte) pieces[random.nextInt(pieces.length)];
            }
            Assert.assertEquals(
                java.nio.charset.StandardCharsets.UTF_8.decode(java.nio.ByteBuffer.wrap(bytes)).toString(),
                ContentUtil.decode(java.nio.charset.StandardCharsets.UTF_8, new ByteArrayBuffer(bytes, true)));
        }
    }
}
