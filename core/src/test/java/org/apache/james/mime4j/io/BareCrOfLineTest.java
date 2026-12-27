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

package org.apache.james.mime4j.io;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.junit.Assert;
import org.junit.Test;

/** The search for the end of a line that also tells whether the line holds a CR that does not end it. */
public class BareCrOfLineTest {

    // 0x0b and 0x0c next to '\n' and '\r': the bytes that the test of eight bytes may flag after a match
    private static final byte[] ALPHABET = {'\n', '\r', '\r', 0x0b, 0x0c, 0x0e, (byte) 0x8a, (byte) 0x8d, 0, (byte) 0xff};

    @Test
    public void linesShouldBeReadWholeAndTheirBareCrsNotMissed() throws Exception {
        Random random = new Random(42);
        for (int n = 0; n < 40000; n++) {
            byte[] content = new byte[random.nextInt(80)];
            int rare = 2 + random.nextInt(20);
            for (int i = 0; i < content.length; i++) {
                content[i] = random.nextInt(rare) == 0 ? ALPHABET[random.nextInt(ALPHABET.length)] : (byte) 'a';
            }
            // A small buffer cuts the lines, a large one does not: the answer is then exact
            int bufferSize = random.nextBoolean() ? 1 + random.nextInt(30) : 200;
            BufferedLineReaderInputStream buffered = new BufferedLineReaderInputStream(new ByteArrayInputStream(content), bufferSize, -1);
            check(content, buffered, bufferSize == 200);
            check(content, new MimeBoundaryInputStream(new BufferedLineReaderInputStream(new ByteArrayInputStream(content), 200, -1), "boundary"), false);
        }
    }

    private static void check(byte[] content, LineReaderInputStream in, boolean exact) throws Exception {
        ByteArrayBuffer line = new ByteArrayBuffer(16);
        int pos = 0;
        while (in.readLine(line) != -1) {
            int end = pos;
            boolean bareCr = false;
            while (end < content.length && content[end] != '\n') {
                bareCr |= content[end] == '\r' && !(end + 1 < content.length && content[end + 1] == '\n');
                end++;
            }
            end = Math.min(end + 1, content.length);
            String expected = new String(content, pos, end - pos, StandardCharsets.ISO_8859_1);
            Assert.assertEquals(expected, new String(line.toByteArray(), StandardCharsets.ISO_8859_1));
            if (bareCr) {
                Assert.assertTrue(expected, in.mayHoldBareCr());
            } else if (exact) {
                Assert.assertFalse(expected, in.mayHoldBareCr());
            }
            pos = end;
            line.clear();
        }
        Assert.assertEquals(content.length, pos);
    }
}
