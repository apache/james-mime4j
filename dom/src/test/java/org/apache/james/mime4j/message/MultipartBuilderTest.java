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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.apache.james.mime4j.Charsets;
import org.apache.james.mime4j.dom.BinaryBody;
import org.apache.james.mime4j.dom.Entity;
import org.apache.james.mime4j.dom.Header;
import org.apache.james.mime4j.dom.Message;
import org.apache.james.mime4j.dom.Multipart;
import org.apache.james.mime4j.dom.TextBody;
import org.apache.james.mime4j.dom.field.ContentDispositionField;
import org.apache.james.mime4j.dom.field.ContentTransferEncodingField;
import org.apache.james.mime4j.dom.field.ContentTypeField;
import org.apache.james.mime4j.stream.Field;
import org.apache.james.mime4j.stream.NameValuePair;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

public class MultipartBuilderTest {

    @Test
    public void testDefaults() {
        MultipartBuilder builder = MultipartBuilder.create();

        Assert.assertEquals("alternative", builder.getSubType());
        Assert.assertNull(builder.getPreamble());
        Assert.assertNull(builder.getEpilogue());
        Assert.assertEquals(0, builder.getCount());
    }

    @Test
    public void testBasis() {
        MultipartBuilder builder = MultipartBuilder.create("stuff");
        builder.setPreamble("Hello");
        builder.setEpilogue("Bye");

        Assert.assertEquals("stuff", builder.getSubType());
        Assert.assertEquals("Hello", builder.getPreamble());
        Assert.assertEquals("Bye", builder.getEpilogue());

        TextBody body1 = BasicBodyFactory.INSTANCE.textBody("test");
        final BodyPart bodyPart1 = new BodyPart();
        bodyPart1.setBody(body1);
        BinaryBody body2 = BasicBodyFactory.INSTANCE.binaryBody(new byte[]{1, 2, 3});
        final BodyPart bodyPart2 = new BodyPart();
        bodyPart2.setBody(body2);

        builder.addBodyPart(bodyPart1);
        builder.addBodyPart(bodyPart2, 0);

        Assert.assertEquals(2, builder.getCount());
        Assert.assertEquals(Arrays.asList(bodyPart2, bodyPart1), builder.getBodyParts());

        TextBody body3 = BasicBodyFactory.INSTANCE.textBody("test");
        final BodyPart bodyPart3 = new BodyPart();
        bodyPart3.setBody(body3);

        try {
            builder.addBodyPart(bodyPart3, 5);
            Assert.fail("IndexOutOfBoundsException expected");
        } catch (IndexOutOfBoundsException expected) {
        }
        try {
            builder.replaceBodyPart(bodyPart3, 5);
            Assert.fail("IndexOutOfBoundsException expected");
        } catch (IndexOutOfBoundsException expected) {
        }
        builder.replaceBodyPart(bodyPart3, 1);
        builder.removeBodyPart(0);

        Assert.assertEquals(1, builder.getCount());
        Assert.assertEquals(Arrays.asList(bodyPart3), builder.getBodyParts());
    }

