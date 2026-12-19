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

import org.apache.james.mime4j.util.ContentUtilTest;
import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

public class DecoderUtilTest {

    @Test
    public void testDecodeB() throws UnsupportedEncodingException {
        String s = DecoderUtil.decodeB("VGhpcyBpcyB0aGUgcGxhaW4gd"
                + "GV4dCBtZXNzYWdlIQ==", "ISO8859-1", DecodeMonitor.STRICT);
        Assert.assertEquals("This is the plain text message!", s);
    }

    @Test
    public void testDoubleLineBEncoding() {
        String s = DecoderUtil.decodeEncodedWords("=?utf-8?B?W1NQQU1dIFJlOiBbbWNsb3VkLWJhcmlzdGFdIO2BtOudvOyasOuTnOuwlOumrOyKpO2DgCA37LCoIO2WieyCrC3rsJztkQ==?=\n" +
            "=?utf-8?B?nOyekOujjCDtj6zrqacg6rO17Jyg?= ", DecodeMonitor.STRICT);
        Assert.assertEquals("[SPAM] Re: [mcloud-barista] 클라우드바리스타 7차 행사-발표자료 포멧 공유 ", s);
    }

    @Test
    public void testDecodeQ() throws UnsupportedEncodingException {
        String s = DecoderUtil.decodeQ("=e1_=e2=09=E3_=E4_", "ISO8859-1", DecodeMonitor.STRICT);
        Assert.assertEquals("\u00e1 \u00e2\t\u00e3 \u00e4 ", s);
    }

    @Test
    public void testNonEncodedWordsAreIgnored() {
        Assert.assertEquals("", DecoderUtil.decodeEncodedWords(""));
        Assert.assertEquals("Yada yada", DecoderUtil.decodeEncodedWords("Yada yada"));
    }

    @Test
    public void testDecodeSomeEncodedWords() {
        Assert.assertEquals("  \u00e1\u00e2\u00e3\t\u00e4",
                DecoderUtil.decodeEncodedWords("=?iso-8859-1?Q?_=20=e1=e2=E3=09=E4?="));
        Assert.assertEquals("Word 1 '  \u00e2\u00e3\t\u00e4'. Word 2 '  \u00e2\u00e3\t\u00e4'",
                DecoderUtil.decodeEncodedWords("Word 1 '=?iso-8859-1?Q?_=20=e2=E3=09=E4?="
                        + "'. Word 2 '=?iso-8859-1?q?_=20=e2=E3=09=E4?='"));
        Assert.assertEquals("=?iso-8859-YADA?Q?_=20=t1=e2=E3=09=E4?=",
                DecoderUtil.decodeEncodedWords("=?iso-8859-YADA?Q?_=20=t1=e2=E3=09=E4?="));
        Assert.assertEquals("A short text",
                DecoderUtil.decodeEncodedWords("=?US-ASCII?B?QSBzaG9ydCB0ZXh0?="));
        Assert.assertEquals("A short text again!",
                DecoderUtil.decodeEncodedWords("=?US-ASCII?b?QSBzaG9ydCB0ZXh0IGFnYWluIQ==?="));
    }

    @Test
    public void testDecodeJapaneseEncodedWords() {
        String enc = "=?ISO-2022-JP?B?GyRCTCQbKEobJEI+NRsoShskQkJ6GyhKGyRCOS0bKEo=?= "
                + "=?ISO-2022-JP?B?GyRCOXAbKEobJEIiKBsoShskQiU1GyhKGyRCJSQbKEo=?= "
                + "=?ISO-2022-JP?B?GyRCJUkbKEobJEIlUxsoShskQiU4GyhKGyRCJU0bKEo=?= "
                + "=?ISO-2022-JP?B?GyRCJTkbKEobJEIkThsoShskQjdoGyhKGyRCRGobKEo=?= "
                + "=?ISO-2022-JP?B?GyRCSEcbKEobJEIkRxsoShskQiQ5GyhKGyRCISobKEo=?=";

        String dec = DecoderUtil.decodeEncodedWords(enc);
        Assert.assertEquals("\u672A\u627F\u8AFE\u5E83\u544A\u203B\u30B5\u30A4\u30C9\u30D3"
                + "\u30B8\u30CD\u30B9\u306E\u6C7A\u5B9A\u7248\u3067\u3059\uFF01", dec);
    }

