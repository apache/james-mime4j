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

import java.nio.charset.StandardCharsets;

import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.codec.DecodeMonitor;
import org.apache.james.mime4j.dom.field.AddressListField;
import org.apache.james.mime4j.dom.field.ParsedField;
import org.apache.james.mime4j.dom.field.UnstructuredField;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Assert;
import org.junit.Test;

/** A field parsed from a String is one field once written, whatever the text. */
public class FieldOfTextTest {

    private interface Parser {
        ParsedField parse(String text) throws MimeException;
    }

    private static final Parser[] PARSERS = {DefaultFieldParser::parse, LenientFieldParser::parse};

    private static String written(ParsedField field) {
        return new String(field.getSafeRaw().toByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    public void lineBreaksShouldBeDeleted() throws Exception {
        for (Parser parser : PARSERS) {
            Assert.assertEquals("Subject: aX-Other: b", written(parser.parse("Subject: a\r\nX-Other: b")));
            Assert.assertEquals("Subject: aX-Other: b", written(parser.parse("Subject: a\nX-Other: b")));
            Assert.assertEquals("Subject: aX-Other: b", written(parser.parse("Subject: a\rX-Other: b")));
            Assert.assertEquals("Subject: abody", written(parser.parse("Subject: a\r\n\r\nbody")));
            Assert.assertEquals("Subject: a", written(parser.parse("Subject: a\r\n")));
        }
    }

    @Test
    public void longFieldShouldBeFolded() throws Exception {
        StringBuilder text = new StringBuilder("To: a0@example.com");
        for (int i = 1; i < 10; i++) {
            text.append(", a").append(i).append("@example.com");
        }
        for (Parser parser : PARSERS) {
            ParsedField field = parser.parse(text.toString());
            for (String line : written(field).split("\r\n")) {
                Assert.assertTrue(line, line.length() <= 78);
            }
            Assert.assertEquals(10, ((AddressListField) field).getAddressList().size());
            Assert.assertEquals(text.toString(), written(field).replace("\r\n", ""));
        }
    }

    @Test
    public void valueShouldBeTheOneOfTheUnfoldedText() throws Exception {
        for (Parser parser : PARSERS) {
            UnstructuredField field = (UnstructuredField) parser.parse("Subject:  caf\u00e9\r\n au lait");
            Assert.assertEquals(" caf\u00e9 au lait", field.getValue());
            Assert.assertEquals(" caf\u00e9 au lait", field.getBody());
        }
    }

    @Test
    public void invalidNameShouldBeRejected() {
        for (Parser parser : PARSERS) {
            for (String text : new String[] {"Bad Name: x", ": x", "no colon", "A\r\nB: x"}) {
                Assert.assertThrows(text, MimeException.class, () -> parser.parse(text));
            }
        }
    }

    @Test
    public void bytesShouldBeWrittenAsReceived() throws Exception {
        String received = "Subject: a\r\n  b";
        Assert.assertEquals(received, written(DefaultFieldParser.parse(ContentUtil.encode(received), DecodeMonitor.SILENT)));
        Assert.assertEquals(received, written(LenientFieldParser.parse(ContentUtil.encode(received), DecodeMonitor.SILENT)));
    }
}