    @Test
    public void testAddCustomPart() throws Exception {
        MultipartBuilder builder = MultipartBuilder.create();

        BodyFactory bodyFactory = Mockito.spy(new BasicBodyFactory());
        builder.use(bodyFactory);

        builder.addTextPart("stuff1", Charsets.UTF_8);
        builder.addTextPart("stuff2", null);
        builder.addBinaryPart(new byte[]{1, 2, 3}, "some/stuff");
        builder.addBinaryPart(new byte[] {1,2,3}, null);
        builder.addTextPart("stuff3", Charsets.US_ASCII);

        Assert.assertEquals(5, builder.getCount());
        List<Entity> bodyParts = builder.getBodyParts();
        Assert.assertNotNull(bodyParts);
        Assert.assertEquals(5, bodyParts.size());

        Entity entity1 = bodyParts.get(0);
        ContentTypeField ct1 = entity1.getHeader().getField("Content-Type", ContentTypeField.class);
        Assert.assertEquals("text/plain", ct1.getMimeType());
        Assert.assertEquals("UTF-8", ct1.getCharset());
        ContentTransferEncodingField te1 = entity1.getHeader().getField("Content-Transfer-Encoding", ContentTransferEncodingField.class);
        Assert.assertEquals("quoted-printable", te1.getEncoding());

        Entity entity2 = bodyParts.get(1);
        ContentTypeField ct2 = entity2.getHeader().getField("Content-Type", ContentTypeField.class);
        Assert.assertEquals("text/plain", ct2.getMimeType());
        Assert.assertEquals("ISO-8859-1", ct2.getCharset());
        ContentTransferEncodingField te2 = entity2.getHeader().getField("Content-Transfer-Encoding", ContentTransferEncodingField.class);
        Assert.assertEquals("quoted-printable", te2.getEncoding());

        Entity entity3 = bodyParts.get(2);
        ContentTypeField ct3 = entity3.getHeader().getField("Content-Type", ContentTypeField.class);
        Assert.assertEquals("some/stuff", ct3.getMimeType());
        Assert.assertEquals(null, ct3.getCharset());
        ContentTransferEncodingField te3 = entity3.getHeader().getField("Content-Transfer-Encoding", ContentTransferEncodingField.class);
        Assert.assertEquals("base64", te3.getEncoding());

        Entity entity4 = bodyParts.get(3);
        ContentTypeField ct4 = entity4.getHeader().getField("Content-Type", ContentTypeField.class);
        Assert.assertEquals("application/octet-stream", ct4.getMimeType());
        Assert.assertEquals(null, ct4.getCharset());
        ContentTransferEncodingField te4 = entity4.getHeader().getField("Content-Transfer-Encoding", ContentTransferEncodingField.class);
        Assert.assertEquals("base64", te4.getEncoding());

        Entity entity5 = bodyParts.get(4);
        ContentTypeField ct5 = entity5.getHeader().getField("Content-Type", ContentTypeField.class);
        Assert.assertEquals("text/plain", ct5.getMimeType());
        Assert.assertEquals("US-ASCII", ct5.getCharset());
        ContentTransferEncodingField te5 = entity5.getHeader().getField("Content-Transfer-Encoding", ContentTransferEncodingField.class);
        Assert.assertEquals("7bit", te5.getEncoding());

        Mockito.verify(bodyFactory, Mockito.times(1)).textBody(
                Mockito.<InputStream>any(), Mockito.eq("UTF-8"));
        Mockito.verify(bodyFactory, Mockito.times(1)).textBody(
                Mockito.<InputStream>any(), Mockito.eq("ISO-8859-1"));
        Mockito.verify(bodyFactory, Mockito.times(1)).textBody(
                Mockito.<InputStream>any(), Mockito.eq("US-ASCII"));
        Mockito.verify(bodyFactory, Mockito.times(2)).binaryBody(Mockito.<InputStream>any());
    }

