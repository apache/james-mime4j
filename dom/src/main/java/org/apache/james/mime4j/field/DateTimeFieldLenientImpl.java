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

import static java.time.temporal.ChronoField.DAY_OF_MONTH;
import static java.time.temporal.ChronoField.DAY_OF_WEEK;
import static java.time.temporal.ChronoField.HOUR_OF_DAY;
import static java.time.temporal.ChronoField.MILLI_OF_SECOND;
import static java.time.temporal.ChronoField.MINUTE_OF_HOUR;
import static java.time.temporal.ChronoField.MONTH_OF_YEAR;
import static java.time.temporal.ChronoField.OFFSET_SECONDS;
import static java.time.temporal.ChronoField.SECOND_OF_MINUTE;
import static java.time.temporal.ChronoField.YEAR;

import java.text.ParsePosition;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.format.SignStyle;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.james.mime4j.codec.DecodeMonitor;
import org.apache.james.mime4j.dom.FieldParser;
import org.apache.james.mime4j.dom.field.DateTimeField;
import org.apache.james.mime4j.stream.Field;

/**
 * Date-time field such as <code>Date</code> or <code>Resent-Date</code>.
 */
public class DateTimeFieldLenientImpl extends AbstractField implements DateTimeField {
    private static final int INITIAL_YEAR = 1970;
    public static final DateTimeFormatter RFC_5322 = new DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .parseLenient()
        .optionalStart()
            .appendText(DAY_OF_WEEK, dayOfWeek())
            .appendLiteral(", ")
        .optionalEnd()
        .appendValue(DAY_OF_MONTH, 1, 2, SignStyle.NOT_NEGATIVE)
        .appendLiteral(' ')
        .appendText(MONTH_OF_YEAR, monthOfYear())
        .appendLiteral(' ')
        .appendValueReduced(YEAR, 2, 4, INITIAL_YEAR)
        .appendLiteral(' ')
        .appendValue(HOUR_OF_DAY, 2)
        .appendLiteral(':')
        .appendValue(MINUTE_OF_HOUR, 2)
        .optionalStart()
            .appendLiteral(':')
            .appendValue(SECOND_OF_MINUTE, 2)
        .optionalEnd()
        .optionalStart()
            .appendLiteral('.')
            .appendValue(MILLI_OF_SECOND, 3)
        .optionalEnd()
        // The zone is parsed strictly. RFC 5322 3.3: a numeric zone is a sign and 4 digits, while
        // a lenient offset reads "+11" as +11:00 and "+111900" as +11:19:00, and an offset id
        // "+11:00"; left unread, they are rejected by zoneLeftUnread
        .parseStrict()
        .optionalStart()
            .appendLiteral(' ')
            .appendOffset("+HHMM", "GMT")
        .optionalEnd()
        .optionalStart()
            .appendLiteral(' ')
            .appendOffset("+HHMM", "Z")
        .optionalEnd()
        // RFC 5322 4.3: obs-zone has no leading FWS of its own ("09:55:06EDT").
        // A lenient text field falls back to a number, which would read an offset rejected
        // above ("+9900") as a number of seconds
        .optionalStart()
            .optionalStart()
                .appendLiteral(' ')
            .optionalEnd()
            .appendText(OFFSET_SECONDS, obsoleteZones())
        .optionalEnd()
        .optionalStart()
            .optionalStart()
                .appendLiteral(' ')
            .optionalEnd()
            .appendText(OFFSET_SECONDS, obsoleteDaylightZones())
        .optionalEnd()
        .parseLenient()
        .toFormatter()
        .withZone(ZoneId.of("GMT"))
        .withResolverStyle(ResolverStyle.LENIENT)
        .withResolverFields(DAY_OF_MONTH, MONTH_OF_YEAR, YEAR, HOUR_OF_DAY, MINUTE_OF_HOUR, SECOND_OF_MINUTE, MILLI_OF_SECOND, OFFSET_SECONDS)
        .withLocale(Locale.US);

