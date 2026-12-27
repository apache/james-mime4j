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

import org.apache.james.mime4j.util.ByteArrayBuffer;
import java.util.Random;
import junit.framework.Assert;
import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

public class RawFieldParserTest {

    private RawFieldParser parser;

    @Before
    public void setUp() throws Exception {
        parser = new RawFieldParser();
    }

    @Test
    public void testBasicTokenParsing() throws Exception {
        String s = "   raw: \" some stuff \"";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        parser.skipWhiteSpace(raw, cursor);

        Assert.assertFalse(cursor.atEnd());
        Assert.assertEquals(3, cursor.getPos());

        StringBuilder strbuf1 = new StringBuilder();
        parser.copyContent(raw, cursor, RawFieldParser.INIT_BITSET(':'), strbuf1);

        Assert.assertFalse(cursor.atEnd());
        Assert.assertEquals(6, cursor.getPos());
        Assert.assertEquals("raw", strbuf1.toString());
        Assert.assertEquals(':', raw.byteAt(cursor.getPos()));
        cursor.updatePos(cursor.getPos() + 1);

        parser.skipWhiteSpace(raw, cursor);

        Assert.assertFalse(cursor.atEnd());
        Assert.assertEquals(8, cursor.getPos());

        StringBuilder strbuf2 = new StringBuilder();
        parser.copyQuotedContent(raw, cursor, strbuf2);

        Assert.assertTrue(cursor.atEnd());
        Assert.assertEquals(" some stuff ", strbuf2.toString());

        parser.copyQuotedContent(raw, cursor, strbuf2);
        Assert.assertTrue(cursor.atEnd());

        parser.skipWhiteSpace(raw, cursor);
        Assert.assertTrue(cursor.atEnd());
    }


    @Test
    public void testUtf8StringParsing() throws Exception {
        String s = "grå \"rød\"";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, 2 + s.length());

        StringBuilder strbuf1 = new StringBuilder();
        parser.copyContent(raw, cursor, RawFieldParser.INIT_BITSET(':'), strbuf1);
        Assert.assertFalse(cursor.atEnd());
        Assert.assertEquals("grå", strbuf1.toString());

        parser.skipWhiteSpace(raw, cursor);

