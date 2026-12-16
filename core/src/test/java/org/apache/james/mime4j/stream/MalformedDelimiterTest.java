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

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.james.mime4j.codec.DecodeMonitor;
import org.junit.Assert;
import org.junit.Test;

/**
 * RFC 2046 section 5.1.1 allows only transport padding after "--boundary" or "--boundary--". A
 * line starting with the delimiter is still read as one, as the RFC asks of receivers, but text
 * after it is reported: a warning in lenient mode, an error in strict mode.
 */
public class MalformedDelimiterTest {

    private static String message(String secondDelimiter, String closeDelimiter) {
        return "Content-Type: multipart/mixed; boundary=\"abc\"\r\n\r\n"
            + "--abc\r\n"
            + "Content-Type: text/plain\r\n\r\n"
            + "first\r\n"
            + secondDelimiter + "\r\n"
            + "Content-Type: text/plain\r\n\r\n"
            + "second\r\n"
            + closeDelimiter + "\r\n";
    }

    private static class RecordingMonitor extends DecodeMonitor {
        final List<String> warnings = new ArrayList<>();

        @Override
        public boolean warn(String error, String dropDesc) {
            warnings.add(error);
            return false;
        }

        @Override
        public boolean isListening() {
            return true;
        }
    }

    /** One byte per read: the delimiter line straddles the buffer fills. */
    private static InputStream byteByByte(InputStream in) {
        return new FilterInputStream(in) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return super.read(b, off, Math.min(len, 1));
            }
        };
    }

    private static int lenientParse(String message, RecordingMonitor monitor, boolean slow) throws Exception {
        MimeTokenStream stream = new MimeTokenStream(MimeConfig.DEFAULT, monitor, null);
        InputStream in = new ByteArrayInputStream(message.getBytes(StandardCharsets.US_ASCII));
        stream.parse(slow ? byteByByte(in) : in);
        int parts = 0;
        for (EntityState state = stream.getState(); state != EntityState.T_END_OF_STREAM; state = stream.next()) {
            if (state == EntityState.T_START_BODYPART) {
                parts++;
            }
        }
        return parts;
    }

    private static int malformedWarnings(RecordingMonitor monitor) {
        int count = 0;
        for (String warning : monitor.warnings) {
            if (warning.contains(Event.MALFORMED_DELIMITER.toString())) {
                count++;
            }
        }
        return count;
    }

    private static void assertReported(String second, String close, int expected) throws Exception {
        for (boolean slow : new boolean[] {false, true}) {
            RecordingMonitor monitor = new RecordingMonitor();
            Assert.assertEquals(second + " / " + close, 2, lenientParse(message(second, close), monitor, slow));
            Assert.assertEquals(second + " / " + close, expected, malformedWarnings(monitor));
        }
    }

    @Test
    public void transportPaddingIsNotReported() throws Exception {
        assertReported("--abc", "--abc--", 0);
        assertReported("--abc  ", "--abc--  ", 0);
        assertReported("--abc\t", "--abc--\t", 0);
    }

    @Test
    public void textAfterADelimiterIsReportedAndTheLineStillDelimits() throws Exception {
        assertReported("--abc x", "--abc--", 1);
        assertReported("--abc\tfoo", "--abc--", 1);
        assertReported("--abc", "--abc--x", 1);
        assertReported("--abc", "--abc  --", 1);
        assertReported("--abc x", "--abc-- y", 2);
    }

    @Test
    public void textAfterADelimiterAtTheEndOfTheStreamIsReported() throws Exception {
        String message = message("--abc", "--abc--x");
        message = message.substring(0, message.length() - 2);
        RecordingMonitor monitor = new RecordingMonitor();
        Assert.assertEquals(2, lenientParse(message, monitor, false));
        Assert.assertEquals(1, malformedWarnings(monitor));
    }

    @Test
    public void textAfterADelimiterIsAnErrorInStrictMode() throws Exception {
        MimeTokenStream stream = new MimeTokenStream(MimeConfig.STRICT);
        stream.parse(new ByteArrayInputStream(message("--abc x", "--abc--").getBytes(StandardCharsets.US_ASCII)));
        try {
            for (EntityState state = stream.getState(); state != EntityState.T_END_OF_STREAM; state = stream.next()) {
                // parse on
            }
            Assert.fail("Expected a MimeParseEventException");
        } catch (MimeParseEventException e) {
            Assert.assertEquals(Event.MALFORMED_DELIMITER, e.getEvent());
        }
    }

    @Test
    public void wellFormedMessageParsesInStrictMode() throws Exception {
        MimeTokenStream stream = new MimeTokenStream(MimeConfig.STRICT);
        stream.parse(new ByteArrayInputStream(message("--abc  ", "--abc--\t").getBytes(StandardCharsets.US_ASCII)));
        for (EntityState state = stream.getState(); state != EntityState.T_END_OF_STREAM; state = stream.next()) {
            // parse on
        }
    }
}
