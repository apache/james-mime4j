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

package org.apache.james.mime4j.field;

import org.apache.james.mime4j.dom.field.ContentDispositionField;
import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.dom.field.ContentTypeField;
import org.apache.james.mime4j.stream.RawField;
import org.apache.james.mime4j.stream.RawFieldParser;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Assert;
import org.junit.Test;

public class LenientContentTypeFieldTest {

    static ContentTypeField parse(final String s) throws MimeException {
        ByteSequence raw = ContentUtil.encode(s);
        RawField rawField = RawFieldParser.DEFAULT.parseField(raw);
        return ContentTypeFieldLenientImpl.PARSER.parse(rawField, null);
    }

    @Test
    public void testMimeTypeWithSemiColonNoParams() throws Exception {
        ContentTypeField f = parse("Content-Type: text/html;");
        Assert.assertEquals("text/html", f.getMimeType());
    }

    @Test
    public void testMimeTypeWithMultipleSemiColon() throws Exception {
        ContentTypeField f = parse("Content-Type: text/html;;;");
        Assert.assertEquals("text/html", f.getMimeType());
        Assert.assertEquals(1, f.getParameters().size());
    }

    @Test
    public void testMimeTypeWithNonameParam() throws Exception {
        ContentTypeField f = parse("Content-Type: text/html;=stuff");
        Assert.assertEquals("text/html", f.getMimeType());
        Assert.assertEquals(1, f.getParameters().size());
        Assert.assertEquals("stuff", f.getParameter(""));
    }

    @Test
    public void testGetMimeType() throws Exception {
        ContentTypeField f = parse("Content-Type: text/PLAIN");
        Assert.assertEquals("text/plain", f.getMimeType());

        f = parse("content-type:   TeXt / html   ");
        Assert.assertEquals("text/html", f.getMimeType());

        f = parse("CONTENT-TYPE:   x-app/yada ;"
                + "  param = yada");
        Assert.assertEquals("x-app/yada", f.getMimeType());

        f = parse("CONTENT-TYPE:   yada");
        Assert.assertEquals(null, f.getMimeType());
    }

    @Test
    public void testGetParameter() throws Exception {
        ContentTypeField f = parse("CONTENT-TYPE:   text / html ;"
                + "  boundary=yada yada");
        Assert.assertEquals("yada yada", f.getParameter("boundary"));

        f = parse("Content-Type: x-app/yada;"
                + "  boUNdarY= \"ya:\\\"*da\"; "
                + "\tcharset\t =  us-ascii");
        Assert.assertEquals("ya:\"*da", f.getParameter("boundary"));
        Assert.assertEquals("us-ascii", f.getParameter("charset"));

        f = parse("Content-Type: x-app/yada;  "
                + "boUNdarY= \"ya \\\"\\\"\tda \\\"\"; "
                + "\tcharset\t =  \"\\\"hepp\\\"  =us\t-ascii\"");
        Assert.assertEquals("ya \"\"\tda \"", f.getParameter("boundary"));
        Assert.assertEquals("\"hepp\"  =us\t-ascii", f.getParameter("charset"));
    }

    @Test
    public void quotedBoundaryShouldNotBeDecodedAsEncodedWord() throws Exception {
        ContentTypeField f = parse("Content-Type: multipart/mixed; boundary=\"=?utf-8?q?x?=\"; name=\"=?utf-8?q?y?=\"");
        Assert.assertEquals("=?utf-8?q?x?=", f.getBoundary());
        Assert.assertEquals("y", f.getParameter("name"));
    }

    @Test
    public void strictAndLenientShouldAgreeOnATrailingControlCharacter() throws Exception {
        String raw = "Content-Type: message/rfc822\u0005";
        ContentTypeField lenient = parse(raw);
        ContentTypeField strict = (ContentTypeField) DefaultFieldParser.parse(raw);

        Assert.assertEquals(strict.getMimeType(), lenient.getMimeType());
        Assert.assertEquals("message/rfc822", parse("Content-Type:  message/rfc822 ").getMimeType());
    }

    @Test
    public void quotedPairInBoundaryShouldBeUnescapedLikeTheStrictParser() throws Exception {
        String raw = "Content-Type: multipart/mixed; boundary=\"a\\bc\"; name=\"a\\bc\"";
        ContentTypeField lenient = parse(raw);
        ContentTypeField strict = (ContentTypeField) DefaultFieldParser.parse(raw);

        Assert.assertEquals("abc", strict.getBoundary());
        Assert.assertEquals("abc", lenient.getBoundary());
        // other parameters keep the backslash before an ordinary character, as before
        Assert.assertEquals("a\\bc", lenient.getParameter("name"));
    }

    @Test
    public void quotedPairInCharsetShouldBeUnescapedLikeTheStrictParser() throws Exception {
        String raw = "Content-Type: text/plain; charset=\"iso-8859\\-1\"";
        ContentTypeField lenient = parse(raw);
        ContentTypeField strict = (ContentTypeField) DefaultFieldParser.parse(raw);

        Assert.assertEquals("iso-8859-1", strict.getCharset());
        Assert.assertEquals("iso-8859-1", lenient.getCharset());
    }

    @Test
    public void aRepeatedParameterKeepsItsFirstValue() throws Exception {
        ContentTypeField f = parse("Content-Type: multipart/mixed; boundary=\"A\"; BOUNDARY=\"B\"; "
                + "name=\"a.pdf\"; name=\"a.js\"; charset=us-ascii; charset=utf-8");
        Assert.assertEquals("A", f.getBoundary());
        Assert.assertEquals("a.pdf", f.getParameter("name"));
        Assert.assertEquals("us-ascii", f.getCharset());
    }

    @Test
    public void typeShouldBeReadAsTheStrictParserReadsIt() throws Exception {
        for (String value : new String[] {
                "multi(x)part/mixed; boundary=abc", "text/ht(x)ml", "text/html charset=utf-8", "image/png/x", "te xt/html", "\"text\"/html",
                "(a)multipart(b)/(c)mixed(d); boundary=abc", "application/vnd.a+xml"}) {
            ContentTypeField lenient = (ContentTypeField) LenientFieldParser.parse("Content-Type: " + value);
            ContentTypeField strict = (ContentTypeField) DefaultFieldParser.parse("Content-Type: " + value);
            Assert.assertEquals(value, strict.getMimeType(), lenient.getMimeType());
            Assert.assertEquals(value, strict.isMultipart(), lenient.isMultipart());
        }
    }

    @Test
    public void commentShouldNotJoinTheWordsOfADispositionType() throws Exception {
        ContentDispositionField field = (ContentDispositionField) LenientFieldParser.parse("Content-Disposition: attach(x)ment");
        Assert.assertFalse(field.isAttachment());
    }
}
