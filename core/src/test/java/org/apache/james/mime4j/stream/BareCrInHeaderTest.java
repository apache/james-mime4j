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
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.io.IOUtils;
import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.io.MaxHeaderLengthLimitException;
import org.junit.Assert;
import org.junit.Test;

/** A CR that no LF follows ends a header line, as a CRLF or a LF does. */
public class BareCrInHeaderTest {

    /** Fields as "F raw", contents as "B encoding content", whatever the size of the reads. */
    private static List<String> parse(MimeConfig config, String message) throws Exception {
        List<String> whole = parse(config, message, Integer.MAX_VALUE);
        for (int size = 1; size < 8; size++) {
            Assert.assertEquals("reads of " + size, whole, parse(config, message, size));
        }
        return whole;
    }

    private static List<String> parse(MimeConfig config, String message, int readSize) throws Exception {
        InputStream in = new ByteArrayInputStream(message.getBytes(StandardCharsets.US_ASCII)) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(len, readSize));
            }
        };
        MimeTokenStream stream = new MimeTokenStream(config);
        stream.parse(in);
        List<String> result = new ArrayList<>();
        for (EntityState s = stream.getState(); s != EntityState.T_END_OF_STREAM; s = stream.next()) {
            if (s == EntityState.T_FIELD) {
                result.add("F " + new String(stream.getField().getRaw().toByteArray(), StandardCharsets.US_ASCII));
            } else if (s == EntityState.T_BODY) {
                result.add("B " + stream.getBodyDescriptor().getTransferEncoding() + " "
                    + IOUtils.toString(stream.getInputStream(), StandardCharsets.US_ASCII));
            }
        }
        return result;
    }

    @Test
    public void bareCrShouldEndAField() throws Exception {
        Assert.assertEquals(
            Arrays.asList("F X-Pad: y", "F Content-Transfer-Encoding: 7bit", "F Content-Transfer-Encoding: base64", "B 7bit YQ=="),
            parse(MimeConfig.DEFAULT, "X-Pad: y\rContent-Transfer-Encoding: 7bit\r\nContent-Transfer-Encoding: base64\r\n\r\nYQ=="));
    }

    @Test
    public void bareCrShouldEndAFieldOfABodyPart() throws Exception {
        Assert.assertEquals(
            Arrays.asList("F Content-Type: multipart/mixed; boundary=b", "F A: 1", "F B: 2", "B 7bit x\ry"),
            parse(MimeConfig.DEFAULT, "Content-Type: multipart/mixed; boundary=b\r\n\r\n--b\r\nA: 1\rB: 2\r\rx\ry\r\n--b--\r\n"));
    }

    @Test
    public void bareCrBeforeAnEnclosingDelimiterShouldNotEndALine() throws Exception {
        String start = "Content-Type: multipart/mixed; boundary=b\r\n\r\n--b\r\nX: y";
        String end = "\nA: 1\r\n\r\nbody\r\n--b--\r\n";
        for (String delimiter : new String[] {"--b", "--b ", "--b--", "--b\r"}) {
            Assert.assertEquals(delimiter,
                Arrays.asList("F Content-Type: multipart/mixed; boundary=b", "F X: y", "F A: 1", "B 7bit body"),
                parse(MimeConfig.DEFAULT, start + "\n\r" + delimiter + end));
        }
        // Not a delimiter: the header ends
        Assert.assertEquals(
            Arrays.asList("F Content-Type: multipart/mixed; boundary=b", "F X: y", "B 7bit --bc\nA: 1\r\n\r\nbody"),
            parse(MimeConfig.DEFAULT, start + "\r\r--bc" + end));
        // No enclosing multipart
        Assert.assertEquals(Arrays.asList("F X: y", "B 7bit --b\nz"), parse(MimeConfig.DEFAULT, "X: y\r\r--b\nz"));
    }

    @Test
    public void bareCrInATypeShouldNotJoinTheWordsAroundIt() throws Exception {
        Assert.assertEquals(
            Arrays.asList("F Content-Type: multi", "B 7bit --b\r\n\r\nx\r\n--b--\r\n"),
            parse(MimeConfig.DEFAULT, "Content-Type: multi\rpart/mixed; boundary=b\r\n\r\n--b\r\n\r\nx\r\n--b--\r\n"));
    }

    @Test
    public void whiteSpaceAfterABareCrShouldContinueTheField() throws Exception {
        Assert.assertEquals(Arrays.asList("F A: 1\r 2", "F B: 3", "B 7bit x"),
            parse(MimeConfig.DEFAULT, "A: 1\r 2\r\nB: 3\r\n\r\nx"));
    }

    @Test
    public void crsBeforeALfShouldBelongToTheLineEnd() throws Exception {
        Assert.assertEquals(Arrays.asList("F A: 1", "F B: 2", "B 7bit x\r\r\n"),
            parse(MimeConfig.DEFAULT, "A: 1\r\r\nB: 2\r\r\r\n\r\r\nx\r\r\n"));
    }

    @Test
    public void crsBeforeTheTextOfALineShouldNotEndTheHeader() throws Exception {
        for (String crs : new String[] {"\r", "\r\r", " \r\r"}) {
            Assert.assertEquals(Arrays.asList("F A: 1", "F B: 2", "B 7bit x"),
                parse(MimeConfig.DEFAULT, "A: 1\r\n" + crs + "no colon\r\nB: 2\r\n\r\nx").stream()
                    .map(String::trim).collect(Collectors.toList()));
        }
        Assert.assertEquals(Arrays.asList("F A: 1", "F B: 2", "B 7bit x"),
            parse(MimeConfig.DEFAULT, "A: 1\r\n\rB: 2\r\n\r\nx"));
    }

    @Test
    public void crsBeforeTheTextOfTheFirstLineShouldEndTheHeader() throws Exception {
        Assert.assertEquals(Arrays.asList("B 7bit A: 1\r\n\r\nx"), parse(MimeConfig.DEFAULT, "\rA: 1\r\n\r\nx"));
    }

    @Test
    public void crsBeforeTheTextOfALineShouldBeKeptInTheBody() throws Exception {
        MimeConfig config = MimeConfig.custom().setMalformedHeaderStartsBody(true).build();
        for (String body : new String[] {"no colon\r\n\r continued\r\n\r\nx", "no colon\r\n\r\r\r\tcontinued\r\nB: 2\r\n\r\nx"}) {
            Assert.assertEquals(Arrays.asList("F A: 1", "B 7bit " + body), parse(config, "A: 1\r\n" + body));
        }
    }

    /** Where the header ends, for every short sequence of line ends, blanks and text after a field. */
    @Test
    public void headerShouldEndWhereOtherReadersEndIt() throws Exception {
        // An empty line, or two CRs after some text unless a LF ends the run of CRs
        Pattern endOfHeader = Pattern.compile("\n\r*\n|(?<=[^\r\n ] {0,9})\r\r(?!\r*\n)");
        List<String> sequences = new ArrayList<>(Arrays.asList(""));
        for (int i = 0; sequences.get(i).length() < 6; i++) {
            for (char c : new char[] {'\r', '\n', ' ', 'x'}) {
                sequences.add(sequences.get(i) + c);
            }
        }
        for (String sequence : sequences) {
            String message = "A: 1" + sequence + "B: 2\r\n\r\nend";
            Matcher end = endOfHeader.matcher(message);
            Assert.assertTrue(end.find());
            List<String> result = parse(MimeConfig.DEFAULT, message, Integer.MAX_VALUE);
            String body = result.get(result.size() - 1).substring("B 7bit ".length());
            Assert.assertTrue(message, message.endsWith(body));
            Assert.assertEquals(message.replace("\r", "\\r").replace("\n", "\\n"),
                message.substring(end.end()).trim(), body.trim());
        }
    }

    @Test
    public void messageWithCrLineEndsShouldBeRead() throws Exception {
        Assert.assertEquals(Arrays.asList("F A: 1", "F B: 2", "B 7bit x\ry\r"),
            parse(MimeConfig.DEFAULT, "A: 1\rB: 2\r\rx\ry\r"));
        Assert.assertEquals(Arrays.asList("F A: 1", "F B: 2", "B 7bit "),
            parse(MimeConfig.DEFAULT, "A: 1\rB: 2\r"));
    }

    @Test
    public void linesAfterAMalformedHeaderShouldStartTheBody() throws Exception {
        MimeConfig config = MimeConfig.custom().setMalformedHeaderStartsBody(true).build();
        Assert.assertEquals(Arrays.asList("F A: 1", "B 7bit no colon\rB: 2\rC: 3\r\n\r\nx"),
            parse(config, "A: 1\rno colon\rB: 2\rC: 3\r\n\r\nx"));
    }

    @Test
    public void bodyShouldKeepItsCrs() throws Exception {
        Assert.assertEquals(Arrays.asList("F A: 1", "B 7bit body\r\r\nrest"),
            parse(MimeConfig.DEFAULT, "A: 1\r\rbody\r\r\nrest"));
        MimeConfig config = MimeConfig.custom().setMalformedHeaderStartsBody(true).build();
        for (String body : new String[] {"no colon\r\r\n", "no colon\r\r\nB: 2\r\r\n\r\r\nx", "no colon\r\n a\r\r\r\n b\r\n\r\nx",
                "no colon\rB: 2\r\r\nx"}) {
            Assert.assertEquals(Arrays.asList("F A: 1", "B 7bit " + body), parse(config, "A: 1\r\n" + body));
        }
    }

    @Test
    public void fieldBuilderWithoutRawContentShouldBeAccepted() throws Exception {
        DefaultFieldBuilder fields = new DefaultFieldBuilder(-1);
        FieldBuilder withoutRaw = (FieldBuilder) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {FieldBuilder.class}, (proxy, method, args) -> {
                try {
                    return method.getName().equals("getRaw") ? null : method.invoke(fields, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        MimeConfig config = MimeConfig.custom().setMalformedHeaderStartsBody(true).build();
        MimeTokenStream stream = new MimeTokenStream(config, null, withoutRaw, null);
        stream.parse(new ByteArrayInputStream("A: 1\r\r\nB: 2\r\n\r\nx".getBytes(StandardCharsets.US_ASCII)));
        List<String> names = new ArrayList<>();
        for (EntityState s = stream.getState(); s != EntityState.T_END_OF_STREAM; s = stream.next()) {
            if (s == EntityState.T_FIELD) {
                names.add(stream.getField().getName());
            }
        }
        Assert.assertEquals(Arrays.asList("A", "B"), names);
    }

    @Test
    public void crsKeptToBeUnreadShouldBeLimited() throws Exception {
        MimeConfig config = MimeConfig.custom().setMalformedHeaderStartsBody(true).setMaxHeaderLen(20).build();
        StringBuilder header = new StringBuilder("A: 1\r\n");
        for (int i = 0; i < 3; i++) {
            header.append(" \r\r\r\r\r\r\r\r\r\r\n");
        }
        Assert.assertThrows(MaxHeaderLengthLimitException.class, () -> parse(config, header + "\r\nx"));
    }

    @Test
    public void eachFieldShouldCountInTheHeaderCount() throws Exception {
        MimeConfig config = MimeConfig.custom().setMaxHeaderCount(2).build();
        try {
            parse(config, "A: 1\rB: 2\rC: 3\r\n\r\nx");
            Assert.fail("MimeException expected");
        } catch (MimeException expected) {
            // 3 fields
        }
    }

    @Test
    public void strictParsingShouldRejectABareCr() throws Exception {
        for (String header : new String[] {"A: 1\rB: 2\r\n", "A: 1\r 2\r\n", "A: 1\r\r\n"}) {
            try {
                parse(MimeConfig.STRICT, header + "\r\nx");
                Assert.fail("MimeException expected");
            } catch (MimeParseEventException expected) {
                Assert.assertEquals(Event.BARE_CR_IN_HEADER, expected.getEvent());
            }
        }
        Assert.assertEquals(Arrays.asList("F A: 1\r\n 2", "B 7bit x"), parse(MimeConfig.STRICT, "A: 1\r\n 2\r\n\r\nx"));
    }
}