    private static Map<Long, String> monthOfYear() {
        HashMap<Long, String> result = new HashMap<>();
        result.put(1L, "Jan");
        result.put(2L, "Feb");
        result.put(3L, "Mar");
        result.put(4L, "Apr");
        result.put(5L, "May");
        result.put(6L, "Jun");
        result.put(7L, "Jul");
        result.put(8L, "Aug");
        result.put(9L, "Sep");
        result.put(10L, "Oct");
        result.put(11L, "Nov");
        result.put(12L, "Dec");
        return result;
    }

    /**
     * RFC 5322 obs-zone. Split in two maps as several names share an offset.
     * UT, GMT and military zones (taken as -0000) default to GMT.
     */
    private static Map<Long, String> obsoleteZones() {
        HashMap<Long, String> result = new HashMap<>();
        result.put(-4L * 3600, "EDT");
        result.put(-5L * 3600, "EST");
        result.put(-6L * 3600, "CST");
        result.put(-7L * 3600, "MST");
        result.put(-8L * 3600, "PST");
        return result;
    }

    private static Map<Long, String> obsoleteDaylightZones() {
        HashMap<Long, String> result = new HashMap<>();
        result.put(-5L * 3600, "CDT");
        result.put(-6L * 3600, "MDT");
        result.put(-7L * 3600, "PDT");
        return result;
    }

    private static Map<Long, String> dayOfWeek() {
        HashMap<Long, String> result = new HashMap<>();
        result.put(1L, "Mon");
        result.put(2L, "Tue");
        result.put(3L, "Wed");
        result.put(4L, "Thu");
        result.put(5L, "Fri");
        result.put(6L, "Sat");
        result.put(7L, "Sun");
        return result;
    }

    private boolean parsed = false;
    private Date date;

    private DateTimeFieldLenientImpl(Field rawField, DecodeMonitor monitor) {
        super(rawField, monitor);
    }

    public Date getDate() {
        if (!parsed) {
            parse();
        }
        return date;
    }

    private void parse() {
        parsed = true;
        date = null;
        String body = getBody();
        if (body == null) {
            return;
        }
        String text = body.trim();
        date = parseCommonForm(text);
        if (date == null) {
            date = parseWithFormatter(text);
        }
    }

    static Date parseWithFormatter(final String text) {
        if (!mayBeRfc5322(text)) {
            return null;
        }
        try {
            // RFC 5322 FWS: any run of white space reads as one space
            String normalized = signUnsignedOffset(normalizeShortYear(removeCommentsBetweenTokens(removeCfwsAroundTimeColons(collapseWhiteSpace(text)))));
            ParsePosition position = new ParsePosition(0);
            Instant instant = Instant.from(RFC_5322.parse(normalized, position));
            if (zoneLeftUnread(normalized, position.getIndex())) {
                // Reading it as GMT, or with the part of the offset read, would shift the date
                return null;
            }
            return Date.from(instant);
        } catch (Exception e) {
            // Ignore: invalid date
            return null;
        }
    }

    /**
     * The form nearly every mail carries, <code>[Ddd, ]d Mon yyyy HH:MM:SS +HHMM</code>, without the
     * optional sections of {@link #RFC_5322}. It resolves the same fields with the same lenient
     * style, so that an out of range value such as <code>31 Feb</code> gives the same instant,
     * without an exception.
     */
    private static final DateTimeFormatter SIMPLE_FORM = new DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .optionalStart()
            .appendText(DAY_OF_WEEK, dayOfWeek())
            .appendLiteral(", ")
        .optionalEnd()
        .appendValue(DAY_OF_MONTH, 1, 2, SignStyle.NOT_NEGATIVE)
        .appendLiteral(' ')
        .appendText(MONTH_OF_YEAR, monthOfYear())
        .appendLiteral(' ')
        .appendValue(YEAR, 4)
        .appendLiteral(' ')
        .appendValue(HOUR_OF_DAY, 2)
        .appendLiteral(':')
        .appendValue(MINUTE_OF_HOUR, 2)
        .appendLiteral(':')
        .appendValue(SECOND_OF_MINUTE, 2)
        .appendLiteral(' ')
        .appendOffset("+HHMM", "+0000")
        .toFormatter()
        // As RFC_5322: the day of the week is not checked against the date
        .withResolverStyle(ResolverStyle.LENIENT)
        .withResolverFields(DAY_OF_MONTH, MONTH_OF_YEAR, YEAR, HOUR_OF_DAY, MINUTE_OF_HOUR, SECOND_OF_MINUTE, OFFSET_SECONDS)
        .withLocale(Locale.US);