    @Test
    public void testDecodeJapaneseEncodedWordsWithFallback() {
        String enc = "=?random?B?GyRCTCQbKEobJEI+NRsoShskQkJ6GyhKGyRCOS0bKEo=?= "
                + "=?garbage?B?GyRCOXAbKEobJEIiKBsoShskQiU1GyhKGyRCJSQbKEo=?= "
                + "=?charset?B?GyRCJUkbKEobJEIlUxsoShskQiU4GyhKGyRCJU0bKEo=?= "
                + "=?name?B?GyRCJTkbKEobJEIkThsoShskQjdoGyhKGyRCRGobKEo=?= "
                + "=?trash?B?GyRCSEcbKEobJEIkRxsoShskQiQ5GyhKGyRCISobKEo=?=";

        String dec = DecoderUtil.decodeEncodedWords(enc, Charset.forName("ISO-2022-JP"));
        Assert.assertEquals("\u672A\u627F\u8AFE\u5E83\u544A\u203B\u30B5\u30A4\u30C9\u30D3"
                + "\u30B8\u30CD\u30B9\u306E\u6C7A\u5B9A\u7248\u3067\u3059\uFF01", dec);
    }

    @Test
    public void testInvalidEncodedWordsAreIgnored() {
        Assert.assertEquals("=?iso8859-1?Q?=", DecoderUtil.decodeEncodedWords("=?iso8859-1?Q?="));
        Assert.assertEquals("=?iso8859-1?b?=", DecoderUtil.decodeEncodedWords("=?iso8859-1?b?="));
        Assert.assertEquals("=?ISO-8859-1?Q?", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?"));
        Assert.assertEquals("=?ISO-8859-1?R?abc?=", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?R?abc?="));
        Assert.assertEquals("test =?ISO-8859-1?R?abc?=", DecoderUtil.decodeEncodedWords("test =?ISO-8859-1?R?abc?="));
    }

    @Test
    public void testEmptyEncodedTextIsIgnored() {
        // encoded-text requires at least one character according to rfc 2047
        // meanwhile in real life there's emails in real world that contain 0
        // characters in encoded-text part. Probably makes sense to decode them anyway
        Assert.assertEquals("", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q??="));
        Assert.assertEquals("", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?B??="));
    }

    // see MIME4J-104
    @Test
    public void testWhiteSpaceBetweenEncodedWordsGetsRemoved() {
        Assert.assertEquals("a", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a?="));
        Assert.assertEquals("a b", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a?= b"));
        Assert.assertEquals("ab", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a?= =?ISO-8859-1?Q?b?="));
        Assert.assertEquals("ab", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a?=  =?ISO-8859-1?Q?b?="));
        Assert.assertEquals("ab", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a?=\r\n  =?ISO-8859-1?Q?b?="));
        Assert.assertEquals("a b", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a_b?="));
        Assert.assertEquals("a b", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a?= =?ISO-8859-2?Q?_b?="));
    }

    // see MIME4J-138
    @Test
    public void testEncodedTextMayStartWithAnEqualsSign() {
        Assert.assertEquals(" foo", DecoderUtil.decodeEncodedWords("=?utf-8?Q?=20foo?="));
        Assert.assertEquals("Re: How to place a view at the bottom with a 100% width",
                DecoderUtil.decodeEncodedWords("=?utf-8?Q?Re:=20How=20to=20place=20a=20view=20at=20the=20bottom?= "
                        + "=?utf-8?Q?=20with=20a=20100%=20width?="));
        Assert.assertEquals("Test \u00fc and more",
                DecoderUtil.decodeEncodedWords("Test =?ISO-8859-1?Q?=FC_?= =?ISO-8859-1?Q?and_more?="));
    }

    // see MIME4J-142
    @Test
    public void testEncodedTextMayContainDollarSign() {
        Assert.assertEquals("variable ${target.nl}", DecoderUtil.decodeEncodedWords("=?utf-8?Q?variable=20${target.nl}?="));
    }

    // see MIME4J-209
    @Test
    public void testEncodedTextMayContainQuestionMark() {
        Assert.assertEquals("?", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q???="));
    }

    @Test
    public void testNonWhiteSpaceBetweenEncodedWordsIsRetained() {
        Assert.assertEquals("a b c", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a?= b =?ISO-8859-1?Q?c?="));
        Assert.assertEquals("a\rb\nc", DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?a?=\rb\n=?ISO-8859-1?Q?c?="));
    }

    @Test
    public void testTextBeforeAndAfterEncodedWordIsRetained() {
        Assert.assertEquals(" a b c ", DecoderUtil.decodeEncodedWords(" =?ISO-8859-1?Q?a?= b =?ISO-8859-1?Q?c?= "));
        Assert.assertEquals("! a b c !", DecoderUtil.decodeEncodedWords("! =?ISO-8859-1?Q?a?= b =?ISO-8859-1?Q?c?= !"));
    }

    @Test
    public void testFunnyInputDoesNotRaiseOutOfMemoryError() {
        // Bug detected on June 7, 2005. Decoding the following string caused OutOfMemoryError.
        Assert.assertEquals("=3?!!\\=?\"!g6P\"!Xp:\"!", DecoderUtil.decodeEncodedWords("=3?!!\\=?\"!g6P\"!Xp:\"!"));
    }

    @Test
    public void eachRunOfWordsShouldBeDecodedWithItsOwnCharset() {
        HashMap<Charset, Charset> overrides = new HashMap<Charset, Charset>();
        overrides.put(Charset.forName("ISO-8859-1"), Charset.forName("WINDOWS-1252"));
        String input = "=?utf-8?Q?=C3=A9?= =?UTF-8?Q?=C3=A9?= =?ISO-8859-1?Q?=92?= =?iso-8859-1?B?6Q==?="
            + " =?unknown?Q?=E9?= =?unknown?Q?=E9?= =?=?Q?x?= =?utf-8?Q?=C3=A9?= x =?utf-8?Q?=E9?=";

        Assert.assertEquals("éé’éééxé x \uFFFD",
            DecoderUtil.decodeEncodedWords(input, DecodeMonitor.SILENT, StandardCharsets.ISO_8859_1, overrides));
        Assert.assertEquals("éé’é=?unknown?Q?=E9?==?unknown?Q?=E9?==?=?Q?x?=é x \uFFFD",
            DecoderUtil.decodeEncodedWords(input, DecodeMonitor.SILENT, null, overrides));
    }

    @Test
    public void aWordWithAnEmptyCharsetShouldNotBeDecodedWithTheCharsetOfTheNextWord() {
        Assert.assertEquals("\u00e9\u00e9", DecoderUtil.decodeEncodedWords("=??Q?=E9?= =?utf-8?Q?=C3=A9?=",
            DecodeMonitor.SILENT, StandardCharsets.ISO_8859_1, new HashMap<Charset, Charset>()));
    }

    @Test
    public void testAllowsForOverriddingCharsets() {
        HashMap<Charset, Charset> overrides = new HashMap<Charset, Charset>();
        overrides.put(Charset.forName("ISO-8859-1"), Charset.forName("WINDOWS-1252"));
        String decoded = DecoderUtil.decodeEncodedWords("=?ISO-8859-1?Q?You=92re_a_winner?=", DecodeMonitor.SILENT, null, overrides);
        Assert.assertEquals("You’re a winner", decoded);
    }

    @Test(expected = IllegalArgumentException.class)
    public void strictMonitorShouldReportUnexpectedEndOfBase64AsIllegalArgument() {
        DecoderUtil.decodeEncodedWords("=?utf-8?B?QQ?=", DecodeMonitor.STRICT);
    }

    @Test(expected = IllegalArgumentException.class)
    public void strictMonitorShouldReportUnexpectedPaddingAsIllegalArgument() {
        DecoderUtil.decodeEncodedWords("=?utf-8?B?QUJD=QUJD?=", DecodeMonitor.STRICT);
    }

    @Test(expected = IllegalArgumentException.class)
    public void strictMonitorShouldReportUnexpectedBase64ByteAsIllegalArgument() {
        DecoderUtil.decodeEncodedWords("=?utf-8?B?Q*Q=?=", DecodeMonitor.STRICT);
    }

    @Test(expected = IllegalArgumentException.class)
    public void strictMonitorShouldReportNonStandardSoftLineBreakAsIllegalArgument() {
        DecoderUtil.decodeEncodedWords("=?utf-8?Q?a=\tb?=", DecodeMonitor.STRICT);
    }

    @Test(timeout = 2000)
    public void decodeEncodedWordsShouldBeLinearOnUnterminatedEncodedWords() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200000; i++) {
            sb.append("=?x");
        }
        String value = sb.toString();
        Assert.assertEquals(value, DecoderUtil.decodeEncodedWords(value, DecodeMonitor.SILENT));
    }

    @Test
    public void anUnterminatedEncodedWordShouldKeepTheWordsDecodedBeforeIt() {
        Assert.assertEquals("ab =?x?q?c =?y",
            DecoderUtil.decodeEncodedWords("=?utf-8?q?a?= =?utf-8?q?b?= =?x?q?c =?y", DecodeMonitor.SILENT));
    }

    @Test
    public void decodeEncodedWordsWithFallbackShouldBehaveLikeSilentMonitorOnUndecodableWords() {
        Charset fallback = Charset.forName("ISO-8859-1");
        String[] inputs = {
            "=?UTF-8?B?QQ?=",
            "=?ISO-8859-1?R?abc?=",
            "=?ISO-8859-1?Q?=ZZ?=",
            "=?ISO-8859-1?B?@@@@?=",
            "test =?ISO-8859-1?R?abc?="
        };
        for (String input : inputs) {
            Assert.assertEquals(input,
                DecoderUtil.decodeEncodedWords(input, DecodeMonitor.SILENT, fallback),
                DecoderUtil.decodeEncodedWords(input, fallback));
        }
    }

    @Test
    public void decodeEncodedWordsShouldTreatNullMonitorAsSilent() {
        String input = "=?FOO-BAR?Q?abc?=";
        Assert.assertEquals(
            DecoderUtil.decodeEncodedWords(input, DecodeMonitor.SILENT, null),
            DecoderUtil.decodeEncodedWords(input, (DecodeMonitor) null, null));
    }

    // The fast path of well-formed words must decode the bytes the stream decoders decode
    @Test
    public void decodeByteAryQShouldMatchTheStreamDecoder() throws IOException {
        Random random = new Random(42);
        String alphabet = "=_?aZ09fFgG \t\r\n!~\u007f\u00e9";
        for (int round = 0; round < 20000; round++) {
            String text = randomText(random, alphabet + "=4e=C3=a9");
            byte[] expected = drain(new QuotedPrintableInputStream(
                new ByteArrayInputStream(text.replace("_", "=20").getBytes(StandardCharsets.US_ASCII)), DecodeMonitor.SILENT));
            Assert.assertArrayEquals(text, expected, DecoderUtil.decodeByteAryQ(text, DecodeMonitor.SILENT));
        }
    }

    @Test
    public void decodeByteAryBShouldMatchTheStreamDecoder() throws IOException {
        Random random = new Random(42);
        String alphabet = "ABCXYZabxyz0189+/==== \r\n-_.\u00e9";
        for (int round = 0; round < 20000; round++) {
            String text = randomText(random, alphabet);
            byte[] expected = drain(new Base64InputStream(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.US_ASCII)), DecodeMonitor.SILENT));
            Assert.assertArrayEquals(text, expected, DecoderUtil.decodeByteAryB(text, DecodeMonitor.SILENT));
        }
    }

    @Test
    public void decodeEncodedWordsShouldDecodeWellFormedPaddedBase64() {
        Assert.assertEquals("a", DecoderUtil.decodeEncodedWords("=?us-ascii?B?YQ==?=", DecodeMonitor.STRICT));
        Assert.assertEquals("ab", DecoderUtil.decodeEncodedWords("=?us-ascii?B?YWI=?=", DecodeMonitor.STRICT));
        Assert.assertEquals("abc", DecoderUtil.decodeEncodedWords("=?us-ascii?B?YWJj?=", DecodeMonitor.STRICT));
    }

    @Test
    public void decodeEncodedWordsShouldStillWarnOnMalformedQ() {
        Assert.assertThrows(IllegalArgumentException.class,
            () -> DecoderUtil.decodeEncodedWords("=?us-ascii?Q?a\rb?=", DecodeMonitor.STRICT));
        Assert.assertThrows(IllegalArgumentException.class,
            () -> DecoderUtil.decodeEncodedWords("=?us-ascii?B?YWJ?=", DecodeMonitor.STRICT));
    }

    // The bytes of the words decoded before a word left encoded were written after it
    @Test
    public void aWordLeftEncodedShouldComeAfterTheWordsDecodedBeforeIt() {
        // fails the base64 decoder, then leaves the word encoded
        DecodeMonitor monitor = new DecodeMonitor() {
            @Override
            public boolean warn(String error, String dropDesc) {
                return error.startsWith("Unexpected");
            }

            @Override
            public boolean isListening() {
                return true;
            }
        };
        Assert.assertEquals("A=?utf-8?B?Q===?=",
            DecoderUtil.decodeEncodedWords("=?utf-8?B?QQ==?= =?utf-8?B?Q===?=", monitor));
        Assert.assertEquals("AB=?utf-8?B?Q===?=C",
            DecoderUtil.decodeEncodedWords("=?utf-8?B?QQ==?= =?utf-8?B?Qg==?= =?utf-8?B?Q===?= =?utf-8?B?Qw==?=", monitor));
    }

    private static String randomText(Random random, String alphabet) {
        int length = random.nextInt(13);
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private static byte[] drain(InputStream is) throws IOException {
        try (InputStream in = is) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[64];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    @Test
    public void malformedWordsAfterWellFormedOnesShouldNotAlterTheirBytes() {
        // a malformed word fails the fast decoder after it wrote part of its bytes: those of the
        // well-formed word before it, of the same charset, must stay as they were
        Assert.assertEquals("ab", DecoderUtil.decodeEncodedWords("=?us-ascii?q?a?= =?us-ascii?q?b=4?=", DecodeMonitor.SILENT)
                .substring(0, 2));
        Assert.assertEquals("\u00e9\u00e9", DecoderUtil.decodeEncodedWords("=?utf-8?b?w6k=?= =?utf-8?b?w6k=?=", DecodeMonitor.SILENT));
        Assert.assertEquals("\u00e9\u00e9", DecoderUtil.decodeEncodedWords("=?utf-8?b?w6nD?= =?utf-8?b?qQ==?=", DecodeMonitor.SILENT));
    }

    @Test
    public void aValueWithNoCompleteWordShouldBeReturnedAsItIs() {
        String body = "=?x=?y?z subject";
        Assert.assertSame(body, DecoderUtil.decodeEncodedWords(body, DecodeMonitor.SILENT));
    }

    @Test
    public void decodeEncodedWordsShouldGiveTheSameTextWhateverPiecesItIsMadeOf() {
        String[][] cases = {
            {"=?UTF-8?Q?caf=C3=A9?=", "caf\u00e9"},
            {"=?UTF-8?Q?caf=C3=A9?= =?UTF-8?Q?_cr=C3=A8me?=", "caf\u00e9 cr\u00e8me"},
            {"=?UTF-8?B?w4lsb2RpZQ==?=", "\u00c9lodie"},
            {"=?UTF-8?Q??=", ""},
            {"Re: =?UTF-8?Q?caf=C3=A9?=", "Re: caf\u00e9"},
            {"=?UTF-8?Q?caf=C3=A9?= end", "caf\u00e9 end"},
            {"=?UTF-8?Q?a?= =?ISO-8859-1?Q?=E9?=", "a\u00e9"},
            {"=?UTF-8?Q?a?= =?UTF-8?B?w6k=?=", "a\u00e9"},
            {"=?UNKNOWN-CHARSET?Q?a?=", "=?UNKNOWN-CHARSET?Q?a?="},
            {"=?UTF-8?Q?a?= =?UNKNOWN-CHARSET?Q?b?=", "a=?UNKNOWN-CHARSET?Q?b?="},
            {"=?UTF-8?Q?a?= =?unclosed", "a =?unclosed"},
        };
        for (String[] c : cases) {
            Assert.assertEquals(c[0], c[1], DecoderUtil.decodeEncodedWords(c[0], DecodeMonitor.SILENT));
        }
    }

    @Test
    public void anEmptyWordShouldNotChangeTheCharsetOfTheWordsAroundIt() {
        Assert.assertEquals("\u00e9", DecoderUtil.decodeEncodedWords("=?UTF-8?Q?=C3?= =?UTF-8?Q??= =?UTF-8?Q?=A9?="));
        Assert.assertEquals("\u00e9\u00e9", DecoderUtil.decodeEncodedWords("=?UTF-8?Q?=C3=A9?= =?ISO-8859-1?Q??= =?ISO-8859-1?Q?=E9?="));
        Assert.assertEquals("\u00e9\u00e9", DecoderUtil.decodeEncodedWords("=?UTF-8?Q?=C3=A9?= =?x-unknown?Q??= =?UTF-8?Q?=C3=A9?="));
    }

    @Test
    public void theCharsetOfAnEmptyWordShouldNotBeLookedUp() {
        AtomicInteger lookups = new AtomicInteger();
        Map<Charset, Charset> overrides = new HashMap<Charset, Charset>() {
            @Override
            public Charset get(Object key) {
                lookups.incrementAndGet();
                return super.get(key);
            }
        };

        DecoderUtil.decodeEncodedWords("=?UTF-8?Q??= =?ISO-8859-1?Q??= =?UTF-8?Q??=", DecodeMonitor.SILENT, null, overrides);

        Assert.assertEquals(0, lookups.get());
    }

    @Test
    public void decodeEncodedWordsShouldReadAsAsciiWhenTheDecoderFails() {
        Assert.assertEquals("before a\uFFFD after",
            DecoderUtil.decodeEncodedWords("before =?x-failing?Q?a=E9?= after", new ContentUtilTest.FailingCharset()));
    }
}
