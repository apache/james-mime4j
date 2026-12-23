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

import static org.assertj.core.api.AssertionsForClassTypes.assertThatCode;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;

import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Test;

import junit.framework.Assert;

public class RawFieldTest {

    @Test
    public void testPrivateConstructor() throws Exception {
        String s = "raw: stuff;\r\n  more stuff";
        ByteSequence raw = ContentUtil.encode(s);
        RawField field = new RawField(raw, 3, "raw", null);
        Assert.assertSame(raw, field.getRaw());
        Assert.assertSame(raw, field.getSafeRaw());
        Assert.assertEquals("raw", field.getName());
        Assert.assertEquals("stuff;  more stuff", field.getBody());
        Assert.assertEquals(s, field.toString());
        raw = ContentUtil.encode("To: ø@ø.example");
        field = new RawField(raw, 3, "To", null);
        Assert.assertEquals("ø@ø.example", field.getBody());
    }

    @Test
    public void testPublicConstructor() throws Exception {
        RawField field1 = new RawField("raw", "stuff");
        Assert.assertNull(field1.getRaw());
        Assert.assertEquals("raw: stuff", ContentUtil.decode(field1.getSafeRaw()));
        Assert.assertEquals("raw", field1.getName());
        Assert.assertEquals("stuff", field1.getBody());
        Assert.assertEquals("raw: stuff", field1.toString());

        RawField field2 = new RawField("raw", "any");
        Assert.assertNull(field2.getRaw());
        Assert.assertEquals("raw: any", ContentUtil.decode(field2.getSafeRaw()));
        Assert.assertEquals("raw", field2.getName());
        Assert.assertEquals("any", field2.getBody());
        Assert.assertEquals("raw: any", field2.toString());
    }

    @Test
    public void testTabAfterDelimiter() throws Exception {
        String s = "raw:\tstuff;\r\n  more stuff";
        ByteSequence raw = ContentUtil.encode(s);
        RawField field = new RawField(raw, 3, "raw", null);
        Assert.assertSame(raw, field.getRaw());
        Assert.assertSame(raw, field.getSafeRaw());
        Assert.assertEquals("raw", field.getName());
        Assert.assertEquals("stuff;  more stuff", field.getBody());
        Assert.assertEquals(s, field.toString());
    }

    @Test
    public void shouldRejectAmbiguousLineEnding() {
        assertThatThrownBy(() -> new RawField("Name", "Value\r\ncheating")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectCRLFTerminatedHeader() {
        assertThatThrownBy(() -> new RawField("Name", "Value\r\n")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldAcceptTabFolding() {
        assertThatCode(() -> new RawField("Name", "Value\r\n\thello")).doesNotThrowAnyException();
    }

    @Test
    public void shouldAcceptSpaceFolding() {
        assertThatCode(() -> new RawField("Name", "Value\r\n hello")).doesNotThrowAnyException();
    }

    @Test
    public void shouldRejectOnlyDelimiter() {
        assertThatThrownBy(() -> new RawField("Name", "\r\n")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectBareLF() {
        assertThatThrownBy(() -> new RawField("Name", "x\nBcc: victim@example.com")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectBareLFBeforeSpace() {
        assertThatThrownBy(() -> new RawField("Name", "x\n y")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectOnlyLF() {
        assertThatThrownBy(() -> new RawField("Name", "\n\n")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectBareCR() {
        assertThatThrownBy(() -> new RawField("Name", "x\rBcc: victim@example.com")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectTrailingCR() {
        assertThatThrownBy(() -> new RawField("Name", "Value\r")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectCRLFLF() {
        assertThatThrownBy(() -> new RawField("Name", "Value\r\n\n")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectFoldFollowedByEmptyLine() {
        assertThatThrownBy(() -> new RawField("Name", "Value\r\n a\r\n\r\nbody")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldAcceptMultipleFolds() {
        assertThatCode(() -> new RawField("Name", "a\r\n b\r\n\tc")).doesNotThrowAnyException();
    }


    @Test
    public void shouldAcceptNoDelimiter() {
        assertThatCode(() -> new RawField("Name", "Value")).doesNotThrowAnyException();
    }

    @Test
    public void singleSpaceAfterTheColonShouldGiveAnEmptyBody() throws Exception {
        Assert.assertEquals("", RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Subject: ")).getBody());
        Assert.assertEquals("", RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Subject:")).getBody());
        Assert.assertEquals(" ", RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Subject:  ")).getBody());
        Assert.assertEquals("x", RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Subject: x")).getBody());
    }

    @Test
    public void shouldRejectAWhitespaceOnlyContinuationLine() {
        assertThatThrownBy(() -> new RawField("Name", "\r\n\t")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RawField("Name", "x\r\n \r\n y")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RawField("Name", "x\r\n \t ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldAcceptAContinuationLineStartingWithSeveralWhitespaces() {
        assertThatCode(() -> new RawField("Name", "x\r\n \t y")).doesNotThrowAnyException();
    }

    @Test
    public void shouldRejectInvalidFieldNames() {
        for (String name : new String[] {" : ", "", "  ", "Name:", "Bcc\r\nX", "X\nY", "X Y", "Né"}) {
            assertThatThrownBy(() -> new RawField(name, "value")).as(name).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    public void shouldAcceptValidFieldNames() {
        assertThatCode(() -> new RawField("X-Custom_1.2!#$%&'*+/=?^`{|}~", "value")).doesNotThrowAnyException();
        assertThatCode(() -> new RawField(" Subject ", "value")).doesNotThrowAnyException();
    }

    @Test
    public void getBodyShouldSkipTheWhitespaceOfAFoldRightAfterTheColon() throws Exception {
        RawField field = RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Subject:\r\n abc"));
        Assert.assertEquals("abc", field.getBody());

        field = RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Subject:\n\tabc"));
        Assert.assertEquals("abc", field.getBody());
    }

    @Test
    public void getBodyShouldKeepTheWhitespaceAfterTheOneThatSeparatesTheName() throws Exception {
        RawField field = RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Subject:\r\n  abc"));
        Assert.assertEquals(" abc", field.getBody());

        field = RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Subject:  abc"));
        Assert.assertEquals(" abc", field.getBody());
    }

    @Test
    public void aControlCharacterShouldNotBeTrimmedFromTheName() throws Exception {
        assertThatThrownBy(() -> new RawField("\u0001Subject", "value")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RawField("Subject\f", "value")).isInstanceOf(IllegalArgumentException.class);
        for (String text : new String[] {"\u0001Subject: a", "Subject\f: a", "Subject\r\n : a", "Subject\u007f: a"}) {
            assertThatThrownBy(() -> RawFieldParser.DEFAULT.parseField(ContentUtil.encode(text))).isInstanceOf(MimeException.class);
        }
    }
}