    /**
     * Parses the value when it has the form of {@link #SIMPLE_FORM}, optionally followed by a
     * comment such as <code> (UTC)</code> that {@link #RFC_5322} does not read either. The values
     * in their usual ranges are computed here, {@link #SIMPLE_FORM} resolves the others.
     *
     * @return the date, or <code>null</code> when the value is not of that form: {@link #RFC_5322}
     * then decides.
     */
    static Date parseCommonForm(final String text) {
        if (!hasSimpleForm(text)) {
            return null;
        }
        Date date = usualDate(text);
        return date != null ? date : parseWithSimpleForm(text);
    }

    static Date parseWithSimpleForm(final String text) {
        try {
            return Date.from(Instant.from(SIMPLE_FORM.parse(text, new ParsePosition(0))));
        } catch (DateTimeException e) {
            // e.g. an offset over 18 hours: RFC_5322 decides
            return null;
        }
    }

    private static final String DAYS = "montuewedthufrisatsun";
    private static final String MONTHS = "janfebmaraprmayjunjulaugsepoctnovdec";
    private static final int MAX_OFFSET_MINUTES = 18 * 60;

    /**
     * The date of a text that {@link #hasSimpleForm} accepts, without the cost of a formatter, or
     * <code>null</code> when a name is unknown or a value out of its range: {@link #SIMPLE_FORM}
     * then rolls it over or rejects it.
     */
    private static Date usualDate(final String s) {
        int p = 0;
        if (s.charAt(3) == ',') {
            if (indexOfName(DAYS, s, 0) < 0) {
                return null;
            }
            p = 5;
        }
        int dayDigits = s.charAt(p + 1) == ' ' ? 1 : 2;
        int day = number(s, p, dayDigits);
        p += dayDigits + 1;
        int month = indexOfName(MONTHS, s, p) + 1;
        int year = number(s, p + 4, 4);
        int hour = number(s, p + 9, 2);
        int minute = number(s, p + 12, 2);
        int second = number(s, p + 15, 2);
        int offsetMinute = number(s, p + 21, 2);
        int offset = number(s, p + 19, 2) * 60 + offsetMinute;
        if (month == 0 || day == 0 || day > 28 && day > YearMonth.of(year, month).lengthOfMonth()
                || hour > 23 || minute > 59 || second > 59 || offsetMinute > 59 || offset > MAX_OFFSET_MINUTES) {
            return null;
        }
        if (s.charAt(p + 18) == '-') {
            offset = -offset;
        }
        long seconds = LocalDate.of(year, month, day).toEpochDay() * 86400L
            + hour * 3600 + (minute - offset) * 60 + second;
        return new Date(seconds * 1000);
    }

    /** The index, in names of 3 lower case letters, of the 3 ASCII letters at <code>pos</code>; -1 when none. */
    private static int indexOfName(final String names, final String s, final int pos) {
        for (int i = 0; i < names.length(); i += 3) {
            if ((s.charAt(pos) | 0x20) == names.charAt(i)
                    && (s.charAt(pos + 1) | 0x20) == names.charAt(i + 1)
                    && (s.charAt(pos + 2) | 0x20) == names.charAt(i + 2)) {
                return i / 3;
            }
        }
        return -1;
    }

