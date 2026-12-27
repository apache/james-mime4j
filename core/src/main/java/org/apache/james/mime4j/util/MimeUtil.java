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

package org.apache.james.mime4j.util;

import static java.time.temporal.ChronoField.DAY_OF_MONTH;
import static java.time.temporal.ChronoField.DAY_OF_WEEK;
import static java.time.temporal.ChronoField.HOUR_OF_DAY;
import static java.time.temporal.ChronoField.MILLI_OF_SECOND;
import static java.time.temporal.ChronoField.MINUTE_OF_HOUR;
import static java.time.temporal.ChronoField.MONTH_OF_YEAR;
import static java.time.temporal.ChronoField.OFFSET_SECONDS;
import static java.time.temporal.ChronoField.SECOND_OF_MINUTE;
import static java.time.temporal.ChronoField.YEAR;

import java.security.SecureRandom;
import java.text.DateFormat;
import java.text.FieldPosition;
import java.text.SimpleDateFormat;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.format.SignStyle;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import org.apache.james.mime4j.codec.DecodeMonitor;
import org.apache.james.mime4j.codec.DecoderUtil;

/**
 * A utility class, which provides some MIME related application logic.
 */
public final class MimeUtil {

    /**
     * The <code>quoted-printable</code> encoding.
     */
    public static final String ENC_QUOTED_PRINTABLE = "quoted-printable";
    /**
     * The <code>binary</code> encoding.
     */
    public static final String ENC_BINARY = "binary";
    /**
     * The <code>base64</code> encoding.
     */
    public static final String ENC_BASE64 = "base64";
    /**
     * The <code>8bit</code> encoding.
     */
    public static final String ENC_8BIT = "8bit";
    /**
     * The <code>7bit</code> encoding.
     */
    public static final String ENC_7BIT = "7bit";
    /**
     * The default maximum number of characters.
     */
    public static final int DEFAULT_MAX_CHARACTERS = 76;

    // used to create unique ids
    private static final SecureRandom random = new SecureRandom();

    // used to create unique ids
    private static int counter = 0;

    private MimeUtil() {
        // this is an utility class to be used statically.
        // this constructor protect from instantiation.
    }

    /**
     * Returns, whether the given two MIME types are identical.
     */
    public static boolean isSameMimeType(String pType1, String pType2) {
        return pType1 != null  &&  pType2 != null  &&  pType1.equalsIgnoreCase(pType2);
    }

    /**
     * Returns true, if the given MIME type is that of a message.
     */
    public static boolean isMessage(String pMimeType) {
        return pMimeType != null  &&  pMimeType.equalsIgnoreCase("message/rfc822");
    }

    /** What ends an RFC 2045 token: the tspecials and white space, as bits, up to 63 then up to 127. */
    private static final long[] TOKEN_END = new long[2];
    static {
        for (char c : "()<>@,;:\\\"/[]?= \t\r\n".toCharArray()) {
            TOKEN_END[c >> 6] |= 1L << c;
        }
    }

