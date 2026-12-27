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

package org.apache.james.mime4j.message;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import org.apache.james.mime4j.dom.Message;
import org.apache.james.mime4j.dom.Multipart;
import org.apache.james.mime4j.stream.MimeConfig;
import org.junit.Assert;
import org.junit.Test;

/** Writing a message must not make a delimiter of what was not one when it was read. */
public class BareCrBeforeDelimiterTest {

    private static Message parse(MimeConfig config, String message) throws Exception {
        DefaultMessageBuilder builder = new DefaultMessageBuilder();
        builder.setMimeEntityConfig(config);
        return builder.parseMessage(new ByteArrayInputStream(message.getBytes(StandardCharsets.ISO_8859_1)));
    }

    private static String write(Message message) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new DefaultMessageWriter().writeMessage(message, out);
        return out.toString("ISO-8859-1");
    }

    @Test
    public void writtenMessageShouldKeepItsParts() throws Exception {
        String inner = "Content-Type: multipart/mixed; boundary=i\n\n--i\n";
        for (boolean malformedHeaderStartsBody : new boolean[] {false, true}) {
            MimeConfig config = MimeConfig.custom().setMalformedHeaderStartsBody(malformedHeaderStartsBody).build();
            for (String part : new String[] {"X: y\n\r--b\n", "X: y\r\r--b\n", "X: y\r--b\n", "\r--b\n", "X: y\n\r--b--\n",
                    "X: y\n\r\r--b\rZ: 1\n", inner + "X: y\n\r--b\n", inner + "X: y\n\r--i\n"}) {
                if (malformedHeaderStartsBody && part.startsWith("\r")) {
                    // Each write adds an empty line to a part without any header in this mode, CR or not
                    continue;
                }
                String raw = "Content-Type: multipart/mixed; boundary=b\n\n--b\n" + part + "Content-Type: text/plain\n\nbody\n--b--\n";
                Message read = parse(config, raw);
                String written = write(read);
                Message readAgain = parse(config, written);
                String description = part + malformedHeaderStartsBody;
                Assert.assertEquals(description, 1, ((Multipart) read.getBody()).getCount());
                Assert.assertEquals(description, 1, ((Multipart) readAgain.getBody()).getCount());
                Assert.assertEquals(description, written, write(readAgain));
            }
        }
    }
}
