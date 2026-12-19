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

import org.junit.Assert;
import org.junit.Test;

public class MimeParameterMappingTest {

    @Test
    public void continuationSegmentsShouldBeConcatenatedInOrder() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*0", "abc");
        mapping.addParameter("filename*1", "def");
        mapping.addParameter("filename*2", "ghi");
        Assert.assertEquals("abcdefghi", mapping.get("filename"));
    }

    @Test
    public void continuationSegmentsShouldBeReadableRepeatedly() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*0", "abc");
        mapping.addParameter("filename*1", "def");
        Assert.assertEquals("abcdef", mapping.get("filename"));
        Assert.assertEquals("abcdef", mapping.get("filename"));
        Assert.assertEquals("abcdef", mapping.getParameters().get("filename"));
    }

    @Test(timeout = 15000)
    public void manyContinuationSegmentsShouldStayLinear() {
        int segments = 200000;
        MimeParameterMapping mapping = new MimeParameterMapping();
        for (int i = 0; i < segments; i++) {
            mapping.addParameter("filename*" + i, "0123456789");
        }
        Assert.assertEquals(segments * 10, mapping.get("filename").length());
    }

    @Test
    public void charsetOfAParameterShouldNotLeakToOthers() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*1", "%2f");
        mapping.addParameter("x*", "utf-8''");

        String first = mapping.get("filename");
        mapping.get("x");

        Assert.assertEquals("%2f", first);
        Assert.assertEquals("%2f", mapping.get("filename"));
        Assert.assertEquals("%2f", mapping.getParameters().get("filename"));
    }

    @Test
    public void standardParametersShouldNotBeRfc2231Decoded() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename", "utf-8''a%2fb");
        mapping.addParameter("x*", "utf-8''y");

        Assert.assertEquals("utf-8''a%2fb", mapping.get("filename"));
        Assert.assertEquals("y", mapping.get("x"));
    }

    @Test
    public void extendedParametersShouldBeDecodedWithTheirOwnCharset() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("a*", "iso-8859-1''%E9");
        mapping.addParameter("b*", "utf-8''%C3%A9");

        Assert.assertEquals("\u00e9", mapping.get("a"));
        Assert.assertEquals("\u00e9", mapping.get("b"));
    }

    @Test
    public void continuationSegmentsShouldBeOrderedByNumber() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*2", "ghi");
        mapping.addParameter("filename*0", "abc");
        mapping.addParameter("filename*1", "def");
        Assert.assertEquals("abcdefghi", mapping.get("filename"));
    }

    @Test
    public void continuationShouldStopAtTheFirstMissingSection() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*2*", ".");
        mapping.addParameter("filename*0*", ".abc");
        Assert.assertEquals(".abc", mapping.get("filename"));
    }

    @Test
    public void continuationShouldKeepTheFirstOccurrenceOfASection() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*0", "abc");
        mapping.addParameter("filename*0", "xyz");
        mapping.addParameter("filename*1", "def");
        Assert.assertEquals("abcdef", mapping.get("filename"));
    }

    @Test
    public void encodedContinuationShouldUseTheCharsetOfTheFirstSection() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*1*", "%A9");
        mapping.addParameter("filename*0*", "utf-8''%C3");
        mapping.addParameter("filename*2", "%41+b");
        Assert.assertEquals("\u00e9%41+b", mapping.get("filename"));
    }

    @Test
    public void plusShouldNotBeDecodedAsASpace() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*", "utf-8''a+b.txt");
        Assert.assertEquals("a+b.txt", mapping.get("filename"));
    }

    @Test
    public void valuelessStandardParameterShouldBeNull() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename", null);

        Assert.assertNull(mapping.get("filename"));
        Assert.assertTrue(mapping.getParameters().containsKey("filename"));
        Assert.assertNull(mapping.getParameters().get("filename"));
    }

    @Test
    public void valuelessSectionShouldBeIgnored() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("filename*0", null);
        Assert.assertNull(mapping.get("filename"));
        Assert.assertNull(mapping.getParameters().get("filename"));

        MimeParameterMapping laterSection = new MimeParameterMapping();
        laterSection.addParameter("filename*0*", "utf-8''a");
        laterSection.addParameter("filename*1", null);
        Assert.assertEquals("a", laterSection.get("filename"));
    }

    @Test
    public void aValueWhoseCharsetIsUnknownOrIllegalShouldBeLeftEncoded() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("unknown*", "x-unknown''a%20b");
        mapping.addParameter("illegal*", " utf-8''a%20b");
        mapping.addParameter("sections*0*", "x-unknown''a%20b");
        mapping.addParameter("sections*1*", "%20c");

        Assert.assertEquals("a%20b", mapping.get("unknown"));
        Assert.assertEquals("a%20b", mapping.get("illegal"));
        Assert.assertEquals("a%20b%20c", mapping.get("sections"));
    }

    @Test
    public void onlyTheEscapesOfAnExtendedValueShouldBeDecoded() {
        MimeParameterMapping mapping = new MimeParameterMapping();
        mapping.addParameter("a*", "utf-8''%E2%82%AC+b%20\u00e9%41");
        mapping.addParameter("incomplete*", "utf-8''a%4");
        mapping.addParameter("invalid*", "utf-8''a%zz");

        Assert.assertEquals("\u20ac+b \u00e9A", mapping.get("a"));
        Assert.assertEquals("utf-8''a%4", mapping.get("incomplete"));
        Assert.assertEquals("utf-8''a%zz", mapping.get("invalid"));
    }
}