    private static int number(final String s, final int pos, final int digits) {
        int value = 0;
        for (int i = pos; i < pos + digits; i++) {
            value = value * 10 + s.charAt(i) - '0';
        }
        return value;
    }

    /**
     * Cheap check of the shape of {@link #SIMPLE_FORM}, so that other values go to
     * {@link #RFC_5322} without paying for a parse exception. Only the kind of each character is
     * checked (letter, digit or separator), not the values: {@link #SIMPLE_FORM} checks them.
     * <pre>
     * Tue, 26 Apr 2022 02:27:54 +0000 (UTC)
     * |    |  |   |    |  |  |  |     |
     * |    |  |   |    |  |  |  |     optional trailing comment, ignored
     * |    |  |   |    |  |  |  zone offset: sign and 4 digits
     * |    |  |   |    |  |  seconds: 2 digits
     * |    |  |   |    |  minutes: 2 digits
     * |    |  |   |    hours: 2 digits
     * |    |  |   year: 4 digits
     * |    |  month: 3 letters
     * |    day of month: 1 or 2 digits
     * optional day of week: 3 letters, a comma and a space
     * </pre>
     */
    private static boolean hasSimpleForm(final String s) {
        // p is the position of the next expected token
        int p = 0;

        // Optional day of week "Tue, "
        if (s.length() > 4 && s.charAt(3) == ',') {
            if (!isLetter(s, 0) || !isLetter(s, 1) || !isLetter(s, 2) || !isChar(s, 4, ' ')) {
                return false;
            }
            p = 5;
        }

        // Day of month "26" or "6"
        if (!isDigit(s, p)) {
            return false;
        }
        p += isDigit(s, p + 1) ? 2 : 1;

        // Month " Apr "
        if (!isChar(s, p, ' ') || !isLetter(s, p + 1) || !isLetter(s, p + 2) || !isLetter(s, p + 3)
            || !isChar(s, p + 4, ' ')) {
            return false;
        }
        p += 5;

        // Year "2022 "
        if (!isDigits(s, p, 4) || !isChar(s, p + 4, ' ')) {
            return false;
        }
        p += 5;

        // Time "02:27:54 "
        if (!isDigits(s, p, 2) || !isChar(s, p + 2, ':')
            || !isDigits(s, p + 3, 2) || !isChar(s, p + 5, ':')
            || !isDigits(s, p + 6, 2) || !isChar(s, p + 8, ' ')) {
            return false;
        }
        p += 9;

        // Zone offset "+0000" or "-0700"
        if (!(isChar(s, p, '+') || isChar(s, p, '-')) || !isDigits(s, p + 1, 4)) {
            return false;
        }
        p += 5;

        // Then the end of the value, or a comment " (UTC)" that RFC_5322 does not read either: a
        // text after it ("(c)0", "(a) -0600 (b)") is left to RFC_5322
        return p == s.length() || (isChar(s, p, ' ') && isChar(s, p + 1, '(') && commentEnd(s, p + 1) == s.length());
    }

    private static boolean isChar(final String s, final int pos, final char c) {
        return pos < s.length() && s.charAt(pos) == c;
    }

    private static boolean isDigit(final String s, final int pos) {
        return pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9';
    }