    /**
     * The RFC 2045 token that starts the text, up to the first white space or tspecial: the empty
     * string when there is none. As the strict Content-Type parser does, this accepts the control
     * and non-ASCII characters that RFC 2045 excludes from a token.
     */
    public static String leadingToken(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 128 && (TOKEN_END[c >> 6] & 1L << c) != 0) {
                return text.substring(0, i);
            }
        }
        return text;
    }

    /**
     * Return true, if the given MIME type indicates a multipart entity.
     */
    public static boolean isMultipart(String pMimeType) {
        return pMimeType != null  &&  pMimeType.toLowerCase(Locale.US).startsWith("multipart/");
    }

    /**
     * The encoding that the body of a Content-Transfer-Encoding field names, in lower case and without the
     * whitespace around it. Empty when it names none: a control character is not whitespace, a value that
     * holds one is no encoding.
     */
    public static String parseTransferEncoding(String body) {
        String encoding = CharsetUtil.trimWhitespace(body);
        for (int i = 0; i < encoding.length(); i++) {
            char c = encoding.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return "";
            }
        }
        return encoding.toLowerCase(Locale.US);
    }

    /**
     * Returns, whether the given transfer-encoding is "base64".
     */
    public static boolean isBase64Encoding(String pTransferEncoding) {
        return ENC_BASE64.equalsIgnoreCase(pTransferEncoding);
    }

    /**
     * Returns, whether the given transfer-encoding is "quoted-printable".
     */
    public static boolean isQuotedPrintableEncoded(String pTransferEncoding) {
        return ENC_QUOTED_PRINTABLE.equalsIgnoreCase(pTransferEncoding);
    }

    /**
     * Creates a new unique message boundary string that can be used as boundary
     * parameter for the Content-Type header field of a message.
     *
     * @return a new unique message boundary string.
     */
    /* TODO - From rfc2045:
     * Since the hyphen character ("-") may be represented as itself in the
     * Quoted-Printable encoding, care must be taken, when encapsulating a
     * quoted-printable encoded body inside one or more multipart entities,
     * to ensure that the boundary delimiter does not appear anywhere in the
     * encoded body.  (A good strategy is to choose a boundary that includes
     * a character sequence such as "=_" which can never appear in a
     * quoted-printable body.  See the definition of multipart messages in
     * RFC 2046.)
     */
    public static String createUniqueBoundary() {
        StringBuilder sb = new StringBuilder();
        sb.append("-=Part.");
        sb.append(Integer.toHexString(nextCounterValue()));
        sb.append('.');
        sb.append(Long.toHexString(random.nextLong()));
        sb.append('.');
        sb.append(Long.toHexString(System.currentTimeMillis()));
        sb.append('.');
        sb.append(Long.toHexString(random.nextLong()));
        sb.append("=-");
        return sb.toString();
    }

    /**
     * Creates a new unique message identifier that can be used in message
     * header field such as Message-ID or In-Reply-To. If the given host name is
     * not <code>null</code> it will be used as suffix for the message ID
     * (following an at sign).
     *
     * The resulting string is enclosed in angle brackets (&lt; and &gt;);
     *
     * @param hostName host name to be included in the message ID or
     *            <code>null</code> if no host name should be included.
     * @return a new unique message identifier.
     */
    public static String createUniqueMessageId(String hostName) {
        StringBuilder sb = new StringBuilder("<Mime4j.");
        sb.append(Integer.toHexString(nextCounterValue()));
        sb.append('.');
        sb.append(Long.toHexString(random.nextLong()));
        sb.append('.');
        sb.append(Long.toHexString(System.currentTimeMillis()));
        if (hostName != null) {
            sb.append('@');
            sb.append(hostName);
        }
        sb.append('>');
        return sb.toString();
    }

    /**
     * Formats the specified date into a RFC 822 date-time string.
     *
     * @param date
     *            date to be formatted into a string.
     * @param zone
     *            the time zone to use or <code>null</code> to use the default
     *            time zone.
     * @return the formatted time string.
     */
    public static String formatDate(Date date, TimeZone zone) {
        Instant instant = date.toInstant();
        ZoneId zoneId = zone(zone);
        int offsetSeconds = zoneId.getRules().getOffset(instant).getTotalSeconds();
        if (offsetSeconds % 60 != 0) {
            // +HHMM cannot carry the seconds of a local mean time offset: format with the offset
            // truncated to whole minutes, so that the local time and the offset denote the instant
            zoneId = ZoneOffset.ofTotalSeconds(offsetSeconds / 60 * 60);
        }
        try {
            return RFC822_DATE_PRINTER
                .withZone(zoneId)
                .format(instant);
        } catch (DateTimeException e) {
            // RFC 5322 years are 4*DIGIT: a negative year cannot be written
            throw new IllegalArgumentException("Cannot format " + instant + " as a RFC 5322 date", e);
        }
    }

    private static ZoneId zone(TimeZone zone) {
        if (zone == null) {
            return TimeZone.getDefault().toZoneId();
        } else {
            return zone.toZoneId();
        }
    }

    /**
     * Splits the specified string into a multiple-line representation with
     * lines no longer than the maximum number of characters (because the line might contain
     * encoded words; see <a href='http://www.faqs.org/rfcs/rfc2047.html'>RFC
     * 2047</a> section 2). If the string contains non-whitespace sequences
     * longer than the maximum number of characters a line break is inserted at the whitespace
     * character following the sequence resulting in a line longer than the maximum number of
     * characters.
     *
     * @param s
     *            string to split.
     * @param usedCharacters
     *            number of characters already used up. Usually the number of
     *            characters for header field name plus colon and one space.
     * @param maxCharacters
     *            maximum number of characters
     * @return a multiple-line representation of the given string.
     */
    public static String fold(String s, int usedCharacters, int maxCharacters) {
        final int length = s.length();
        if (usedCharacters + length <= maxCharacters)
            return s;

        // created at the first line break inserted: without one, the result is s
        StringBuilder sb = null;

        // Never break before trailing whitespace nor after a whitespace only line:
        // that would write a line made only of whitespace (or start with a line break)
        int lastNonWspIdx = length - 1;
        while (lastNonWspIdx >= 0 && isWsp(s.charAt(lastNonWspIdx))) {
            lastNonWspIdx--;
        }

        int lastLineBreak = -usedCharacters;
        // where the current line starts: an inserted line break or a fold already in the value
        int lineStart = lastLineBreak;
        int wspIdx = indexOfWsp(s, 0);
        // The used characters (usually the field name and its colon) are text of the first line
        boolean lineHasText = wspIdx > 0 || usedCharacters > 0;
        // end of the whitespace run holding wspIdx, computed once per run
        int runEnd = -1;
        boolean runEndsWithFold = false;
        while (true) {
            if (wspIdx == length) {
                if (sb == null) {
                    return s;
                }
                sb.append(s, Math.max(0, lastLineBreak), length);
                return sb.toString();
            }

            int nextWspIdx = indexOfWsp(s, wspIdx + 1);
            if (wspIdx >= runEnd) {
                runEnd = endOfWspRun(s, wspIdx);
                runEndsWithFold = runEnd < length && s.charAt(runEnd) == '\r';
            }

            if (wspIdx > 0 && s.charAt(wspIdx - 1) == '\n') {
                // the value is already folded here: a new line starts with this whitespace,
                // breaking before it would write an empty line
                lineStart = wspIdx;
                lineHasText = false;
            } else if (nextWspIdx - lineStart > maxCharacters && lineHasText && wspIdx < lastNonWspIdx
                    && !runEndsWithFold) {
                if (sb == null) {
                    // room for the line breaks inserted, one per maxCharacters characters at most, within reason
                    sb = new StringBuilder(length + Math.min(3 * (length / Math.max(1, maxCharacters) + 1), 1024));
                }
                sb.append(s, Math.max(0, lastLineBreak), wspIdx);
                sb.append("\r\n");
                lastLineBreak = wspIdx;
                lineStart = wspIdx;
                lineHasText = false;
            }
            if (holdsText(s, wspIdx + 1, nextWspIdx)) {
                lineHasText = true;
            }

            wspIdx = nextWspIdx;
        }
    }

    /**
     * Index of the first character after the whitespace run starting at <code>index</code>.
     * When it is a fold already in the value, breaking in the run would write a whitespace only line.
     */
    private static int endOfWspRun(String s, int index) {
        int i = index;
        while (i < s.length() && isWsp(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean holdsText(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c != '\r' && c != '\n') {
                return true;
            }
        }
        return false;
    }

    /**
     * Splits the specified string into a multiple-line representation with
     * lines no longer than 76 characters (because the line might contain
     * encoded words; see <a href='http://www.faqs.org/rfcs/rfc2047.html'>RFC
     * 2047</a> section 2). If the string contains non-whitespace sequences
     * longer than 76 characters a line break is inserted at the whitespace
     * character following the sequence resulting in a line longer than 76
     * characters.
     *
     * @param s
     *            string to split.
     * @param usedCharacters
     *            number of characters already used up. Usually the number of
     *            characters for header field name plus colon and one space.
     * @return a multiple-line representation of the given string.
     */
    public static String fold(String s, int usedCharacters) {
        return fold(s, usedCharacters, DEFAULT_MAX_CHARACTERS);
    }

    /**
     * Unfold a multiple-line representation into a single line.
     *
     * @param s
     *            string to unfold.
     * @return unfolded string.
     */
    public static String unfold(String s) {
        final int length = s.length();
        for (int idx = 0; idx < length; idx++) {
            char c = s.charAt(idx);
            if (c == '\r' || c == '\n') {
                return unfold0(s, idx);
            }
        }

        return s;
    }

    /**
     Unfold and decode header value
     */
    public static String unscrambleHeaderValue(String headerValue) {
        return DecoderUtil.decodeEncodedWords(
            MimeUtil.unfold(headerValue),
            DecodeMonitor.SILENT);
    }

    private static String unfold0(String s, int crlfIdx) {
        final int length = s.length();
        StringBuilder sb = new StringBuilder(length);

        if (crlfIdx > 0) {
            sb.append(s, 0, crlfIdx);
        }

        int lastLineBreak = crlfIdx;
        for (int idx = crlfIdx + 1; idx < length; idx++) {
            char c = s.charAt(idx);
            if (c == '\r' || c == '\n') {
                if (idx > lastLineBreak + 1) {
                    sb.append(s, lastLineBreak + 1, idx);
                }
                lastLineBreak = idx;
            }
        }
        if (lastLineBreak < s.length() - 1 && s.length() > 0) {
            sb.append(s, lastLineBreak + 1, s.length());
        }

        return sb.toString();
    }

    private static int indexOfWsp(String s, int fromIndex) {
        final int len = s.length();
        for (int index = fromIndex; index < len; index++) {
            if (isWsp(s.charAt(index)))
                return index;
        }
        return len;
    }

    private static boolean isWsp(char c) {
        return c == ' ' || c == '\t';
    }

    private static synchronized int nextCounterValue() {
        return counter++;
    }

    private static final int INITIAL_YEAR = 1970;
    public static final DateTimeFormatter RFC822_DATE_FORMAT = rfc822DateFormat(true);

    /**
     * Writes the year in full: a reduced 4 digit year would keep its 4 rightmost digits only.
     */
    private static final DateTimeFormatter RFC822_DATE_PRINTER = rfc822DateFormat(false);

    private static DateTimeFormatter rfc822DateFormat(boolean reducedYear) {
        DateTimeFormatterBuilder builder = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .parseLenient()
            .appendText(DAY_OF_WEEK, dayOfWeek())
            .appendLiteral(", ")
            .appendValue(DAY_OF_MONTH, 1, 2, SignStyle.NOT_NEGATIVE)
            .appendLiteral(' ')
            .appendText(MONTH_OF_YEAR, monthOfYear())
            .appendLiteral(' ');
        if (reducedYear) {
            builder.appendValueReduced(YEAR, 4, 4, INITIAL_YEAR);
        } else {
            builder.appendValue(YEAR, 4, 10, SignStyle.NOT_NEGATIVE);
        }
        return builder
            .appendLiteral(' ')
            .appendValue(HOUR_OF_DAY, 2)
            .appendLiteral(':')
            .appendValue(MINUTE_OF_HOUR, 2)
            .appendLiteral(':')
            .appendValue(SECOND_OF_MINUTE, 2)
            .appendLiteral(' ')
            .appendOffset("+HHMM", "+0000")
            .toFormatter()
            .withZone(TimeZone.getDefault().toZoneId())
            .withLocale(Locale.US);
    }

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
}