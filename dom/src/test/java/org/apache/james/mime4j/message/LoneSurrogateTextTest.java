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

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.apache.james.mime4j.dom.Entity;
import org.apache.james.mime4j.dom.Message;
import org.apache.james.mime4j.dom.Multipart;
import org.apache.james.mime4j.dom.TextBody;
import org.junit.Test;

/**
 * A received part can give text holding a lone surrogate: the JDK UTF-32 decoder returns one for
 * a surrogate code point. The builders encode such text: no charset encodes the lone surrogate,
 * so the text takes UTF-8, which writes it as '?'.
 */
public class LoneSurrogateTextTest {

    private static final Charset UTF_32 = Charset.forName("UTF-32");
    private static final String TEXT = "\uD800\r\n-- footer";

    private static String written(TextBody body) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        body.writeTo(out);
        return out.toString(body.getMimeCharset());
    }

    private static void assertReencoded(Entity entity) throws Exception {
        TextBody body = (TextBody) entity.getBody();
        assertThat(body.getMimeCharset()).isEqualToIgnoringCase("UTF-8");
        assertThat(entity.getCharset()).isEqualToIgnoringCase("UTF-8");
        assertThat(written(body)).isEqualTo("?\r\n-- footer");
    }

    @Test
    public void reencodingTheTextOfAUtf32PartWithASurrogateCodePointShouldNotThrow() throws Exception {
        String raw = "MIME-Version: 1.0\r\n"
            + "Content-Type: text/plain; charset=UTF-32\r\n"
            + "Content-Transfer-Encoding: base64\r\n"
            + "\r\n"
            + "AADYAA==";
        Message message = new DefaultMessageBuilder()
            .parseMessage(new ByteArrayInputStream(raw.getBytes(StandardCharsets.US_ASCII)));
        TextBody body = (TextBody) message.getBody();
        String text = new BufferedReader(body.getReader()).readLine();
        assertThat(text).isEqualTo("\uD800");

        TextBody rebuilt = SingleBodyBuilder.create()
            .setText(text + "\r\n-- footer")
            .setCharset(body.getCharset())
            .buildText();

        assertThat(rebuilt.getMimeCharset()).isEqualToIgnoringCase("UTF-8");
        assertThat(written(rebuilt)).isEqualTo("?\r\n-- footer");
    }

    @Test
    public void bodyPartBuilderShouldEncodeALoneSurrogate() throws Exception {
        assertReencoded(BodyPartBuilder.create().setBody(TEXT, "plain", UTF_32).build());
    }

    @Test
    public void multipartBuilderShouldEncodeALoneSurrogate() throws Exception {
        Multipart multipart = MultipartBuilder.create("mixed").addTextPart(TEXT, UTF_32).build();
        assertReencoded(multipart.getBodyParts().get(0));
    }

    @Test
    public void messageBuilderShouldEncodeALoneSurrogate() throws Exception {
        assertReencoded(Message.Builder.of().setBody(TEXT, "plain", UTF_32).build());
    }

    @Test
    public void basicBodyFactoryShouldEncodeALoneSurrogate() throws Exception {
        BasicBodyFactory factory = new BasicBodyFactory();
        for (TextBody body : new TextBody[] {
                factory.textBody(TEXT, "UTF-32"), factory.textBody(TEXT, UTF_32), factory.textBody(TEXT)}) {
            assertThat(body.getMimeCharset()).isEqualToIgnoringCase("UTF-8");
            assertThat(written(body)).isEqualTo("?\r\n-- footer");
        }
    }
}