    private static boolean isDigits(final String s, final int pos, final int count) {
        for (int i = 0; i < count; i++) {
            if (!isDigit(s, pos + i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isLetter(final String s, final int pos) {
        if (pos >= s.length()) {
            return false;
        }
        char c = s.charAt(pos);
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    /**
     * Text left after the parse is tolerated (a comment, an unknown zone name), except a numeric
     * zone that was not read at all or only in part (<code>+11</code> of <code>+1178</code>) or not
     * as 4 digits, and
     * seconds or milliseconds that were not read (<code>:61</code> of <code>09:55:61</code>): the
     * zone after them would be left unread too.
     */
    private static boolean zoneLeftUnread(final String text, final int end) {
        if (end < text.length() && (text.charAt(end) == ':' || text.charAt(end) == '.')) {
            return true;
        }
        // A numeric zone read with other than 4 digits: the offset parser of some JDKs reads
        // optional seconds even in strict mode ("+111900")
        int digits = end;
        while (digits > 0 && Character.isDigit(text.charAt(digits - 1))) {
            digits--;
        }
        if (digits > 0 && (text.charAt(digits - 1) == '+' || text.charAt(digits - 1) == '-') && end - digits != 4) {
            return true;
        }
        int p = end;
        if (p < text.length() && text.charAt(p) == ' ') {
            p++;
        }
        if (p >= text.length()) {
            return false;
        }
        char c = text.charAt(p);
        return c == '+' || c == '-' || (c >= '0' && c <= '9');
    }

    /**
     * RFC 5322 obs-hour, obs-minute and obs-second allow CFWS around the colons of the time
     * (<code>09:55: 06</code>, <code>09:55:(c)06</code>), as the strict parser reads them. Applied
     * to a text whose white space is collapsed. Nested comments and quoted pairs included, as by
     * {@link #commentEnds}; an unclosed comment is not removed. A linear scan: a regex loop over
     * the comments recursed once per comment, and a run of them overflowed the stack.
     */
    private static String removeCfwsAroundTimeColons(final String text) {
        if (text.indexOf('(') < 0 && text.indexOf(": ") < 0 && text.indexOf(" :") < 0) {
            return text;
        }
        int[] ends = text.indexOf('(') < 0 ? null : commentEnds(text);
        StringBuilder sb = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i++);
            sb.append(c);
            if (c >= '0' && c <= '9') {
                int colon = skipCfws(text, i, ends);
                if (colon < text.length() && text.charAt(colon) == ':') {
                    int next = skipCfws(text, colon + 1, ends);
                    if (next < text.length() && text.charAt(next) >= '0' && text.charAt(next) <= '9') {
                        sb.append(':');
                        i = next;
                    }
                }
            }
        }
        return sb.toString();
    }

    /**
     * RFC 5322 allows CFWS between the tokens of a date, as the strict parser reads them: a run of
     * blanks and comments between two tokens (<code>09:55:06 (c) -0600</code>, <code>2:5()EST</code>,
     * <code>21(c)Nov</code>, <code>06 ((c)) -0600</code>) reads as one space. Applied after
     * {@link #removeCfwsAroundTimeColons}. An unclosed comment is not removed. Linear: the end of
     * each comment is found once, by {@link #commentEnds}.
     */
    private static String removeCommentsBetweenTokens(final String text) {
        if (text.indexOf('(') < 0) {
            return text;
        }
        int[] ends = commentEnds(text);
        StringBuilder sb = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i++);
            sb.append(c);
            if (isAsciiLetterOrDigit(c) && i < text.length() && (text.charAt(i) == '(' || text.charAt(i) == ' ')) {
                int next = skipCfws(text, i, ends);
                if (next < text.length() && holdsComment(text, i, next) && isTokenStart(text.charAt(next))) {
                    sb.append(' ');
                    i = next;
                }
            }
        }
        return sb.toString();
    }

    /** The position after the comment, nested or not, that opens at <code>from</code>; -1 if unclosed. */
    private static int commentEnd(final String text, final int from) {
        int depth = 0;
        for (int p = from; p < text.length(); p++) {
            char c = text.charAt(p);
            if (c == '\\') {
                p++;
            } else if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                return p + 1;
            }
        }
        return -1;
    }

    /**
     * For each "(" opening a comment, nested or not, the position after its ")"; -1 for an unclosed
     * one, or a "(" that is not a comment opening (escaped). A quoted pair escapes the character
     * after it in a comment.
     */
    private static int[] commentEnds(final String text) {
        int[] ends = new int[text.length()];
        Arrays.fill(ends, -1);
        int[] opens = new int[text.length()];
        int depth = 0;
        for (int p = 0; p < text.length(); p++) {
            char c = text.charAt(p);
            if (depth > 0 && c == '\\') {
                p++;
            } else if (c == '(') {
                opens[depth++] = p;
            } else if (c == ')' && depth > 0) {
                ends[opens[--depth]] = p + 1;
            }
        }
        return ends;
    }

