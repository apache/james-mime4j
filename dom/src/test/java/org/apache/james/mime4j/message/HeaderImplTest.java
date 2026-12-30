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

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import org.apache.commons.io.output.ByteArrayOutputStream;
import org.apache.james.mime4j.codec.DecodeMonitor;
import org.apache.james.mime4j.dom.Header;
import org.apache.james.mime4j.field.DefaultFieldParser;
import org.apache.james.mime4j.message.DefaultMessageWriter;
import org.apache.james.mime4j.message.HeaderImpl;
import org.apache.james.mime4j.stream.Field;
import org.apache.james.mime4j.stream.RawField;
import org.apache.james.mime4j.stream.RawFieldParser;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Assert;
import org.junit.Test;

public class HeaderImplTest {

    public static final String SUBJECT = "Subject: test";

    public static final String TO = "To: anyuser <any@user>";

    @Test
    public void testHeader() throws Exception {
        Header header = new HeaderImpl();
        header.addField(DefaultFieldParser.parse(SUBJECT));
        header.addField(DefaultFieldParser.parse(TO));

        Assert.assertNotNull("Subject found", header.getField("Subject"));
        Assert.assertNotNull("To found", header.getField("To"));

        Assert.assertEquals("Headers equals", SUBJECT + "\r\n" + TO + "\r\n", header
                .toString());
    }

    private static final String SWISS_GERMAN_HELLO = "Gr\374ezi_z\344m\344";

    @Test
    public void testWriteSpecialCharacters() throws Exception {
        String hello = SWISS_GERMAN_HELLO;
        Header header = new HeaderImpl();
        byte[] utf8bytes = ("Hello: " + hello).getBytes(StandardCharsets.UTF_8);
        ByteArrayBuffer raw = new ByteArrayBuffer(utf8bytes, true);
        header.addField(DefaultFieldParser.parse(raw, DecodeMonitor.SILENT));

        Field field = header.getField("Hello");
        Assert.assertNotNull(field);
        // field.getBody is already a 7 bit ASCII string, after MIME4J-151
        // assertEquals(hello, field.getBody());
        Assert.assertEquals(SWISS_GERMAN_HELLO, field.getBody());

        ByteArrayOutputStream outstream = new ByteArrayOutputStream();

        DefaultMessageWriter writer = new DefaultMessageWriter();
        writer.writeHeader(header, outstream);
        byte[] b = outstream.toByteArray();
        ByteArrayBuffer buf = new ByteArrayBuffer(b.length);
        buf.append(b, 0, b.length);
        String s = ContentUtil.decode(StandardCharsets.UTF_8, buf);

        Assert.assertEquals("Hello: " + SWISS_GERMAN_HELLO + "\r\n\r\n", s);
    }

    @Test
    public void testRemoveFields() throws Exception {
        Header header = new HeaderImpl();
        header.addField(DefaultFieldParser.parse("Received: from foo by bar for james"));
        header.addField(DefaultFieldParser.parse("Content-type: text/plain; charset=US-ASCII"));
        header.addField(DefaultFieldParser.parse("ReCeIvEd: from bar by foo for james"));

        Assert.assertEquals(3, header.getFields().size());
        Assert.assertEquals(2, header.getFields("received").size());
        Assert.assertEquals(1, header.getFields("Content-Type").size());

        Assert.assertEquals(2, header.removeFields("rEcEiVeD"));

        Assert.assertEquals(1, header.getFields().size());
        Assert.assertEquals(0, header.getFields("received").size());
        Assert.assertEquals(1, header.getFields("Content-Type").size());

        Assert.assertEquals("Content-type", header.getFields().get(0).getName());
    }

    @Test
    public void testRemoveNonExistantField() throws Exception {
        Header header = new HeaderImpl();
        header.addField(DefaultFieldParser.parse("Received: from foo by bar for james"));
        header.addField(DefaultFieldParser.parse("Content-type: text/plain; charset=US-ASCII"));
        header.addField(DefaultFieldParser.parse("ReCeIvEd: from bar by foo for james"));

        Assert.assertEquals(0, header.removeFields("noSuchField"));

        Assert.assertEquals(3, header.getFields().size());
        Assert.assertEquals(2, header.getFields("received").size());
        Assert.assertEquals(1, header.getFields("Content-Type").size());
    }

    @Test
    public void testSetField() throws Exception {
        Header header = new HeaderImpl();
        header.addField(DefaultFieldParser.parse("From: mime4j@james.apache.org"));
        header.addField(DefaultFieldParser.parse("Received: from foo by bar for james"));
        header.addField(DefaultFieldParser.parse("Content-type: text/plain; charset=US-ASCII"));
        header.addField(DefaultFieldParser.parse("ReCeIvEd: from bar by foo for james"));

        header.setField(DefaultFieldParser.parse("received: from nobody by noone for james"));

        Assert.assertEquals(3, header.getFields().size());
        Assert.assertEquals(1, header.getFields("received").size());

        Assert.assertEquals("From", header.getFields().get(0).getName());
        Assert.assertEquals("received", header.getFields().get(1).getName());
        Assert.assertEquals("Content-type", header.getFields().get(2).getName());
    }