        StringBuilder strbuf2 = new StringBuilder();
        parser.copyQuotedContent(raw, cursor, strbuf2);
        Assert.assertEquals("rød", strbuf2.toString());
    }

    @Test
    public void testTokenParsingWithQuotedPairs() throws Exception {
        String s = "raw: \"\\\"some\\stuff\\\\\"";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        parser.skipWhiteSpace(raw, cursor);

        Assert.assertFalse(cursor.atEnd());
        Assert.assertEquals(0, cursor.getPos());

        StringBuilder strbuf1 = new StringBuilder();
        parser.copyContent(raw, cursor, RawFieldParser.INIT_BITSET(':'), strbuf1);

        Assert.assertFalse(cursor.atEnd());
        Assert.assertEquals("raw", strbuf1.toString());
        Assert.assertEquals(':', raw.byteAt(cursor.getPos()));
        cursor.updatePos(cursor.getPos() + 1);

        parser.skipWhiteSpace(raw, cursor);

        Assert.assertFalse(cursor.atEnd());

        StringBuilder strbuf2 = new StringBuilder();
        parser.copyQuotedContent(raw, cursor, strbuf2);

        Assert.assertTrue(cursor.atEnd());
        Assert.assertEquals("\"some\\stuff\\", strbuf2.toString());
    }

    @Test
    public void testTokenParsingIncompleteQuote() throws Exception {
        String s = "\"stuff and more stuff  ";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        StringBuilder strbuf1 = new StringBuilder();
        parser.copyQuotedContent(raw, cursor, strbuf1);
        Assert.assertEquals("stuff and more stuff  ", strbuf1.toString());
    }

    @Test
    public void testSkipComments() throws Exception {
        String s = "(some (((maybe))human readable) stuff())";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        parser.skipComment(raw, cursor);
        Assert.assertTrue(cursor.atEnd());
    }

    @Test
    public void testSkipCommentsWithQuotedPairs() throws Exception {
        String s = "(some (((\\)maybe))human readable\\() stuff())";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        parser.skipComment(raw, cursor);
        Assert.assertTrue(cursor.atEnd());
    }

    @Test
    public void testTokenParsingTokensWithUnquotedBlanks() throws Exception {
        String s = "  stuff and   \tsome\tmore  stuff  ;";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        String result = parser.parseToken(raw, cursor, RawFieldParser.INIT_BITSET(';'));
        Assert.assertEquals("stuff and some more stuff", result);
    }

    @Test
    public void testTokenParsingTokensWithComments() throws Exception {
        String s = " (blah-blah)  stuff(blah-blah) and some mo(blah-blah)re  stuff (blah-blah) ;";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        String result = parser.parseToken(raw, cursor, RawFieldParser.INIT_BITSET(';'));
        // a comment separates two words, as white space does
        Assert.assertEquals("stuff and some mo re stuff", result);
    }

    @Test
    public void testTokenParsingMixedValuesAndQuotedValues() throws Exception {
        String s = "  stuff and    \" some more \"   \"stuff  ;";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        String result = parser.parseValue(raw, cursor, RawFieldParser.INIT_BITSET(';'));
        Assert.assertEquals("stuff and  some more  stuff  ;", result);
    }

    @Test
    public void testTokenParsingMixedValuesAndQuotedValues2() throws Exception {
        String s = "stuff\"more\"stuff;";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        String result = parser.parseValue(raw, cursor, RawFieldParser.INIT_BITSET(';'));
        Assert.assertEquals("stuffmorestuff", result);
    }

    @Test
    public void testTokenParsingQuotedValuesWithComments() throws Exception {
        String s = " (blah blah)  \"(stuff)(and)(some)(more)(stuff)\" (yada yada) ";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        String result = parser.parseValue(raw, cursor, RawFieldParser.INIT_BITSET(';'));
        Assert.assertEquals("(stuff)(and)(some)(more)(stuff)", result);
    }

    @Test
    public void testBasicParsing() throws Exception {
        String s = "raw: stuff;\r\n  more stuff";
        ByteSequence raw = ContentUtil.encode(s);

        RawField field = parser.parseField(raw);
        Assert.assertSame(raw, field.getRaw());
        Assert.assertEquals("raw", field.getName());
        Assert.assertEquals("stuff;  more stuff", field.getBody());
        Assert.assertEquals(s, field.toString());
    }

    @Test
    public void testParsingNoBlankAfterColon() throws Exception {
        String s = "raw:stuff";
        ByteSequence raw = ContentUtil.encode(s);

        RawField field = parser.parseField(raw);
        Assert.assertSame(raw, field.getRaw());
        Assert.assertEquals("raw", field.getName());
        Assert.assertEquals("stuff", field.getBody());
        Assert.assertEquals(s, field.toString());
    }

    @Test
    public void testParsingObsoleteSyntax() throws Exception {
        String s = "raw  \t  : stuff;\r\n  more stuff";
        ByteSequence raw = ContentUtil.encode(s);

        RawField field = parser.parseField(raw);
        Assert.assertSame(raw, field.getRaw());
        Assert.assertEquals("raw", field.getName());
        Assert.assertEquals("stuff;  more stuff", field.getBody());
        Assert.assertEquals(s, field.toString());
    }

    @Test
    public void testParsingInvalidSyntax1() throws Exception {
        String s = "raw    stuff;\r\n  more stuff";
        ByteSequence raw = ContentUtil.encode(s);

        try {
            parser.parseField(raw);
            org.junit.Assert.fail("MimeException should have been thrown");
        } catch (MimeException expected) {
        }
    }

    @Test
    public void testLongString() throws Exception {
        String body = "01234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890";
        String s = "raw: " + body;
        ByteSequence raw = ContentUtil.encode(s);

        RawField rawField = parser.parseField(raw);
        Assert.assertEquals("raw", rawField.getName());
        Assert.assertEquals(body, rawField.getBody());
    }

    @Test
    public void testParsingInvalidSyntax2() throws Exception {
        String s = "raw    \t \t";
        ByteSequence raw = ContentUtil.encode(s);

        try {
            parser.parseField(raw);
            org.junit.Assert.fail("MimeException should have been thrown");
        } catch (MimeException expected) {
        }
    }

    @Test
    public void testNameValueParseBasics() {
        String s = "test";
        ByteSequence buf = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        NameValuePair param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals(null, param.getValue());
        org.junit.Assert.assertEquals(s.length(), cursor.getPos());
        org.junit.Assert.assertTrue(cursor.atEnd());

        s = "test;";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals(null, param.getValue());
        org.junit.Assert.assertEquals(s.length(), cursor.getPos());
        org.junit.Assert.assertTrue(cursor.atEnd());

        s = "test=stuff";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals("stuff", param.getValue());
        org.junit.Assert.assertEquals(s.length(), cursor.getPos());
        org.junit.Assert.assertTrue(cursor.atEnd());

        s = "   test  =   stuff ";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals("stuff", param.getValue());
        org.junit.Assert.assertEquals(s.length(), cursor.getPos());
        org.junit.Assert.assertTrue(cursor.atEnd());

        s = "   test  =   stuff ;1234";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals("stuff", param.getValue());
        org.junit.Assert.assertEquals(s.length() - 4, cursor.getPos());
        org.junit.Assert.assertFalse(cursor.atEnd());

        s = "test  = \"stuff\"";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals("stuff", param.getValue());

        s = "test  = text(text of some kind)/stuff(stuff of some kind)";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals("text/stuff", param.getValue());

        s = "test  = \"  stuff\\\"\"";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals("  stuff\"", param.getValue());

        s = "test  = \"  stuff\\\\\\\"\"";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals("  stuff\\\"", param.getValue());

        s = "  test";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("test", param.getName());
        org.junit.Assert.assertEquals(null, param.getValue());

        s = "  ";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("", param.getName());
        org.junit.Assert.assertEquals(null, param.getValue());

        s = " = stuff ";
        buf = ContentUtil.encode(s);
        cursor = new ParserCursor(0, s.length());

        param = parser.parseParameter(buf, cursor);
        org.junit.Assert.assertEquals("", param.getName());
        org.junit.Assert.assertEquals("stuff", param.getValue());
    }

    @Test
    public void testNameValueListParseBasics() {
        ByteSequence buf = ContentUtil.encode(
                "test; test1 =  stuff   ; test2 =  \"stuff; stuff\"; test3=\"stuff");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        List<NameValuePair> params = parser.parseParameters(buf, cursor);

        org.junit.Assert.assertEquals("test", params.get(0).getName());
        org.junit.Assert.assertEquals(null, params.get(0).getValue());
        org.junit.Assert.assertEquals("test1", params.get(1).getName());
        org.junit.Assert.assertEquals("stuff", params.get(1).getValue());
        org.junit.Assert.assertEquals("test2", params.get(2).getName());
        org.junit.Assert.assertEquals("stuff; stuff", params.get(2).getValue());
        org.junit.Assert.assertEquals("test3", params.get(3).getName());
        org.junit.Assert.assertEquals("stuff", params.get(3).getValue());
        org.junit.Assert.assertEquals(buf.length(), cursor.getPos());
        org.junit.Assert.assertTrue(cursor.atEnd());
    }

    @Test
    public void testNameValueListParseEmpty() {
        ByteSequence buf = ContentUtil.encode("    ");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        List<NameValuePair> params = parser.parseParameters(buf, cursor);
        org.junit.Assert.assertEquals(0, params.size());
    }

    @Test
    public void testNameValueListParseEscaped() {
        ByteSequence buf = ContentUtil.encode(
                "test1 =  \"\\\"stuff\\\"\"; test2= \"\\\\\"; test3 = \"stuff; stuff\"");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        List<NameValuePair> params = parser.parseParameters(buf, cursor);
        org.junit.Assert.assertEquals(3, params.size());
        org.junit.Assert.assertEquals("test1", params.get(0).getName());
        org.junit.Assert.assertEquals("\"stuff\"", params.get(0).getValue());
        org.junit.Assert.assertEquals("test2", params.get(1).getName());
        org.junit.Assert.assertEquals("\\", params.get(1).getValue());
        org.junit.Assert.assertEquals("test3", params.get(2).getName());
        org.junit.Assert.assertEquals("stuff; stuff", params.get(2).getValue());
    }

    @Test
    public void testRawBodyParse() {
        ByteSequence buf = ContentUtil.encode(
                "  text/plain ; charset=ISO-8859-1; "
                        + "boundary=foo; param1=value1; param2=\"value2\"; param3=value3");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        RawBody body = parser.parseRawBody(buf, cursor);
        org.junit.Assert.assertNotNull(body);
        org.junit.Assert.assertEquals("text/plain", body.getValue());
        List<NameValuePair> params = body.getParams();
        org.junit.Assert.assertEquals(5, params.size());
        org.junit.Assert.assertEquals("charset", params.get(0).getName());
        org.junit.Assert.assertEquals("ISO-8859-1", params.get(0).getValue());
        org.junit.Assert.assertEquals("boundary", params.get(1).getName());
        org.junit.Assert.assertEquals("foo", params.get(1).getValue());
        org.junit.Assert.assertEquals("param1", params.get(2).getName());
        org.junit.Assert.assertEquals("value1", params.get(2).getValue());
        org.junit.Assert.assertEquals("param2", params.get(3).getName());
        org.junit.Assert.assertEquals("value2", params.get(3).getValue());
        org.junit.Assert.assertEquals("param3", params.get(4).getName());
        org.junit.Assert.assertEquals("value3", params.get(4).getValue());
    }

    @Test
    public void testRawBodyParseWithComments() {
        ByteSequence buf = ContentUtil.encode(
                "  text/(nothing special)plain ; charset=(latin)ISO-8859-1; "
                        + "boundary=foo(bar);");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        RawBody body = parser.parseRawBody(buf, cursor);
        org.junit.Assert.assertNotNull(body);
        org.junit.Assert.assertEquals("text/ plain", body.getValue());
        List<NameValuePair> params = body.getParams();
        org.junit.Assert.assertEquals(2, params.size());
        org.junit.Assert.assertEquals("charset", params.get(0).getName());
        org.junit.Assert.assertEquals("ISO-8859-1", params.get(0).getValue());
        org.junit.Assert.assertEquals("boundary", params.get(1).getName());
        org.junit.Assert.assertEquals("foo", params.get(1).getValue());
    }

    @Test
    public void testRawBodyParseEmptyParam() {
        ByteSequence buf = ContentUtil.encode(
                "multipart/alternative;; boundary=\"boundary\"");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        RawBody body = parser.parseRawBody(buf, cursor);
        org.junit.Assert.assertNotNull(body);
        org.junit.Assert.assertEquals("multipart/alternative", body.getValue());
        List<NameValuePair> params = body.getParams();
        org.junit.Assert.assertEquals(2, params.size());
        org.junit.Assert.assertEquals("", params.get(0).getName());
        org.junit.Assert.assertEquals(null, params.get(0).getValue());
        org.junit.Assert.assertEquals("boundary", params.get(1).getName());
        org.junit.Assert.assertEquals("boundary", params.get(1).getValue());
    }

    @Test
    public void testRawBodyParseFolded() {
        ByteSequence buf = ContentUtil.encode(
                "multipart/alternative; boundary=\"simple\r\n boundary\"");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        RawBody body = parser.parseRawBody(buf, cursor);
        org.junit.Assert.assertNotNull(body);
        org.junit.Assert.assertEquals("multipart/alternative", body.getValue());
        List<NameValuePair> params = body.getParams();
        org.junit.Assert.assertEquals(1, params.size());
        org.junit.Assert.assertEquals("boundary", params.get(0).getName());
        org.junit.Assert.assertEquals("simple boundary", params.get(0).getValue());
    }

    @Test
    public void testRegressionForContentDispositionParsingASCIIonly() {
        ByteSequence buf = ContentUtil.encode(
                "name=\"filedata\"; filename=\"Sanity a.doc\"");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        List<NameValuePair> params = parser.parseParameters(buf, cursor);

        org.junit.Assert.assertEquals(2, params.size());
        org.junit.Assert.assertEquals("name", params.get(0).getName());
        org.junit.Assert.assertEquals("filedata", params.get(0).getValue());
        org.junit.Assert.assertEquals("filename", params.get(1).getName());
        org.junit.Assert.assertEquals("Sanity a.doc", params.get(1).getValue());
   }

    @Test
    public void testRegressionForContentDispositionParsingUTF8() {
        ByteSequence buf = ContentUtil.encode("name=\"filedata\"; filename=\"Sanity ä.doc\"");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        List<NameValuePair> params = parser.parseParameters(buf, cursor);

        org.junit.Assert.assertEquals(2, params.size());
        org.junit.Assert.assertEquals("name", params.get(0).getName());
        org.junit.Assert.assertEquals("filedata", params.get(0).getValue());
        org.junit.Assert.assertEquals("filename", params.get(1).getName());
        org.junit.Assert.assertEquals("Sanity ä.doc", params.get(1).getValue());
   }

    private String parseValue(String text) {
        ByteSequence raw = ContentUtil.encode(text);
        return parser.parseValue(raw, new ParserCursor(0, raw.length()), null);
    }

    @Test
    public void backslashBeforeAFoldShouldApplyToTheFollowingWhitespace() throws Exception {
        String folded = parseValue("\"a\\\r\n b\"");

        Assert.assertEquals(-1, folded.indexOf('\r'));
        Assert.assertEquals(-1, folded.indexOf('\n'));
        Assert.assertEquals(parseValue("\"a\\ b\""), folded);
        Assert.assertEquals(parseValue("\"a\\\tb\""), parseValue("\"a\\\r\n\tb\""));
    }

    @Test
    public void aLineBreakThatIsNotAFoldShouldBeDeletedAsByUnfold() throws Exception {
        // MimeUtil#unfold, which the strict parsers read, deletes every CR and LF: the quoted pair
        // then applies to the character after the line break
        Assert.assertEquals(parseValue("\"a\\\\\"b\""), parseValue("\"a\\\r\\\"b\""));
        Assert.assertEquals(parseValue("\"a\\\\\"b\""), parseValue("\"a\\\n\n\\\"b\""));

        ByteSequence raw = ContentUtil.encode("attachment; filename=\"a\\\r\\\"; size=1.txt\"");
        RawBody body = parser.parseRawBody(raw, new ParserCursor(0, raw.length()));
        Assert.assertEquals("a\\", body.getParams().get(0).getValue());
    }

    @Test
    public void quotedPairInBoundaryShouldBeUnescaped() throws Exception {
        ByteSequence raw = ContentUtil.encode("multipart/mixed; boundary=\"a\\bc\"; name=\"a\\bc\"");
        RawBody body = parser.parseRawBody(raw, new ParserCursor(0, raw.length()));
        Assert.assertEquals("abc", body.getParams().get(0).getValue());
        Assert.assertEquals("a\\bc", body.getParams().get(1).getValue());

        FallbackBodyDescriptorBuilder builder = new FallbackBodyDescriptorBuilder();
        builder.addField(new RawField("Content-Type", "multipart/mixed; boundary=\"a\\bc\""));
        Assert.assertEquals("abc", builder.build().getBoundary());
    }

    @Test
    public void fieldNameShouldNotHoldComments() throws Exception {
        RawField renamed = parser.parseField(ContentUtil.encode("Subj(x)ect: hello"));
        Assert.assertEquals("Subj(x)ect", renamed.getName());
        Assert.assertEquals("hello", renamed.getBody());

        RawField opening = parser.parseField(ContentUtil.encode("(!!!: hello"));
        Assert.assertEquals("(!!!", opening.getName());
        Assert.assertEquals("hello", opening.getBody());

        RawField obsolete = parser.parseField(ContentUtil.encode("Subject \t: hello"));
        Assert.assertEquals("Subject", obsolete.getName());
        Assert.assertEquals("hello", obsolete.getBody());
    }

    @Test
    public void bareLineBreaksShouldBeDeletedLikeUnfoldDoes() {
        ByteSequence buf = ContentUtil.encode("multi\rpart/mi\nxed; boundary=\"a\\\rb\"; c\r=d\r\n e");
        ParserCursor cursor = new ParserCursor(0, buf.length());
        RawBody body = parser.parseRawBody(buf, cursor);
        org.junit.Assert.assertEquals("multipart/mixed", body.getValue());
        List<NameValuePair> params = body.getParams();
        org.junit.Assert.assertEquals("ab", params.get(0).getValue());
        org.junit.Assert.assertEquals("c", params.get(1).getName());
        org.junit.Assert.assertEquals("d e", params.get(1).getValue());
    }

    @Test
    public void quotedPairInCharsetShouldBeUnescaped() {
        ByteSequence buf = ContentUtil.encode("text/plain; charset=\"iso-8859\\-1\"; name=\"a\\bc\"");
        RawBody body = parser.parseRawBody(buf, new ParserCursor(0, buf.length()));
        org.junit.Assert.assertEquals("iso-8859-1", body.getParams().get(0).getValue());
        // other parameters keep the backslash before an ordinary character, as before
        org.junit.Assert.assertEquals("a\\bc", body.getParams().get(1).getValue());
    }
    // A plain BitSet may be changed by its caller between two calls: its masks must not be stale
    @Test
    public void copyContentShouldSeeADelimiterSetChangedBetweenCalls() throws Exception {
        BitSet delimiters = RawFieldParser.INIT_BITSET(':');
        ByteSequence raw = ContentUtil.encode("ab;cd:ef");

        StringBuilder dst = new StringBuilder();
        parser.copyContent(raw, new ParserCursor(0, raw.length()), delimiters, dst);
        Assert.assertEquals("ab;cd", dst.toString());

        delimiters.set(';');
        dst = new StringBuilder();
        parser.copyContent(raw, new ParserCursor(0, raw.length()), delimiters, dst);
        Assert.assertEquals("ab", dst.toString());

        delimiters.clear();
        dst = new StringBuilder();
        parser.copyContent(raw, new ParserCursor(0, raw.length()), delimiters, dst);
        Assert.assertEquals("ab;cd:ef", dst.toString());
    }

    @Test
    public void copyContentShouldHandleManyDelimiterSets() throws Exception {
        ByteSequence raw = ContentUtil.encode("abcdefghijklmnop");
        for (int round = 0; round < 3; round++) {
            for (char c = 'b'; c <= 'p'; c++) {
                StringBuilder dst = new StringBuilder();
                parser.copyContent(raw, new ParserCursor(0, raw.length()), RawFieldParser.INIT_BITSET(c), dst);
                Assert.assertEquals("abcdefghijklmnop".substring(0, c - 'a'), dst.toString());
            }
        }
    }

    @Test
    public void copyContentShouldCopyALongRunAtOnce() throws Exception {
        String word = "abcdefghijklmnopqrstuvwxyz0123456789.-_";
        ByteSequence raw = ContentUtil.encode(word + ":rest");
        StringBuilder dst = new StringBuilder("x");
        ParserCursor cursor = new ParserCursor(0, raw.length());
        parser.copyContent(raw, cursor, RawFieldParser.INIT_BITSET(':'), dst);
        Assert.assertEquals("x" + word, dst.toString());
        Assert.assertEquals(word.length(), cursor.getPos());
    }


    @Test
    public void delimitersShouldStopAtTheSameCharsAsTheirBitSet() throws Exception {
        String text = "a\u00e9b;c=d:e\u00ffz~f g";
        ByteSequence raw = ContentUtil.encode(StandardCharsets.UTF_8, text);
        int[][] sets = {{}, {';'}, {'=', ';'}, {':'}, {'~'}, {'z', 127}, {0xc3}, {0xbf, ';'}};
        for (int[] chars : sets) {
            BitSet plain = RawFieldParser.INIT_BITSET(chars);
            RawFieldParser.Delimiters delimiters = RawFieldParser.Delimiters.of(chars);
            Assert.assertEquals(plain, delimiters);
            for (int c = 0; c < 300; c++) {
                Assert.assertEquals(plain.get(c), delimiters.get(c));
            }
            for (int from = 0; from < raw.length(); from++) {
                StringBuilder expected = new StringBuilder();
                ParserCursor expectedCursor = new ParserCursor(from, raw.length());
                parser.copyContent(raw, expectedCursor, plain, expected);
                StringBuilder actual = new StringBuilder();
                ParserCursor actualCursor = new ParserCursor(from, raw.length());
                parser.copyContent(raw, actualCursor, delimiters, actual);
                Assert.assertEquals(expected.toString(), actual.toString());
                Assert.assertEquals(expectedCursor.getPos(), actualCursor.getPos());
            }
        }
    }

    @Test
    public void delimitersShouldNotChange() {
        RawFieldParser.Delimiters delimiters = RawFieldParser.Delimiters.of(':', ';');
        BitSet other = RawFieldParser.INIT_BITSET(',');
        List<Runnable> changes = Arrays.asList(
            () -> delimiters.set(','), () -> delimiters.set(',', true), () -> delimiters.set(1, 3),
            () -> delimiters.set(1, 3, true), () -> delimiters.clear(':'), () -> delimiters.clear(1, 100),
            delimiters::clear, () -> delimiters.flip(','), () -> delimiters.flip(1, 3),
            () -> delimiters.and(other), () -> delimiters.or(other), () -> delimiters.xor(other),
            () -> delimiters.andNot(other));
        for (Runnable change : changes) {
            try {
                change.run();
                Assert.fail("Delimiters changed");
            } catch (UnsupportedOperationException expected) {
                // expected
            }
        }
        Assert.assertEquals(RawFieldParser.INIT_BITSET(':', ';'), delimiters);

        BitSet copy = (BitSet) delimiters.clone();
        copy.set(',');
        Assert.assertTrue(copy.get(','));
        Assert.assertFalse(delimiters.get(','));
        Assert.assertSame(delimiters, RawFieldParser.Delimiters.of(delimiters));
    }

    @Test
    public void readMethodsShouldReturnWhatTheCopyMethodsAppend() {
        RawFieldParser rawParser = new RawFieldParser();
        BitSet delimiters = RawFieldParser.Delimiters.of(';', ',');
        String[] inputs = {"john", "example.com;x", "a\r\n b", "ab\r\ncd e", "caf\u00e9 x",
            "a-very-long-plain-ascii-run-of-text,x", "\"quoted\"", "\"=?UTF-8?Q?caf=C3=A9?=\"",
            "\"a\\\"b\"", "\"un\r\n terminated", "\"caf\u00e9\"", "\"\"", "\"x\\y\""};
        for (String input : inputs) {
            ByteSequence raw = ContentUtil.encode(StandardCharsets.UTF_8, input);
            for (int variant = 0; variant < 3; variant++) {
                ParserCursor readCursor = new ParserCursor(0, raw.length());
                ParserCursor copyCursor = new ParserCursor(0, raw.length());
                StringBuilder dst = new StringBuilder("prefix");
                String read;
                if (variant == 0) {
                    read = rawParser.readContent(raw, readCursor, delimiters);
                    rawParser.copyContent(raw, copyCursor, delimiters, dst);
                } else if (variant == 1) {
                    read = rawParser.readUnquotedContent(raw, readCursor, delimiters);
                    rawParser.copyUnquotedContent(raw, copyCursor, delimiters, dst);
                } else {
                    read = rawParser.readQuotedContent(raw, readCursor, true);
                    rawParser.copyQuotedContent(raw, copyCursor, dst, true);
                }
                Assert.assertEquals(input + " / " + variant, dst.toString(), "prefix" + read);
                Assert.assertEquals(input + " / " + variant, copyCursor.getPos(), readCursor.getPos());
            }
        }
    }

    @Test
    public void parseValueShouldJoinTheWordsOfAValue() {
        RawFieldParser rawParser = new RawFieldParser();
        String[][] cases = {
            {"john", "john"},
            {"  john  ;", "john"},
            {"john (comment) doe;", "john doe"},
            {"\"John Doe\" jr", "John Doe jr"},
            {"jo\r\nhn", "john"},
            {"a\r\n b", "a b"},
            {"\"\" x", "x"},
            {"=?UTF-8?Q?caf=C3=A9?= \"x\"", "=?UTF-8?Q?caf=C3=A9?= x"},
            {";", ""},
            {"", ""},
        };
        for (String[] c : cases) {
            ByteSequence raw = ContentUtil.encode(c[0]);
            Assert.assertEquals(c[0], c[1],
                rawParser.parseValue(raw, new ParserCursor(0, raw.length()), RawFieldParser.Delimiters.of(';')));
        }
    }

    @Test
    public void parseFieldShouldShareTheNamesOfCommonFieldsAndKeepTheirSpelling() throws Exception {
        RawField first = parser.parseField(ContentUtil.encode("Content-Type: text/plain"));
        RawField second = parser.parseField(ContentUtil.encode("Content-Type: text/html"));
        Assert.assertEquals("Content-Type", first.getName());
        Assert.assertSame(first.getName(), second.getName());
        Assert.assertEquals("content-type", first.getNameLowerCase());
        Assert.assertSame(first.getNameLowerCase(), second.getNameLowerCase());
        Assert.assertEquals("text/html", second.getBody());

        // obs-optional whitespace around the name
        RawField spaced = parser.parseField(ContentUtil.encode(" Subject \t: hello"));
        Assert.assertEquals("Subject", spaced.getName());
        Assert.assertEquals("subject", spaced.getNameLowerCase());

        // other spellings and other names keep their bytes
        String[][] cases = {
            {"content-type: x", "content-type", "content-type"},
            {"SUBJECT: x", "SUBJECT", "subject"},
            {"From-X: x", "From-X", "from-x"},
            {"Fro: x", "Fro", "fro"},
            {"X-Caf\u00e9: x", "X-Caf\u00e9", "x-caf\u00e9"},
            {"A-Very-Long-Field-Name-Longer-Than-Any-Known-One: x",
                "A-Very-Long-Field-Name-Longer-Than-Any-Known-One", "a-very-long-field-name-longer-than-any-known-one"},
        };
        for (String[] c : cases) {
            RawField field = parser.parseField(ContentUtil.encode(StandardCharsets.UTF_8, c[0]));
            Assert.assertEquals(c[0], c[1], field.getName());
            Assert.assertEquals(c[0], c[2], field.getNameLowerCase());
            Assert.assertEquals(c[0], "x", field.getBody());
        }
    }

    @Test
    public void skipAddressValueShouldStopWhereParseAddressValueDoes() {
        Random random = new Random(42);
        char[] alphabet = {'a', 'b', ' ', '\t', '\r', '\n', '"', '\\', '(', ')', ',', '<', ';', '\u00e9'};
        BitSet[] delimiters = {null, RawFieldParser.Delimiters.of(',', '<'), RawFieldParser.INIT_BITSET(';'),
            RawFieldParser.Delimiters.of(0xe9), RawFieldParser.Delimiters.of('\n'), RawFieldParser.Delimiters.of('"', '(')};
        for (int i = 0; i < 200000; i++) {
            StringBuilder text = new StringBuilder();
            for (int length = random.nextInt(14); length > 0; length--) {
                text.append(alphabet[random.nextInt(alphabet.length)]);
            }
            byte[] bytes = text.toString().getBytes(StandardCharsets.ISO_8859_1);
            ByteSequence raw = new ByteArrayBuffer(bytes, true);
            for (BitSet stop : delimiters) {
                ParserCursor parsed = new ParserCursor(0, bytes.length);
                ParserCursor skipped = new ParserCursor(0, bytes.length);
                parser.parseAddressValue(raw, parsed, stop);
                parser.skipAddressValue(raw, skipped, stop);
                Assert.assertEquals(text + " up to " + stop, parsed.getPos(), skipped.getPos());
            }
        }
    }
}
