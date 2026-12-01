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
package org.apache.james.mime4j.utils.search;

import com.google.common.collect.Lists;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class MessageMatcherTest {

    @Test
    public void isFoundInShouldBeAbleToLocateTextFragments() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("as attachment !"))
            .caseInsensitive(true)
            .includeHeaders(false)
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isTrue();
    }

    @Test
    public void isFoundInShouldReturnFalseWhenTextIsAbsent() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("Not in the mail"))
            .caseInsensitive(true)
            .includeHeaders(false)
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isFalse();
    }

    @Test
    public void isFoundInShouldReturnFalseWhenSearchingHeaderTextOutsideHeaders() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("message/rfc822"))
            .caseInsensitive(true)
            .includeHeaders(false)
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isFalse();
    }

    @Test
    public void isFoundInShouldReturnFalseWhenSearchingTextLocatedInOtherMimeParts() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("as attachment !"))
            .caseInsensitive(true)
            .includeHeaders(false)
            .contentTypes(Lists.newArrayList("invalid"))
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isFalse();
    }

    @Test
    public void isFoundInShouldReturnTrueWhenSearchingTextLocatedInSpecifiedMimePart() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("as attachment !"))
            .caseInsensitive(true)
            .includeHeaders(false)
            .contentTypes(Lists.newArrayList("text/plain"))
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isTrue();
    }

    @Test
    public void isFoundInShouldBeAbleToRecognizedMimeTypes() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList(""))
            .caseInsensitive(true)
            .includeHeaders(false)
            .contentTypes(Lists.newArrayList("text/plain"))
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isTrue();
    }

    @Test
    public void isFoundInShouldNotBeAffectedByInvalidMimeTypes() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("as attachment !"))
            .caseInsensitive(true)
            .includeHeaders(false)
            .contentTypes(Lists.newArrayList("text/plain", "invalid"))
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isTrue();
    }

    @Test
    public void caseSensitivenessShouldBeTakenIntoAccountWhenTurnedOn() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("as aTtAchment !"))
            .caseInsensitive(true)
            .includeHeaders(false)
            .contentTypes(Lists.newArrayList("text/plain", "invalid"))
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isTrue();
    }

    @Test
    public void caseSensitivenessShouldBeIgnoredWhenTurnedOff() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("as aTtAchment !"))
            .caseInsensitive(false)
            .includeHeaders(false)
            .contentTypes(Lists.newArrayList("text/plain", "invalid"))
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isFalse();
    }

    @Test
    public void headerShouldBeMatchedWhenHeaderMatchingIsTurnedOn() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("message/rfc822"))
            .caseInsensitive(true)
            .includeHeaders(true)
            .contentTypes(Lists.<String>newArrayList())
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isTrue();
    }

    @Test
    public void headerShouldBeMatchedWhenIgnoringMime() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("message/rfc822"))
            .ignoringMime(true)
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isTrue();
    }

    @Test
    public void isFoundInIgnoringMimeShouldIgnoreMimeStructure() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("ail signature )\n\n--------------0004"))
            .ignoringMime(true)
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isTrue();
    }

    @Test
    public void isFoundInIgnoringMimeShouldReturnFalseOnNonContainedText() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("invalid"))
            .ignoringMime(true)
            .build();
        assertThat(messageMatcher.messageMatches(getResourceStream("sampleMail.msg"))).isFalse();
    }

    @Test
    public void isFoundInShouldFindTextEndingTheInput() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("b"))
            .ignoringMime(true)
            .build();
        assertThat(messageMatcher.messageMatches(stream("b"))).isTrue();
    }

    @Test
    public void isFoundInShouldFindTextWhosePrefixOverlapsItself() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("aab"))
            .ignoringMime(true)
            .build();
        assertThat(messageMatcher.messageMatches(stream("xaaabx"))).isTrue();
    }

    @Test
    public void isFoundInShouldFindTextEndingAMimeBody() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("abab"))
            .includeHeaders(true)
            .build();
        assertThat(messageMatcher.messageMatches(stream("Subject: x\r\n\r\nababab"))).isTrue();
    }

    @Test
    public void isFoundInShouldNotMatchAcrossHeaderFields() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("ab"))
            .includeHeaders(true)
            .build();
        assertThat(messageMatcher.messageMatches(stream("X-A: a\r\nX-B: b\r\n\r\nbody"))).isFalse();
    }

    @Test
    public void severalTextsShouldAllBeSearchedIgnoringMime() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("first", "second"))
            .ignoringMime(true)
            .build();
        assertThat(messageMatcher.messageMatches(stream("the first and the second"))).isTrue();
    }

    @Test
    public void severalTextsShouldAllBeSearchedInMimeParts() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("second", "first"))
            .includeHeaders(true)
            .build();
        assertThat(messageMatcher.messageMatches(stream("Subject: first\r\n\r\nsecond"))).isTrue();
    }

    @Test
    public void severalTextsShouldNotMatchWhenOneIsAbsent() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("first", "third"))
            .ignoringMime(true)
            .build();
        assertThat(messageMatcher.messageMatches(stream("the first and the second"))).isFalse();
    }

    @Test
    public void bodyWithAnUnknownCharsetShouldStillBeSearched() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("aB"))
            .build();
        assertThat(messageMatcher.messageMatches(stream("Content-Type: text/plain; charset=x-unknown\r\n\r\naB"))).isTrue();
    }

    @Test
    public void bodyWithAnUnknownCharsetShouldNotStopTheSearchOfTheOtherParts() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("needle"))
            .build();
        assertThat(messageMatcher.messageMatches(stream("Content-Type: multipart/mixed; boundary=b\r\n\r\n"
            + "--b\r\nContent-Type: text/plain; charset=\"UC\"64\r\n\r\nother\r\n"
            + "--b\r\nContent-Type: text/plain\r\n\r\nneedle\r\n"
            + "--b--\r\n"))).isTrue();
    }

    private InputStream stream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.US_ASCII));
    }

    private InputStream getResourceStream(String resourceName) {
        return ClassLoader.getSystemClassLoader().getResourceAsStream(resourceName);
    }


    private static InputStream messageWithAHugeHeaderField(String header, String body) {
        StringBuilder sb = new StringBuilder("Subject: test\r\nX-A: ");
        for (int i = 0; i < 2 * 1024 * 1024; i++) {
            sb.append('a');
        }
        sb.append("\r\n").append(header).append("\r\n").append(body);
        return new ByteArrayInputStream(sb.toString().getBytes(StandardCharsets.US_ASCII));
    }

    @Test(timeout = 10000)
    public void hugeHeaderFieldShouldEndTheSearchWithoutAMatch() throws Exception {
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("needle"))
            .caseInsensitive(true)
            .includeHeaders(true)
            .build();
        assertThat(messageMatcher.messageMatches(messageWithAHugeHeaderField("X-B: needle", "needle"))).isFalse();
    }

    @Test
    public void headerFieldUnderThePermissiveLimitShouldStillBeSearched() throws Exception {
        StringBuilder sb = new StringBuilder("Subject: test\r\nX-A: ");
        for (int i = 0; i < 60 * 1024; i++) {
            sb.append('a');
        }
        sb.append(" needle\r\n\r\nbody");
        MessageMatcher messageMatcher = MessageMatcher.builder()
            .searchContents(Lists.<CharSequence>newArrayList("needle"))
            .caseInsensitive(true)
            .includeHeaders(true)
            .build();
        assertThat(messageMatcher.messageMatches(
            new ByteArrayInputStream(sb.toString().getBytes(StandardCharsets.US_ASCII)))).isTrue();
    }

    private static String upperCase(String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            sb.append(Character.toUpperCase(text.charAt(i)));
        }
        return sb.toString();
    }

    @Test
    public void caseInsensitiveSearchShouldFoldEveryCharWithCharacterToUpperCase() throws Exception {
        String alphabet = "aAbBzZ09 \u00e9\u00c9\u00df\u00ff\u0178\u00b5\u039c\u03bc\ufffd\u0131iI\u0130\u01c5\u01c6";
        Random random = new Random(7);
        for (int round = 0; round < 3000; round++) {
            StringBuilder text = new StringBuilder();
            int length = random.nextInt(round % 100 == 0 ? 9000 : 60);
            for (int i = 0; i < length; i++) {
                text.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            List<CharSequence> needles = new ArrayList<>();
            int count = 1 + random.nextInt(3);
            for (int n = 0; n < count; n++) {
                StringBuilder needle = new StringBuilder();
                int needleLength = 1 + random.nextInt(3);
                for (int i = 0; i < needleLength; i++) {
                    needle.append(alphabet.charAt(random.nextInt(alphabet.length())));
                }
                needles.add(needle.toString());
            }
            boolean expected = true;
            for (CharSequence needle : needles) {
                expected &= upperCase(text.toString()).contains(upperCase(needle.toString()));
            }
            MessageMatcher messageMatcher = MessageMatcher.builder()
                .searchContents(needles)
                .caseInsensitive(true)
                .ignoringMime(true)
                .build();
            InputStream input = new ByteArrayInputStream(text.toString().getBytes(StandardCharsets.UTF_8));
            assertThat(messageMatcher.messageMatches(input))
                .as("%s in %s", needles, text)
                .isEqualTo(expected);
        }
    }
}
