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

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.james.mime4j.Charsets;
import org.junit.Assert;
import org.junit.Test;

public class CharsetUtilTest {

    private static final String SWISS_GERMAN_HELLO = "Gr\374ezi_z\344m\344";
    private static final String RUSSIAN_HELLO = "\u0412\u0441\u0435\u043C_\u043F\u0440\u0438\u0432\u0435\u0442";

    @Test
    public void testAllASCII() {
        String s = "Like hello and stuff";
        Assert.assertTrue(CharsetUtil.isASCII(s));
    }

    @Test
    public void testNonASCII() {
        Assert.assertFalse(CharsetUtil.isASCII(SWISS_GERMAN_HELLO));
        Assert.assertFalse(CharsetUtil.isASCII(RUSSIAN_HELLO));
    }

    @Test
    public void testCharsetLookup() {
        Charset c1 = CharsetUtil.lookup("us-ascii");
        Charset c2 = CharsetUtil.lookup("ascii");
        Assert.assertEquals(Charsets.US_ASCII, c1);
        Assert.assertEquals(Charsets.US_ASCII, c2);
        Assert.assertEquals(Charsets.US_ASCII, CharsetUtil.lookup("Us-Ascii"));
    }

    @Test
    public void testCharsetLookupNullInput() {
        Charset c1 = CharsetUtil.lookup(null);
        Assert.assertNull(c1);
    }

    @Test
    public void testCharsetLookupFailure() {
        Charset c1 = CharsetUtil.lookup("whatever");
        Assert.assertNull(c1);
    }

    @Test
    public void lookupShouldFindEveryCharsetOfTheJvmByNameAndAliasWhateverTheCase() {
        for (Charset charset : Charset.availableCharsets().values()) {
            List<String> names = new ArrayList<>(charset.aliases());
            names.add(charset.name());
            for (String name : names) {
                Assert.assertEquals(Charset.forName(name), CharsetUtil.lookup(name));
                Assert.assertEquals(Charset.forName(name), CharsetUtil.lookup(name.toUpperCase(Locale.ROOT)));
                Assert.assertEquals(Charset.forName(name), CharsetUtil.lookup(name.toLowerCase(Locale.ROOT)));
            }
        }
    }

    @Test
    public void lookupShouldReturnNullWhenTheCharsetIsUnknownOrItsNameIllegal() {
        Assert.assertNull(CharsetUtil.lookup("x-unknown"));
        Assert.assertNull(CharsetUtil.lookup(""));
        Assert.assertNull(CharsetUtil.lookup(" utf-8"));
        Assert.assertNull(CharsetUtil.lookup("\u212Aoi8-r"));
        Assert.assertNull(CharsetUtil.lookup(null));
    }
}
