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

package org.apache.james.mime4j.field;

import java.time.Instant;
import java.util.Date;

import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.dom.field.DateTimeField;
import org.apache.james.mime4j.stream.RawField;
import org.apache.james.mime4j.stream.RawFieldParser;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Assert;
import org.junit.Test;

public class LenientDateTimeFieldTest {

    static DateTimeField parse(final String s) throws MimeException {
        ByteSequence raw = ContentUtil.encode(s);
        RawField rawField = RawFieldParser.DEFAULT.parseField(raw);
        return DateTimeFieldLenientImpl.PARSER.parse(rawField, null);
    }

    @Test
    public void testDateDST() throws Exception {
        DateTimeField f = parse("Date: Wed, 16 Jul 2008 17:12:33 +0200");
        Assert.assertEquals(new Date(1216221153000L), f.getDate());
    }

    @Test
    public void extraPDTShouldBeTolerated() throws Exception {
        DateTimeField f = parse("Date: Wed, 16 Jul 2008 17:12:33 +0200 (PDT)");
        Assert.assertEquals(new Date(1216221153000L), f.getDate());
    }

    @Test
    public void extraCharsShouldBeTolerated() throws Exception {
        DateTimeField f = parse("Date: Thu, 4 Oct 2001 20:12:26 -0700 (PDT),Thu, 4 Oct 2001 20:12:26 -0700");
        Assert.assertEquals(new Date(1002251546000L), f.getDate());
    }

    @Test
    public void parseShouldSupportPartialYears() throws Exception {
        DateTimeField f = parse("Date: Wed, 16 Jul 08 17:12:33 +0200");
        Assert.assertEquals(new Date(1216221153000L), f.getDate());
    }

    @Test
    public void parseShouldSupportPartialYearsFromLastCentury() throws Exception {
        DateTimeField field1 = parse("Date: 16 Jul 99 17:12:33 +0200");
        DateTimeField field2 = parse("Date: 16 Jul 1999 17:12:33 +0200");
        Assert.assertEquals(field2.getDate(), field1.getDate());
    }

    @Test
    public void testDateDSTNoDayOfWeek() throws Exception {
        DateTimeField f = parse("Date: 16 Jul 2008 17:12:33 +0200");
        Assert.assertEquals(new Date(1216221153000L), f.getDate());
    }

    @Test
    public void testdd() throws Exception {
        DateTimeField f = parse("Date: Thu, 01 Jan 1970 12:00:00 +0000");
        Assert.assertEquals(43200000L, f.getDate().getTime());
    }

    @Test
    public void parseShouldAcceptWrongDayOfWeek() throws Exception {
        // Should be Thu
        DateTimeField f = parse("Date: Fri, 01 Jan 1970 12:00:00 +0000");
        Assert.assertEquals(43200000L, f.getDate().getTime());
    }

    @Test
    public void testMime4j219() throws Exception {
        DateTimeField f = parse("Date: Tue, 17 Jul 2012 22:23:35.882 0000");
        Assert.assertEquals(1342563815882L, f.getDate().getTime());
    }

    @Test
    public void testDateWithExtraLeadingWhiteSpace() throws Exception {
        DateTimeField f = parse("Date:  Wed, 28 Mar 2007 13:32:39 +1000");
        Assert.assertEquals(1175052759000L, f.getDate().getTime());
    }

    @Test
    public void testDateWhenGeneralTimezone() throws Exception {
        DateTimeField f = parse("Date: Fri, 05 Jan 2018 16:18:28 Z");
        Assert.assertEquals(1515169108000L, f.getDate().getTime());
    }

