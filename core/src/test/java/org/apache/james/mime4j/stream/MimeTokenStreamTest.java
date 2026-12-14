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

import org.apache.james.mime4j.ExampleMail;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MimeTokenStreamTest {

    MimeTokenStream stream;

    @Before
    public void setUp() throws Exception {
        stream = new MimeTokenStream();
    }

    @Test
    public void testSetRecursionModeBeforeParse() throws Exception {
        stream.setRecursionMode(RecursionMode.M_NO_RECURSE);
        stream.parse(new ByteArrayInputStream(ExampleMail.MAIL_WITH_RFC822_PART_BYTES));
        checkNextIs(EntityState.T_START_HEADER);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_END_HEADER);
        checkNextIs(EntityState.T_START_MULTIPART);
        checkNextIs(EntityState.T_PREAMBLE);
        checkNextIs(EntityState.T_START_BODYPART);
        checkNextIs(EntityState.T_START_HEADER);
        checkNextIs(EntityState.T_END_HEADER);
        checkNextIs(EntityState.T_BODY);
        checkNextIs(EntityState.T_END_BODYPART);
        checkNextIs(EntityState.T_START_BODYPART);
        checkNextIs(EntityState.T_START_HEADER);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_END_HEADER);
        checkNextIs(EntityState.T_BODY);
        checkNextIs(EntityState.T_END_BODYPART);
        checkNextIs(EntityState.T_START_BODYPART);
        checkNextIs(EntityState.T_START_HEADER);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_END_HEADER);
        checkNextIs(EntityState.T_BODY);
        checkNextIs(EntityState.T_END_BODYPART);
        checkNextIs(EntityState.T_START_BODYPART);
        checkNextIs(EntityState.T_START_HEADER);
        checkNextIs(EntityState.T_FIELD);
        checkNextIs(EntityState.T_END_HEADER);
        checkNextIs(EntityState.T_BODY);
        checkNextIs(EntityState.T_END_BODYPART);
        checkNextIs(EntityState.T_EPILOGUE);
        checkNextIs(EntityState.T_END_MULTIPART);
        checkNextIs(EntityState.T_END_MESSAGE);
        checkNextIs(EntityState.T_END_OF_STREAM);
    }

    private void checkNextIs(EntityState expected) throws Exception {
        Assert.assertEquals(MimeTokenStream.stateToString(expected), MimeTokenStream.stateToString(stream.next()));
    }

    @Test
    public void aCommentInAFieldNameShouldNotRenameTheField() throws Exception {
        String message = "Fr(x)om: ceo@example.com\r\nFrom: sender@attacker.example\r\n(!!!: x\r\nSubject: hello\r\n\r\nbody\r\n";
        MimeTokenStream stream = new MimeTokenStream();
        stream.parse(new ByteArrayInputStream(message.getBytes(StandardCharsets.US_ASCII)));

        List<String> names = new ArrayList<>();
        for (EntityState state = stream.getState(); state != EntityState.T_END_HEADER; state = stream.next()) {
            if (state == EntityState.T_FIELD) {
                names.add(stream.getField().getName());
            }
        }
        Assert.assertEquals(Arrays.asList("Fr(x)om", "From", "(!!!", "Subject"), names);
    }

    private static List<EntityState> statesReadingAtStartMultipart(MimeConfig config, int len) throws Exception {
        String msg = "Content-Type: multipart/mixed; boundary=b\r\n"
            + "\r\n"
            + "--b\r\n"
            + "Content-Type: text/plain\r\n"
            + "\r\n"
            + "hello\r\n"
            + "--b--\r\n";

        MimeTokenStream stream = new MimeTokenStream(config);
        stream.parse(new ByteArrayInputStream(msg.getBytes(StandardCharsets.US_ASCII)));
        List<EntityState> states = new ArrayList<>();
        for (EntityState state = stream.getState(); state != EntityState.T_END_OF_STREAM; state = stream.next()) {
            states.add(state);
            if (state == EntityState.T_START_MULTIPART) {
                int read = stream.getInputStream().read(new byte[16], 0, len);
                if (len == 0) {
                    Assert.assertEquals(0, read);
                }
            }
        }
        return states;
    }

    @Test
    public void zeroLengthReadAtStartMultipartShouldNotSkipTheParts() throws Exception {
        for (MimeConfig config : new MimeConfig[] {MimeConfig.DEFAULT, MimeConfig.PERMISSIVE}) {
            List<EntityState> states = statesReadingAtStartMultipart(config, 0);
            Assert.assertTrue("body part lost: " + states, states.contains(EntityState.T_START_BODYPART));
            Assert.assertTrue("body part lost: " + states, states.contains(EntityState.T_BODY));
        }
    }

    @Test
    public void readingTheRawMultipartBodyShouldSkipTheParts() throws Exception {
        List<EntityState> states = statesReadingAtStartMultipart(MimeConfig.DEFAULT, 1);
        Assert.assertFalse(states.toString(), states.contains(EntityState.T_START_BODYPART));
        Assert.assertTrue(states.toString(), states.contains(EntityState.T_END_MULTIPART));
    }

    @Test
    public void stopInANestedPartShouldNotReportItsFields() throws Exception {
        String msg = "From: a@example.org\nContent-Type: multipart/mixed; boundary=\"outer\"\n\n"
            + "--outer\nContent-Type: multipart/alternative; boundary=\"inner\"\n\n"
            + "--inner\nContent-Type: text/plain\nX-After: stop\n\nhello\n--inner--\n--outer--\n";
        MimeTokenStream stream = new MimeTokenStream();
        stream.parse(new ByteArrayInputStream(msg.getBytes(StandardCharsets.US_ASCII)));
        int startHeaders = 0;
        EntityState state;
        while ((state = stream.next()) != EntityState.T_START_HEADER || ++startHeaders < 3) {
            Assert.assertNotEquals(EntityState.T_END_OF_STREAM, state);
        }
        stream.stop();
        for (int i = 0; i < 100 && (state = stream.next()) != EntityState.T_END_OF_STREAM; i++) {
            Assert.assertNotEquals(EntityState.T_FIELD, state);
            Assert.assertNotEquals(EntityState.T_START_BODYPART, state);
        }
        Assert.assertEquals(EntityState.T_END_OF_STREAM, state);
    }

    @Test(timeout = 10000)
    public void stopOnAFieldFollowedByAMalformedLineShouldEndTheStream() throws Exception {
        String msg = "Content-Type: multipart/mixed; boundary=b\r\n"
            + "xyz\r\n"
            + "--b\r\n"
            + "\r\n"
            + "x\r\n"
            + "--b--\r\n";
        MimeTokenStream stream = new MimeTokenStream(MimeConfig.custom()
            .setMalformedHeaderStartsBody(true)
            .build());
        stream.parse(new ByteArrayInputStream(msg.getBytes(StandardCharsets.US_ASCII)));
        EntityState state = stream.next(); // T_START_HEADER
        state = stream.next();
        Assert.assertEquals(EntityState.T_FIELD, state);
        stream.stop();

        int calls = 0;
        while (state != EntityState.T_END_OF_STREAM) {
            state = stream.next();
            Assert.assertNotEquals(EntityState.T_START_BODYPART, state);
            Assert.assertTrue("no T_END_OF_STREAM after stop()", ++calls < 1000);
        }
    }

    @Test
    public void stopAfterReadingThePreambleShouldNotStartABodyPart() throws Exception {
        String msg = "Content-Type: multipart/mixed; boundary=b\r\n"
            + "\r\n"
            + "pre\r\n"
            + "--b\r\n"
            + "Subject: a\r\n"
            + "\r\n"
            + "x\r\n"
            + "--b--\r\n";
        for (boolean strict : new boolean[] {false, true}) {
            MimeTokenStream stream = new MimeTokenStream(MimeConfig.custom().setStrictParsing(strict).build());
            stream.parse(new ByteArrayInputStream(msg.getBytes(StandardCharsets.US_ASCII)));
            EntityState state;
            while ((state = stream.next()) != EntityState.T_PREAMBLE) {
                Assert.assertNotEquals(EntityState.T_END_OF_STREAM, state);
            }
            InputStream preamble = stream.getInputStream();
            while (preamble.read() != -1) {
                // read the preamble to its end
            }
            stream.stop();

            List<EntityState> after = new ArrayList<>();
            while (state != EntityState.T_END_OF_STREAM) {
                state = stream.next();
                after.add(state);
            }
            Assert.assertEquals(Arrays.asList(EntityState.T_END_MULTIPART, EntityState.T_END_MESSAGE,
                EntityState.T_END_OF_STREAM), after);
        }
    }

    @Test
    public void theEndOfTheStreamShouldGiveTheHeaderBufferBackAndANewParseShouldTakeOneAgain() throws Exception {
        DefaultFieldBuilder fieldBuilder = new DefaultFieldBuilder(0);
        MimeTokenStream tokens = new MimeTokenStream(null, null, fieldBuilder, null);
        byte[] mail = "Subject: first\r\nFrom: a@b\r\n\r\nbody\r\n".getBytes(StandardCharsets.US_ASCII);
        for (int run = 0; run < 2; run++) {
            tokens.parse(new ByteArrayInputStream(mail));
            List<String> fields = new ArrayList<>();
            for (EntityState state = tokens.getState(); state != EntityState.T_END_OF_STREAM; state = tokens.next()) {
                if (state == EntityState.T_FIELD) {
                    fields.add(tokens.getField().getName() + ":" + tokens.getField().getBody());
                }
            }
            Assert.assertEquals(Arrays.asList("Subject:first", "From:a@b"), fields);
            // released: the array went back to the recycler
            Assert.assertEquals(0, fieldBuilder.getRaw().capacity());
        }
        // a later stop() releases nothing twice
        tokens.stop();
    }
}