    @Test
    public void testCopy() throws Exception {
        MultipartBuilder builder1 = MultipartBuilder.create("stuff");
        builder1.setPreamble("Hello");
        builder1.setEpilogue("Bye");
        builder1.addTextPart("stuff1", Charsets.UTF_8);
        builder1.addBinaryPart(new byte[]{1, 2, 3}, "some/stuff");

        Multipart multipart = builder1.build();

        MultipartBuilder builder2 = MultipartBuilder.createCopy(multipart);
        Assert.assertEquals("stuff", builder2.getSubType());
        Assert.assertEquals("Hello", builder2.getPreamble());
        Assert.assertEquals("Bye", builder2.getEpilogue());
        Assert.assertEquals(2, builder2.getCount());

        List<Entity> bodyParts = builder2.getBodyParts();

        Assert.assertNotNull(bodyParts);
        Assert.assertEquals(2, bodyParts.size());

        Entity entity1 = bodyParts.get(0);
        Assert.assertNotNull(entity1);
        Header header1 = entity1.getHeader();
        Assert.assertNotNull(header1);
        List<Field> fields1 = header1.getFields();
        Assert.assertNotNull(fields1);
        Assert.assertEquals(2, fields1.size());
        ContentTypeField ct1 = header1.getField("Content-Type", ContentTypeField.class);
        Assert.assertEquals("text/plain", ct1.getMimeType());
        Assert.assertEquals("UTF-8", ct1.getCharset());
        ContentTransferEncodingField te1 = header1.getField("Content-Transfer-Encoding", ContentTransferEncodingField.class);
        Assert.assertEquals("quoted-printable", te1.getEncoding());

        Entity entity2 = bodyParts.get(1);
        Assert.assertNotNull(entity2);
        Header header2 = entity2.getHeader();
        Assert.assertNotNull(header2);
        List<Field> fields2 = header2.getFields();
        Assert.assertNotNull(fields2);
        Assert.assertEquals(2, fields2.size());
        ContentTypeField ct2 = header2.getField("Content-Type", ContentTypeField.class);
        Assert.assertEquals("some/stuff", ct2.getMimeType());
        Assert.assertEquals(null, ct2.getCharset());
        ContentTransferEncodingField te2 = entity2.getHeader().getField("Content-Transfer-Encoding", ContentTransferEncodingField.class);
        Assert.assertEquals("base64", te2.getEncoding());
    }

    @Test
    public void nonAsciiPreambleAndEpilogueShouldReadBackAfterWriting() throws Exception {
        Multipart multipart = MultipartBuilder.create("mixed")
            .setPreamble("préambule 😀")
            .setEpilogue("épilogue")
            .addTextPart("body", StandardCharsets.UTF_8)
            .build();
        Message message = Message.Builder.of().setBody(multipart).build();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new DefaultMessageWriter().writeMessage(message, out);

        Message parsed = new DefaultMessageBuilder().parseMessage(new ByteArrayInputStream(out.toByteArray()));

        Multipart parsedMultipart = (Multipart) parsed.getBody();
        Assert.assertEquals("préambule 😀", parsedMultipart.getPreamble());
        Assert.assertEquals("épilogue", parsedMultipart.getEpilogue());
    }

    @Test
    public void embeddedMessageOfADigestPartWithoutBoundaryShouldDefaultToTextPlain() throws Exception {
        String message = "Content-Type: multipart/digest; boundary=b\r\n\r\n"
            + "--b\r\nContent-Type: multipart/digest\r\n\r\n"
            + "Subject: inner\r\n\r\nhello\r\n--b--\r\n";

        Message parsed = new DefaultMessageBuilder().parseMessage(new ByteArrayInputStream(message.getBytes(StandardCharsets.US_ASCII)));

        Entity part = ((Multipart) parsed.getBody()).getBodyParts().get(0);
        Message embedded = (Message) part.getBody();
        Assert.assertEquals("inner", embedded.getSubject());
        Assert.assertTrue(embedded.getBody() instanceof TextBody);
        Assert.assertEquals("message/rfc822", part.getMimeType());
        Assert.assertEquals("text/plain", embedded.getMimeType());
    }

    @Test
    public void longContentTypeParameterShouldBeRejected() {
        String value = repeat("a", 1100);
        MultipartBuilder multipart = MultipartBuilder.create("report")
            .addContentTypeParameter(new NameValuePair("report-type", value));

        Assert.assertThrows(IllegalArgumentException.class,
            () -> Message.Builder.of().setBody(multipart.build()));
    }

    @Test
    public void longFilenameIsWrittenWithinTheLineLimit() throws Exception {
        assertLongFilenameRoundTrips(repeat("a", 1100));
    }

    @Test
    public void longNonAsciiFilenameIsWrittenWithinTheLineLimit() throws Exception {
        assertLongFilenameRoundTrips(repeat("\u00e9", 600));
    }