    @Test
    public void testSetNonExistantField() throws Exception {
        Header header = new HeaderImpl();
        header.addField(DefaultFieldParser.parse("Received: from foo by bar for james"));
        header.addField(DefaultFieldParser.parse("Content-type: text/plain; charset=US-ASCII"));
        header.addField(DefaultFieldParser.parse("ReCeIvEd: from bar by foo for james"));

        header.setField(DefaultFieldParser.parse("Message-ID: <msg9901@apache.org>"));

        Assert.assertEquals(4, header.getFields().size());
        Assert.assertEquals(1, header.getFields("message-id").size());

        Assert.assertEquals("Message-ID", header.getFields().get(3).getName());
    }

    @Test
    public void removeFieldsShouldKeepListAndIndexConsistent() throws Exception {
        Header header = new HeaderImpl();
        header.addField(parsed("MIME-Version", "1.0"));
        header.addField(parsed("MIME-Verſion", "1.0"));

        Assert.assertEquals(1, header.removeFields("MIME-Version"));

        Assert.assertEquals(1, header.getFields().size());
        Assert.assertEquals("MIME-Verſion", header.getFields().get(0).getName());
        Assert.assertNotNull(header.getField("MIME-Verſion"));
    }

    @Test
    public void setFieldShouldKeepListAndIndexConsistent() throws Exception {
        Header header = new HeaderImpl();
        header.addField(parsed("Content-tranſfer-encoding", "7bit"));
        header.addField(parsed("Content-transfer-encoding", "7bit"));

        header.setField(parsed("Content-transfer-encoding", "base64"));

        Assert.assertEquals(2, header.getFields().size());
        Assert.assertEquals("7bit", header.getField("Content-tranſfer-encoding").getBody());
        Assert.assertEquals("base64", header.getField("Content-transfer-encoding").getBody());
    }

    @Test
    public void setFieldShouldNotThrowWhenLowerCasedNamesCollide() throws Exception {
        Header header = new HeaderImpl();
        header.addField(parsed("i̇", "v0"));
        Field replacement = parsed("İ", "v1");

        header.setField(replacement);

        Assert.assertEquals(Collections.singletonList(replacement), header.getFields());
    }

    /** A field read from a message: its name is not checked as one built by the application */
    private static Field parsed(String name, String body) throws Exception {
        return RawFieldParser.DEFAULT.parseField(ContentUtil.encode(name + ": " + body));
    }

    @Test
    public void addSetAndRemoveShouldKeepTheOrderAndTheIndex() throws Exception {
        java.util.Random random = new java.util.Random(3);
        for (int i = 0; i < 2000; i++) {
            Header header = new HeaderImpl();
            List<Field> model = new java.util.ArrayList<>();
            for (int step = 0; step < 12; step++) {
                String name = new String[] {"A", "a", "B", "C"}[random.nextInt(4)];
                Field field = model.isEmpty() || random.nextInt(5) > 0
                    ? new RawField(name, "v" + step)
                    : model.get(random.nextInt(model.size()));
                String key = field.getNameLowerCase();
                int operation = random.nextInt(4);
                if (operation < 2) {
                    header.addField(field);
                    model.add(field);
                } else if (operation == 2) {
                    int first = -1;
                    for (int f = 0; f < model.size() && first < 0; f++) {
                        first = model.get(f).getNameLowerCase().equals(key) ? f : -1;
                    }
                    model.removeIf(f -> f.getNameLowerCase().equals(key));
                    model.add(first < 0 ? model.size() : first, field);
                    header.setField(field);
                } else {
                    int before = model.size();
                    model.removeIf(f -> f.getNameLowerCase().equals(key));
                    Assert.assertEquals(before - model.size(), header.removeFields(field.getName()));
                }
                Assert.assertEquals(model, header.getFields());
                for (String each : new String[] {"a", "b", "c"}) {
                    List<Field> named = new java.util.ArrayList<>(model);
                    named.removeIf(f -> !f.getNameLowerCase().equals(each));
                    Assert.assertEquals(named, header.getFields(each));
                    Assert.assertEquals(!named.isEmpty(), header.getFieldsAsMap().containsKey(each));
                }
            }
        }
    }

    @Test
    public void theFieldsOfANameShouldFollowTheHeader() throws Exception {
        Header header = new HeaderImpl();
        header.addField(new RawField("Received", "1"));
        List<Field> received = header.getFields("Received");
        header.addField(new RawField("Received", "2"));
        Assert.assertEquals(2, received.size());
        header.setField(new RawField("Received", "3"));
        Assert.assertEquals(1, received.size());
        Assert.assertEquals("3", received.get(0).getBody());
    }

    @Test
    public void aFieldMayBeRemovedWhileTheLastOneIsVisited() throws Exception {
        Header header = new HeaderImpl();
        for (String name : new String[] {"From", "To", "Bcc"}) {
            header.addField(new RawField(name, "a@b.c"));
        }
        for (Field field : header) {
            if (field.getName().equals("Bcc")) {
                header.removeFields("Bcc");
            }
        }
        header.addField(new RawField("Bcc", "a@b.c"));
        header.getFields().forEach(field -> {
            if (field.getName().equals("Bcc")) {
                header.removeFields("Bcc");
            }
        });
        Assert.assertEquals(2, header.getFields().size());
    }
}
