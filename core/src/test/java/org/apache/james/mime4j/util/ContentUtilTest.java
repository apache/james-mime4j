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

}