    private void assertLongFilenameRoundTrips(String filename) throws Exception {
        Message message = Message.Builder.of()
            .setBody(MultipartBuilder.create("mixed")
                .addBodyPart(BodyPartBuilder.create()
                    .setBody("body", StandardCharsets.UTF_8)
                    .setContentDisposition("attachment", filename))
                .build())
            .build();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new DefaultMessageWriter().writeMessage(message, out);

        for (String line : new String(out.toByteArray(), StandardCharsets.ISO_8859_1).split("\r\n")) {
            Assert.assertTrue(line, line.length() <= 998);
        }
        Message parsed = new DefaultMessageBuilder().parseMessage(new ByteArrayInputStream(out.toByteArray()));
        Entity part = ((Multipart) parsed.getBody()).getBodyParts().get(0);
        Assert.assertEquals(filename,
            ((ContentDispositionField) part.getHeader().getField("Content-Disposition")).getFilename());
    }

    private static String repeat(String s, int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    @Test
    public void textThatItsCharsetCannotEncodeShouldTakeUtf8AndItsLabel() throws Exception {
        Message built = Message.Builder.of().setBody("caf\u00e9", "plain", StandardCharsets.US_ASCII).build();
        assertThat(((ContentTypeField) built.getHeader().getField("Content-Type")).getCharset()).isEqualTo("UTF-8");
        assertThat(readText(writeAndParse(built))).isEqualTo("caf\u00e9");

        Message part = Message.Builder.of()
            .setBody(MultipartBuilder.create("mixed").addTextPart("\u20ac", StandardCharsets.ISO_8859_1).build())
            .build();
        Entity parsedPart = ((Multipart) writeAndParse(part).getBody()).getBodyParts().get(0);
        assertThat(((ContentTypeField) parsedPart.getHeader().getField("Content-Type")).getCharset()).isEqualTo("UTF-8");
        assertThat(readText(parsedPart)).isEqualTo("\u20ac");

        assertThat(BodyPartBuilder.create().setBody("caf\u00e9", "plain", StandardCharsets.US_ASCII)
            .build().getCharset()).isEqualTo("UTF-8");
        assertThat(BasicBodyFactory.INSTANCE.textBody("caf\u00e9", StandardCharsets.US_ASCII).getMimeCharset()).isEqualTo("UTF-8");
        assertThat(BasicBodyFactory.INSTANCE.textBody("caf\u00e9", "US-ASCII").getMimeCharset()).isEqualTo("UTF-8");
        assertThat(SingleBodyBuilder.create().setText("caf\u00e9").setCharset(StandardCharsets.US_ASCII)
            .buildText().getMimeCharset()).isEqualTo("UTF-8");
    }

    @Test
    public void textThatItsCharsetCanEncodeShouldKeepThatCharset() throws Exception {
        assertThat(BasicBodyFactory.INSTANCE.textBody("caf\u00e9", StandardCharsets.ISO_8859_1).getMimeCharset()).isEqualTo("ISO-8859-1");
        assertThat(BasicBodyFactory.INSTANCE.textBody("cafe", StandardCharsets.US_ASCII).getMimeCharset()).isEqualTo("US-ASCII");
    }

    @Test
    public void textOfAReceivedPartShouldBeReusableWithTheCharsetOfThatPart() throws Exception {
        byte[] raw = ("Content-Type: text/plain; charset=US-ASCII\r\n"
            + "Content-Transfer-Encoding: 8bit\r\n\r\ncaf\u00e9").getBytes(StandardCharsets.ISO_8859_1);
        Message message = new DefaultMessageBuilder().parseMessage(new ByteArrayInputStream(raw));
        TextBody received = (TextBody) message.getBody();
        String text = readText(message);

        TextBody rebuilt = SingleBodyBuilder.create().setText(text).setCharset(received.getCharset()).buildText();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        rebuilt.writeTo(out);
        assertThat(new String(out.toByteArray(), rebuilt.getCharset())).isEqualTo(text);
    }

    @Test
    public void textBodyWithALoneSurrogateShouldTakeUtf8AndWriteItAsAQuestionMark() throws Exception {
        // No charset encodes a lone surrogate, and received text can hold one (a surrogate code
        // point of a UTF-32 part): it is written as '?', not rejected
        Message message = Message.Builder.of().setBody("a\ud83d", "plain", StandardCharsets.UTF_8).build();
        Entity part = MultipartBuilder.create("mixed").addTextPart("a\ud83d", null).build().getBodyParts().get(0);
        for (Entity entity : Arrays.asList(message, part)) {
            assertThat(entity.getCharset()).isEqualToIgnoringCase("UTF-8");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ((TextBody) entity.getBody()).writeTo(out);
            assertThat(new String(out.toByteArray(), StandardCharsets.UTF_8)).isEqualTo("a?");
        }
    }

    @Test
    public void textWithoutACharsetShouldTakeOneThatCarriesIt() throws Exception {
        Message part = Message.Builder.of()
            .setBody(MultipartBuilder.create("mixed").addTextPart("\u20ac", null).build())
            .build();
        assertThat(readText(((Multipart) writeAndParse(part).getBody()).getBodyParts().get(0))).isEqualTo("\u20ac");

        Message message = Message.Builder.of().setBody("caf\u00e9", "plain", null).build();
        assertThat(readText(writeAndParse(message))).isEqualTo("caf\u00e9");

        assertThat(BasicBodyFactory.INSTANCE.textBody("caf\u00e9").getMimeCharset()).isEqualTo("UTF-8");
        assertThat(BasicBodyFactory.INSTANCE.textBody("cafe").getMimeCharset()).isEqualTo("US-ASCII");
        assertThat(SingleBodyBuilder.create().setText("caf\u00e9").buildText().getMimeCharset()).isEqualTo("UTF-8");
        // What the default charset carries keeps its label
        assertThat(((ContentTypeField) ((Multipart) Message.Builder.of()
                .setBody(MultipartBuilder.create("mixed").addTextPart("caf\u00e9", null).build()).build().getBody())
            .getBodyParts().get(0).getHeader().getField("Content-Type")).getCharset()).isEqualTo("ISO-8859-1");
    }

    @Test
    public void callerBoundaryParameterShouldNotReplaceTheUniqueBoundary() throws Exception {
        Multipart inner = MultipartBuilder.create("mixed")
            .addContentTypeParameter(new NameValuePair("boundary", ""))
            .addBinaryPart(new byte[0], "application/octet-stream")
            .build();
        Multipart outer = MultipartBuilder.create("mixed")
            .addContentTypeParameter(new NameValuePair("boundary", ""))
            .addBodyPart(BodyPartBuilder.create().setBody(inner))
            .addBinaryPart(new byte[0], "application/octet-stream")
            .build();

        Multipart parsed = (Multipart) writeAndParse(Message.Builder.of().setBody(outer).build()).getBody();

        assertThat(parsed.getCount()).isEqualTo(2);
        assertThat(parsed.getEpilogue()).isNullOrEmpty();
        assertThat(((Multipart) parsed.getBodyParts().get(0).getBody()).getCount()).isEqualTo(1);
    }

    @Test
    public void contentTypeShouldHoldOnlyTheUniqueBoundary() {
        Message message = Message.Builder.of()
            .setBody(MultipartBuilder.create("report")
                .addContentTypeParameter(new NameValuePair("BOUNDARY", "caller"))
                .addContentTypeParameter(new NameValuePair("report-type", "disposition-notification"))
                .build())
            .build();

        ContentTypeField field = (ContentTypeField) message.getHeader().getField("Content-Type");
        assertThat(field.getBoundary()).startsWith("-=Part.");
        assertThat(field.getParameter("report-type")).isEqualTo("disposition-notification");
        assertThat(field.getBody()).doesNotContain("caller").containsOnlyOnce("boundary=");
    }

    private static Message writeAndParse(Message message) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new DefaultMessageWriter().writeMessage(message, out);
        return new DefaultMessageBuilder().parseMessage(new ByteArrayInputStream(out.toByteArray()));
    }

    private static String readText(Entity entity) throws Exception {
        StringBuilder read = new StringBuilder();
        try (Reader reader = ((TextBody) entity.getBody()).getReader()) {
            for (int c = reader.read(); c != -1; c = reader.read()) {
                read.append((char) c);
            }
        }
        return read.toString();
    }
}