    /**
     * Skips blanks and comments, nested ones included; returns the first position after them.
     * <code>ends</code> is null for a text without comment.
     */
    private static int skipCfws(final String text, final int from, final int[] ends) {
        int p = from;
        while (p < text.length()) {
            char c = text.charAt(p);
            if (c == ' ') {
                p++;
            } else if (c == '(' && ends != null && ends[p] > 0) {
                p = ends[p];
            } else {
                return p;
            }
        }
        return p;
    }

    private static boolean holdsComment(final String text, final int from, final int to) {
        for (int p = from; p < to; p++) {
            if (text.charAt(p) == '(') {
                return true;
            }
        }
        return false;
    }

    private static boolean isAsciiLetterOrDigit(final char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isTokenStart(final char c) {
        return c == '+' || c == '-' || isAsciiLetterOrDigit(c);
    }

    /**
     * An offset without its sign right after the time ("22:23:35.882 0000", MIME4J-219) reads as
     * a positive one: the obs-zone sections do not read digits.
     */
    private static final Pattern UNSIGNED_OFFSET = Pattern.compile("(\\d:\\d+(?:\\.\\d+)?) (\\d{4})(?=$|[ (])");

    private static String signUnsignedOffset(final String text) {
        Matcher matcher = UNSIGNED_OFFSET.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        return text.substring(0, matcher.start(2)) + '+' + text.substring(matcher.start(2));
    }

    private static String collapseWhiteSpace(final String text) {
        StringBuilder sb = null;
        boolean previousSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean space = c == ' ' || c == '\t' || c == '\r' || c == '\n';
            if (space && (previousSpace || c != ' ')) {
                if (sb == null) {
                    sb = new StringBuilder(text.length());
                    sb.append(text, 0, i);
                }
                if (!previousSpace) {
                    sb.append(' ');
                }
            } else if (sb != null) {
                sb.append(c);
            }
            previousSpace = space;
        }
        return sb == null ? text : sb.toString();
    }

    /**
     * The lenient formatter reads a 1 or 3 digit year literally: map it as RFC 5322 section 4.3
     * and the strict parser do (1 digit: 2000 + year, 3 digits: 1900 + year).
     */
    private static String normalizeShortYear(final String text) {
        int pos = 0;
        if (text.length() > 4 && text.charAt(3) == ',') {
            // day-of-week ", "
            pos = 5;
        }
        int dayStart = pos;
        while (pos < text.length() && Character.isDigit(text.charAt(pos))) {
            pos++;
        }
        // " Mon "
        if (pos == dayStart || pos + 5 >= text.length() || text.charAt(pos) != ' ' || text.charAt(pos + 4) != ' ') {
            return text;
        }
        int yearStart = pos + 5;
        int yearEnd = yearStart;
        while (yearEnd < text.length() && Character.isDigit(text.charAt(yearEnd))) {
            yearEnd++;
        }
        int digits = yearEnd - yearStart;
        if (digits != 1 && digits != 3) {
            return text;
        }
        int year = Integer.parseInt(text.substring(yearStart, yearEnd));
        year += digits == 1 ? 2000 : 1900;
        return text.substring(0, yearStart) + year + text.substring(yearEnd);
    }

    /**
     * Cheap pre-check that rejects obviously invalid values such as <code>unknown</code> or an
     * empty string without paying for a parse exception. A RFC 5322 date always carries a
     * <code>HH:MM</code> time, hence a colon.
     */
    private static boolean mayBeRfc5322(final String text) {
        return text.indexOf(':') > 0;
    }

    public static final FieldParser<DateTimeField> PARSER = new FieldParser<DateTimeField>() {

        public DateTimeField parse(final Field rawField, final DecodeMonitor monitor) {
            return new DateTimeFieldLenientImpl(rawField, monitor);
        }

    };

}