    @Test
    public void obsoleteZonesShouldBeHonoured() throws Exception {
        Assert.assertEquals(Instant.parse("1997-11-21T14:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 EST").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T13:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 EDT").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T15:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 CST").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T14:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 CDT").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T16:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 MST").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T15:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 MDT").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1901-01-02T17:22:32Z"), parse("Date: 2 Jan 1901 09:22:32 PST").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T16:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 PDT").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T09:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 UT").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T09:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 GMT").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T09:55:06Z"), parse("Date: Fri, 21 Nov 1997 09:55:06 Z").getDate().toInstant());
    }

    @Test
    public void numericOffsetShouldWinOverAFollowingZoneName() throws Exception {
        Assert.assertEquals(Instant.parse("2008-07-16T15:12:33Z"), parse("Date: Wed, 16 Jul 2008 17:12:33 +0200 PDT").getDate().toInstant());
    }

    @Test
    public void shortYearsShouldBeMappedAsTheStrictParserDoes() throws Exception {
        Assert.assertEquals(Instant.parse("2000-10-04T10:00:00Z"), parse("Date: 4 Oct 0 10:00:00 +0000").getDate().toInstant());
        Assert.assertEquals(Instant.parse("2004-10-04T10:00:00Z"), parse("Date: Mon, 4 Oct 4 10:00:00 +0000").getDate().toInstant());
        Assert.assertEquals(Instant.parse("2069-10-04T10:00:00Z"), parse("Date: 4 Oct 69 10:00:00 +0000").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1970-10-04T10:00:00Z"), parse("Date: 4 Oct 70 10:00:00 +0000").getDate().toInstant());
        Assert.assertEquals(Instant.parse("2000-10-04T10:00:00Z"), parse("Date: 4 Oct 100 10:00:00 +0000").getDate().toInstant());
        Assert.assertEquals(Instant.parse("2899-10-04T10:00:00Z"), parse("Date: 4 Oct 999 10:00:00 +0000").getDate().toInstant());
        Assert.assertEquals(Instant.parse("2001-10-04T10:00:00Z"), parse("Date: 4 Oct 2001 10:00:00 +0000").getDate().toInstant());
    }

    @Test
    public void zoneAfterFoldingWhiteSpaceShouldBeHonoured() throws Exception {
        Assert.assertEquals(Instant.parse("1997-11-21T15:55:06Z"),
            parse("Date: Fri, 21 Nov 1997 09:55:06  -0600").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T14:55:06Z"),
            parse("Date: Fri, 21 Nov 1997 09:55:06  EST").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T15:55:06Z"),
            parse("Date: Fri, 21 Nov 1997 09:55:06\t-0600").getDate().toInstant());
    }

    @Test
    public void obsoleteZoneWithoutSpaceShouldBeHonoured() throws Exception {
        // RFC 5322 4.3: obs-zone has no leading FWS, obs-second is [CFWS] 2DIGIT [CFWS]
        Assert.assertEquals(Instant.parse("1997-11-21T13:55:06Z"),
            parse("Date: Fri, 21 Nov 1997 09:55:06EDT").getDate().toInstant());
        Assert.assertEquals(Instant.parse("2000-10-04T05:02:00Z"),
            parse("Date: 4 Oct 0 1:2EDT").getDate().toInstant());
    }

    @Test
    public void partlyReadOffsetShouldNotGiveADate() throws Exception {
        Assert.assertNull(parse("Date: 32 Feb 3416118 48:84:32 +1178").getDate());
        Assert.assertNull(parse("Date: 21 Nov 1997 09:55:06 +11789").getDate());
    }

    @Test
    public void trailingTextAfterTheZoneShouldStillBeTolerated() throws Exception {
        Assert.assertEquals(Instant.parse("1997-11-21T15:55:06Z"),
            parse("Date: Fri, 21 Nov 1997 09:55:06 -0600 (CST)").getDate().toInstant());
    }

    @Test
    public void outOfRangeNumericOffsetShouldNotBeReadAsSeconds() throws Exception {
        Date date = parse("Date: 21 Nov 1997 09:55:06 +9900").getDate();
        // 9900 seconds = +02:45
        Assert.assertNotEquals(Instant.parse("1997-11-21T07:10:06Z"), date == null ? null : date.toInstant());
        Assert.assertNull(date);
        Assert.assertNull(parse("Date: 1 Jan 2020 25:61:61 +9999").getDate());
        Assert.assertNull(parse("Date: 32 Jan 0 00:54 +6357").getDate());
    }

    @Test
    public void obsoleteZonesShouldStillBeHonoured() throws Exception {
        Assert.assertEquals(Instant.parse("1997-11-21T16:55:06Z"),
            parse("Date: 21 Nov 1997 09:55:06 PDT").getDate().toInstant());
        Assert.assertEquals(Instant.parse("1997-11-21T14:55:06Z"),
            parse("Date: 21 Nov 1997 09:55:06 est").getDate().toInstant());
    }

    @Test
    public void secondsAfterFoldingWhiteSpaceAreRead() throws Exception {
        // same as the strict DateTimeFieldImpl: 1997-11-21T15:55:06Z
        Assert.assertEquals(880127706000L, parse("Date: Fri, 21 Nov 1997 09:55: 06 -0600").getDate().getTime());
        Assert.assertEquals(880127706000L, parse("Date: Fri, 21 Nov 1997 09 : 55 :\t06 -0600").getDate().getTime());
    }

    @Test
    public void secondsAfterCommentAreRead() throws Exception {
        Assert.assertEquals(880127706000L, parse("Date: Fri, 21 Nov 1997 09:55:(x)06 -0600").getDate().getTime());
        Assert.assertEquals(880127706000L, parse("Date: Fri, 21 Nov 1997 09:55: () (y) 06 -0600").getDate().getTime());
    }

    @Test
    public void secondsAfterCfwsAgreeWithTheStrictParser() throws Exception {
        String[] values = {"Fri, 21 Nov 1997 09:55: 06 -0600", "Fri, 21 Nov 1997 09:55:(x)06 -0600",
            "1 Jan 2020 23:01:\t()\t()59 +0000", "Fri, 21 Nov 1997 09 :55:06 +0100"};
        for (String value : values) {
            Date strict = DateTimeFieldImpl.PARSER.parse(
                RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Date: " + value)), null).getDate();
            Assert.assertEquals(value, strict, parse("Date: " + value).getDate());
        }
    }

    @Test
    public void unreadSecondsGiveNoDate() throws Exception {
        // a nested comment is read as the strict parser does
        Date strict = DateTimeFieldImpl.PARSER.parse(
            RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Date: Fri, 21 Nov 1997 09:55:((x))06 -0600")), null).getDate();
        Assert.assertEquals(Date.from(Instant.parse("1997-11-21T15:55:06Z")), strict);
        Assert.assertEquals(strict, parse("Date: Fri, 21 Nov 1997 09:55:((x))06 -0600").getDate());
        // an unclosed one is not removed: rather no date than one without its seconds and zone
        Assert.assertNull(parse("Date: Fri, 21 Nov 1997 09:55:((x)06 -0600").getDate());
    }
    @Test
    public void numericZoneOfOtherThanFourDigitsShouldBeRejected() throws Exception {
        String[] values = {"1 Jan 2002 02:03 +11", "1 JAn\t2 2:3 +11", "1 Jan 2020 21:23:23 +111900",
            "1 Jan 2020 21:23:23 -011", "1 Jan 2020 21:23:23 +11:00", "1 Jan 2020 21:23:23 +11:00:30", "1 Jan 2020 21:23:23 +01:00 (x)",
            "1 Jan 2020 21:23:23 +1178"};
        for (String value : values) {
            Assert.assertNull(value, parse("Date: " + value).getDate());
            Date strict = DateTimeFieldImpl.PARSER.parse(
                RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Date: " + value)), null).getDate();
            Assert.assertNull(value, strict);
        }
        Assert.assertEquals(1577874203000L, parse("Date: 1 Jan 2020 21:23:23 +1100").getDate().getTime());
        Assert.assertEquals(1577913803000L, parse("Date: 1 Jan 2020 21:23:23 Z").getDate().getTime());
    }

    @Test
    public void zoneAfterACommentShouldBeReadLikeTheStrictParser() throws Exception {
        String[] values = {"Fri, 21 Nov 1997 09:55:06 (c) -0600", "Fri, 21 Nov 1997 09:55:06(c)-0600",
            "Fri, 21 Nov 1997 09:55:06 ((c)) -0600", "Fri, 21 Nov 1997 09:55:06 (a\\)b) -0600",
            "Fri, 21 Nov 1997 09:55:06 (a) (b) -0600", "21(c)Nov 1997 09:55:06 -0600", "21 Nov 1997 09:55:06()CST",
            "Fri, 21 Nov 1997 09:55((c)):06 -0600", "Fri, 21 Nov 1997 09:55(a\\)b):06 -0600", "Fri, 21 Nov 1997 09:55(\\():06 -0600"};
        for (String value : values) {
            Date strict = DateTimeFieldImpl.PARSER.parse(
                RawFieldParser.DEFAULT.parseField(ContentUtil.encode("Date: " + value)), null).getDate();
            Assert.assertEquals(value, Date.from(Instant.parse("1997-11-21T15:55:06Z")), strict);
            Assert.assertEquals(value, strict, parse("Date: " + value).getDate());
        }
        Assert.assertEquals(Date.from(Instant.parse("2020-01-01T07:05:00Z")), parse("Date: 1 Jan 20 2:5()EST").getDate());
        // a trailing comment, or a military zone after a comment, is still read as before
        Assert.assertEquals(Date.from(Instant.parse("1997-11-21T15:55:06Z")), parse("Date: Fri, 21 Nov 1997 09:55:06 -0600 (CST)").getDate());
        Assert.assertEquals(Date.from(Instant.parse("1997-11-21T09:55:06Z")), parse("Date: Fri, 21 Nov 1997 09:55:06 (c) Z").getDate());
        // after a trailing comment, a text is read: the fast path leaves it to the formatter
        for (String value : new String[] {"Tue, 26 Apr 2022 02:27:54 +0000 (a) -0600 (b)", "Tue, 26 Apr 2022 02:27:54 +0000 (a)0(b)"}) {
            Assert.assertNull(value, DateTimeFieldLenientImpl.parseCommonForm(value));
            Assert.assertNull(value, DateTimeFieldLenientImpl.parseWithFormatter(value));
        }
    }

    @Test(timeout = 10000)
    public void manyUnclosedCommentsAfterTokensAreLinear() {
        StringBuilder value = new StringBuilder("1 Jan 2020 10:00:00 ");
        for (int i = 0; i < 100_000; i++) {
            value.append("1(");
        }
        // the digit left after the time is a zone not read: no date
        Assert.assertNull(dateOf(value.toString()));
    }

    static Date dateOf(final String body) {
        return DateTimeFieldLenientImpl.PARSER.parse(new RawField("Date", body), null).getDate();
    }

    @Test(timeout = 10000)
    public void manyEmptyCommentsBeforeATimeColonGiveNoDate() {
        // a regex loop recursed once per comment: StackOverflowError
        StringBuilder value = new StringBuilder("1");
        for (int i = 0; i < 32_000; i++) {
            value.append("()");
        }
        Assert.assertNull(dateOf(value.append(":1").toString()));
    }

    @Test(timeout = 10000)
    public void manyAlternatingBlanksAndCommentsBeforeATimeColonGiveNoDate() {
        StringBuilder value = new StringBuilder("1");
        for (int i = 0; i < 16_000; i++) {
            value.append(" ( )");
        }
        Assert.assertNull(dateOf(value.append(":1").toString()));
    }

    @Test(timeout = 10000)
    public void manyCommentsAroundATimeColonAreRemoved() {
        StringBuilder comments = new StringBuilder();
        for (int i = 0; i < 16_000; i++) {
            comments.append("() ");
        }
        Assert.assertEquals(880127706000L,
            dateOf("Fri, 21 Nov 1997 09:55" + comments + ":" + comments + "06 -0600").getTime());
    }

    @Test
    public void theCommonFormShouldReadAsTheFormatterDoes() {
        java.util.Random random = new java.util.Random(17);
        String[] days = {"Mon, ", "tue, ", "WED, ", "Thu, ", "Fri, ", "Sat, ", "Sun, ", "Xyz, ", "", ""};
        String[] months = {"Jan", "FEB", "mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec", "Feb", "Abc"};
        for (int i = 0; i < 200000; i++) {
            boolean wide = random.nextInt(3) == 0;
            String text = days[random.nextInt(days.length)]
                + (random.nextBoolean() ? "" + random.nextInt(wide ? 100 : 32) : String.format("%02d", random.nextInt(32)))
                + " " + months[random.nextInt(months.length)]
                + " " + String.format("%04d", random.nextInt(4) == 0 ? random.nextInt(10000) : 1970 + random.nextInt(80))
                + String.format(" %02d:%02d:%02d ", random.nextInt(wide ? 100 : 24), random.nextInt(wide ? 100 : 60), random.nextInt(wide ? 100 : 60))
                + (random.nextBoolean() ? "+" : "-") + String.format("%02d%02d", random.nextInt(wide ? 100 : 19), random.nextInt(wide ? 100 : 60))
                + (random.nextInt(4) == 0 ? " (UTC)" : "");
            Date common = DateTimeFieldLenientImpl.parseCommonForm(text);
            Date reference = DateTimeFieldLenientImpl.parseWithSimpleForm(text);
            Assert.assertEquals(text, reference, common);
        }
    }
}
