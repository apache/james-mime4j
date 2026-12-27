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

package org.apache.james.mime4j.field.address;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

import org.apache.james.mime4j.codec.DecodeMonitor;
import org.apache.james.mime4j.codec.DecoderUtil;
import org.apache.james.mime4j.dom.address.Address;
import org.apache.james.mime4j.dom.address.AddressList;
import org.apache.james.mime4j.dom.address.DomainList;
import org.apache.james.mime4j.dom.address.Group;
import org.apache.james.mime4j.dom.address.Mailbox;
import org.apache.james.mime4j.stream.ParserCursor;
import org.apache.james.mime4j.stream.RawFieldParser;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.CharsetUtil;
import org.apache.james.mime4j.util.ContentUtil;

/**
 * Lenient (tolerant to non-critical format violations) builder for {@link Address}
 * and its subclasses.
 */
public class LenientAddressParser implements AddressParser {

    private static final int AT                = '@';
    private static final int OPENING_BRACKET   = '<';
    private static final int CLOSING_BRACKET   = '>';
    private static final int COMMA             = ',';
    private static final int COLON             = ':';
    private static final int SEMICOLON         = ';';

    private static final BitSet AT_AND_CLOSING_BRACKET = RawFieldParser.Delimiters.of(AT, CLOSING_BRACKET);
    private static final BitSet CLOSING_BRACKET_ONLY   = RawFieldParser.Delimiters.of(CLOSING_BRACKET);
    private static final BitSet COMMA_ONLY             = RawFieldParser.Delimiters.of(COMMA);
    private static final BitSet COLON_ONLY             = RawFieldParser.Delimiters.of(COLON);
    private static final BitSet SEMICOLON_ONLY         = RawFieldParser.Delimiters.of(SEMICOLON);
    // "@" too: route domains may follow each other with no comma ("@a@b:"), as for the strict parser
    private static final BitSet ROUTE_STOP             = RawFieldParser.Delimiters.of(COMMA, COLON, AT);
    private static final BitSet MAILBOX_STOP           = RawFieldParser.Delimiters.of(AT, OPENING_BRACKET);
    private static final BitSet ADDRESS_STOP           = RawFieldParser.Delimiters.of(COLON, AT, OPENING_BRACKET);
    private static final BitSet BRACKETED_ROUTE_STOP   = union(ROUTE_STOP, CLOSING_BRACKET_ONLY);
    private static final BitSet ADDRESS_IN_LIST_STOP   = union(ADDRESS_STOP, COMMA_ONLY);
    // The mailboxes of a group: the delimiters every group passes to parseMailboxes, built once
    private static final BitSet GROUP_MAILBOX_DELIMITERS = union(COMMA_ONLY, SEMICOLON_ONLY);
    private static final BitSet GROUP_MAILBOX_STOP       = union(MAILBOX_STOP, GROUP_MAILBOX_DELIMITERS);
    // What ends the domain of an address without angle brackets and the text after it, whatever the delimiters of the caller
    private static final BitSet ADDR_SPEC_DOMAIN_STOP    = RawFieldParser.Delimiters.of(COMMA, SEMICOLON, OPENING_BRACKET);

    /** The RFC 5322 specials but ".", which a plain (dot-atom) local part does not hold. */
    private static final String ADDRESS_SPECIALS       = "()<>[]:;@\\,\"";

    /**
     * Returns the union of a stop set with optional extra delimiters, sharing the
     * base set when there is nothing to add. The result is a snapshot that cannot change:
     * its masks are computed once, here, for all the words read up to it.
     */
    private static BitSet union(final BitSet base, final BitSet delimiters) {
        if (delimiters == null) {
            return base;
        }
        BitSet result = new BitSet();
        result.or(base);
        result.or(delimiters);
        return RawFieldParser.Delimiters.of(result);
    }

    public static final LenientAddressParser DEFAULT = new LenientAddressParser(DecodeMonitor.SILENT);

    private final DecodeMonitor monitor;
    private final RawFieldParser parser;

    protected LenientAddressParser(final DecodeMonitor monitor) {
        super();
        this.monitor = monitor;
        this.parser = new RawFieldParser();
    }

    /**
     * The searches for the ']' of a domain literal that failed in one parse: every '[' before the
     * index where such a search stopped has no ']' before that index either. A search from a later
     * '[' starts unescaped, as the earlier search went on after it, so it stops at the same index:
     * it is not repeated for each domain, which would be quadratic. Public entry points start a new
     * memo: parse a whole list with {@link #parseAddressList}.
     */
    private static final class UnclosedLiterals {
        private int until = -1;

        boolean isUnclosed(final int pos) {
            return pos < until;
        }

        void unclosedUntil(final int end) {
            until = end;
        }
    }

    /** Where a domain is read, which tells what the white space and the comments in it are. */
    private enum DomainPosition {
        /** All the pieces up to a delimiter are joined: the address is not sent to this domain. */
        ROUTE,
        /**
         * The domain goes up to the ">". White space between two pieces is kept, as one space: "a.b c"
         * and "a . b" are invalid domains, that a later validation can reject, rather than
         * valid-looking ones that the header does not hold. It is dropped after the "@", where a header
         * may be folded. The pieces around a comment are joined.
         */
        ANGLE_ADDRESS,
        /**
         * White space ends the domain, but before its first piece where it is dropped as above. A comment
         * ends it too, unless it is next to a "." or to a "@": the domain of "a@b@c" is "b@c", which is
         * invalid, rather than the valid-looking "b" that the sender did not write alone. The cursor is
         * then left on what follows them.
         */
        BARE_ADDRESS
    }

    String parseDomain(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return parseDomain(buf, cursor, delimiters, new UnclosedLiterals(), DomainPosition.ROUTE);
    }

    private String parseDomain(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
            final UnclosedLiterals unclosed, final DomainPosition position) {
        // The common domain is one run: it is kept as a String, read from the bytes in one copy,
        // and a builder is created only when a second piece comes
        String first = null;
        StringBuilder dst = null;
        boolean whiteSpace = false;
        boolean comment = false;
        while (!cursor.atEnd()) {
            char current = (char) (buf.byteAt(cursor.getPos()) & 0xff);
            if (delimiters != null && delimiters.get(current)) {
                break;
            } else if (CharsetUtil.isWhitespace(current)) {
                this.parser.skipWhiteSpace(buf, cursor);
                whiteSpace = true;
            } else if (current == '(') {
                this.parser.skipComment(buf, cursor);
                comment = true;
            } else if (position == DomainPosition.BARE_ADDRESS && first != null
                    && (whiteSpace || (comment && current != '.' && current != AT
                        && !endsWithDotOrAt(dst != null ? dst : first)))) {
                break;
            } else {
                if (whiteSpace && first != null && position != DomainPosition.ROUTE) {
                    if (dst == null) {
                        dst = builderOf(first, cursor);
                    }
                    dst.append(' ');
                }
                whiteSpace = false;
                comment = false;
                String literal = current == '[' && !unclosed.isUnclosed(cursor.getPos())
                    ? copyDomainLiteral(buf, cursor, unclosed)
                    : null;
                if (first == null) {
                    first = literal != null ? literal : this.parser.readContent(buf, cursor, delimiters);
                } else {
                    if (dst == null) {
                        dst = builderOf(first, cursor);
                    }
                    if (literal != null) {
                        dst.append(literal);
                    } else {
                        this.parser.copyContent(buf, cursor, delimiters, dst);
                    }
                }
            }
        }
        return joined(first, dst);
    }

    private static boolean endsWithDotOrAt(final CharSequence text) {
        if (text.length() == 0) {
            return false;
        }
        char last = text.charAt(text.length() - 1);
        return last == '.' || last == AT;
    }

    /**
     * Copies a domain literal up to its closing bracket: '(' and ')' are dtext there, not a comment
     * (RFC 5322 section 3.4.1). A quoted pair (obs-dtext, section 4.4) is the escaped character alone,
     * as for the strict parser: its backslash is dropped, and an escaped ']' does not close the
     * literal. A line break after a backslash is unfolded, the quoted pair applying to the character
     * after it. The delimiters of the caller (",", ";", "&gt;") are dtext too: a literal
     * "[x,y]" is one domain, as for the strict parser. Returns the literal once read. When no ']'
     * comes before another unescaped '[', which cannot be in a literal, reads nothing, records in
     * <code>unclosed</code> the index where the search stopped (that '[', or the upper bound) and
     * returns null: the domain is then copied up to the next delimiter.
     */
    private String copyDomainLiteral(final ByteSequence buf, final ParserCursor cursor,
                                     final UnclosedLiterals unclosed) {
        int from = cursor.getPos();
        int to = cursor.getUpperBound();
        for (int i = from + 1; i < to; i++) {
            char current = (char) (buf.byteAt(i) & 0xff);
            if (current == '\\') {
                i = skipLineBreaks(buf, i + 1, to);
                continue;
            }
            if (current == ']') {
                ByteArrayBuffer literal = new ByteArrayBuffer(i + 1 - from);
                for (int j = from; j <= i; j++) {
                    byte b = buf.byteAt(j);
                    if (b == '\\') {
                        j = skipLineBreaks(buf, j + 1, i);
                        if (j < i) {
                            literal.append(buf.byteAt(j));
                        }
                    } else if (b != '\r' && b != '\n') {
                        literal.append(b);
                    }
                }
                cursor.updatePos(i + 1);
                // UTF-8, as the other parts of the header
                return ContentUtil.decode(StandardCharsets.UTF_8, literal);
            }
            if (current == '[') {
                unclosed.unclosedUntil(i);
                return null;
            }
        }
        unclosed.unclosedUntil(to);
        return null;
    }

    /** Returns the index of the first byte from <code>from</code> that is not CR or LF, at most <code>to</code>. */
    private static int skipLineBreaks(final ByteSequence buf, final int from, final int to) {
        int i = from;
        while (i < to && (buf.byteAt(i) == '\r' || buf.byteAt(i) == '\n')) {
            i++;
        }
        return i;
    }

    DomainList parseRoute(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return parseRouteUntil(buf, cursor, union(ROUTE_STOP, delimiters), new UnclosedLiterals());
    }

    private DomainList parseRouteUntil(final ByteSequence buf, final ParserCursor cursor, final BitSet stopSet,
            final UnclosedLiterals unclosed) {
        List<String> domains = null;
        for (;;) {
            this.parser.skipAllWhiteSpace(buf, cursor);
            if (cursor.atEnd()) {
                break;
            }
            int pos = cursor.getPos();
            int current = (char) (buf.byteAt(pos) & 0xff);
            if (current == AT) {
                cursor.updatePos(pos + 1);
            } else {
                break;
            }
            String s = parseDomain(buf, cursor, stopSet, unclosed, DomainPosition.ROUTE);
            if (s != null && s.length() > 0) {
                if (domains == null) {
                    domains = new ArrayList<String>();
                }
                domains.add(s);
            }
            if (cursor.atEnd()) {
                break;
            }
            pos = cursor.getPos();
            current = (char) (buf.byteAt(pos) & 0xff);
            if (current == AT) {
                // the next route domain, consumed at the top of the loop
                continue;
            } else if (current == COMMA) {
                cursor.updatePos(pos + 1);
                // obs-domain-list: a comma may be followed by empty elements ("@a,,@b:"),
                // or end the list ("@a,:"). Anything else is left for the caller.
                int afterComma = cursor.getPos();
                current = skipEmptyRouteElements(buf, cursor);
                if (current == COLON) {
                    cursor.updatePos(cursor.getPos() + 1);
                    break;
                } else if (current != AT) {
                    cursor.updatePos(afterComma);
                }
            } else if (current == COLON) {
                cursor.updatePos(pos + 1);
                break;
            } else {
                break;
            }
        }
        return domains != null ? new DomainList(domains) : null;
    }

    /**
     * Skips CFWS and commas. Returns the character the cursor then stands on, or -1 at the end.
     */
    private int skipEmptyRouteElements(final ByteSequence buf, final ParserCursor cursor) {
        for (;;) {
            this.parser.skipAllWhiteSpace(buf, cursor);
            if (cursor.atEnd()) {
                return -1;
            }
            int pos = cursor.getPos();
            int current = (char) (buf.byteAt(pos) & 0xff);
            if (current != COMMA) {
                return current;
            }
            cursor.updatePos(pos + 1);
        }
    }

    private Mailbox createMailbox(
            final String name, final DomainList route, final String localPart, final String domain) {
        return new Mailbox(
                name != null ? DecoderUtil.decodeEncodedWords(name, this.monitor) : null, 
                        route, localPart, domain);
    }
    
    Mailbox parseMailboxAddress(
            final String openingText, final ByteSequence buf, final ParserCursor cursor) {
        return parseMailboxAddress(openingText, buf, cursor, new UnclosedLiterals());
    }

    private Mailbox parseMailboxAddress(final String openingText, final ByteSequence buf, final ParserCursor cursor,
            final UnclosedLiterals unclosed) {
        if (cursor.atEnd()) {
            return createMailbox(null, null, openingText, null);
        }
        int pos = cursor.getPos();
        char current = (char) (buf.byteAt(pos) & 0xff);
        if (current == OPENING_BRACKET) {
            cursor.updatePos(pos + 1);
        } else {
            return createMailbox(null, null, openingText, null);
        }
        DomainList domainList = parseRouteUntil(buf, cursor, BRACKETED_ROUTE_STOP, unclosed);
        String localPart = parseLocalPart(buf, cursor, AT_AND_CLOSING_BRACKET);
        if (cursor.atEnd()) {
            return createMailbox(openingText, domainList, localPart, null);
        }
        pos = cursor.getPos();
        current = (char) (buf.byteAt(pos) & 0xff);
        String domain;
        if (current == AT) {
            cursor.updatePos(pos + 1);
            domain = parseDomain(buf, cursor, CLOSING_BRACKET_ONLY, unclosed, DomainPosition.ANGLE_ADDRESS);
            if (cursor.atEnd()) {
                return createMailbox(openingText, domainList, localPart, domain);
            }
            pos = cursor.getPos();
            current = (char) (buf.byteAt(pos) & 0xff);
            if (current == CLOSING_BRACKET) {
                cursor.updatePos(pos + 1);
            } else {
                return createMailbox(openingText, domainList, localPart, domain);
            }
        } else if (current == CLOSING_BRACKET) {
            // <local> without domain: the address ends here
            cursor.updatePos(pos + 1);
            domain = null;
        } else {
            return createMailbox(openingText, domainList, localPart, null);
        }
        while (!cursor.atEnd()) {
            pos = cursor.getPos();
            current = (char) (buf.byteAt(pos) & 0xff);
            if (CharsetUtil.isWhitespace(current)) {
                this.parser.skipWhiteSpace(buf, cursor);
            } else if (current == '(') {
                this.parser.skipComment(buf, cursor);
            } else {
                break;
            }
        }
        return createMailbox(openingText, domainList, localPart, domain);
    }

    /**
     * Like {@link RawFieldParser#parseValue}, but the unquoted whitespace around dots is not part
     * of the local part (RFC 5322 obs-local-part: <code>john . doe</code> is <code>john.doe</code>).
     */
    private static boolean holdsQuote(final ByteSequence buf, final int from, final int to) {
        for (int i = from; i < to; i++) {
            if (buf.byteAt(i) == '\"') {
                return true;
            }
        }
        return false;
    }

    private String parseLocalPart(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        // As in parseDomain: a builder only to join a second piece to the first
        String first = null;
        StringBuilder dst = null;
        boolean whitespace = false;
        while (!cursor.atEnd()) {
            char current = (char) (buf.byteAt(cursor.getPos()) & 0xff);
            if (delimiters != null && delimiters.get(current)) {
                break;
            } else if (CharsetUtil.isWhitespace(current)) {
                this.parser.skipWhiteSpace(buf, cursor);
                whitespace = true;
            } else if (current == '(') {
                this.parser.skipComment(buf, cursor);
            } else if (first == null) {
                // RFC 2047 section 5: no encoded word in an addr-spec
                first = current == '\"'
                    ? this.parser.readQuotedContent(buf, cursor, false)
                    : this.parser.readUnquotedContent(buf, cursor, delimiters);
                whitespace = false;
            } else {
                if (dst == null) {
                    dst = builderOf(first, cursor);
                }
                if (whitespace && dst.length() > 0 && current != '.' && dst.charAt(dst.length() - 1) != '.') {
                    dst.append(' ');
                }
                if (current == '\"') {
                    // RFC 2047 section 5: no encoded word in an addr-spec
                    this.parser.copyQuotedContent(buf, cursor, dst, false);
                } else {
                    this.parser.copyUnquotedContent(buf, cursor, delimiters, dst);
                }
                whitespace = false;
            }
        }
        return joined(first, dst);
    }

    /**
     * A group name is a phrase, in which RFC 2047 allows encoded words, as in display names.
     */
    private String decodeGroupName(final String name) {
        return name != null ? DecoderUtil.decodeEncodedWords(name, this.monitor) : null;
    }

    /**
     * A mailbox without domain whose bare local part keeps its encoded words decoded (MIME4J-253).
     * A decoded text holding a control character, such as CR or LF, or an RFC 5322 special, such as
     * "@", is not a plain local part: the encoded form is kept, so that the address cannot carry a
     * line break into a header it is written to, nor read as an address the header does not hold.
     */
    private Mailbox createMailbox(final String localPart) {
        if (localPart != null && localPart.length() > 0) {
            String decoded = DecoderUtil.decodeEncodedWords(localPart, this.monitor);
            return new Mailbox(null, null, isPlainLocalPart(decoded) ? decoded : localPart, null);
        } else {
            return null;
        }
    }

    private static boolean isPlainLocalPart(final String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x20 || c == 0x7f || ADDRESS_SPECIALS.indexOf(c) >= 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * A mailbox without domain, read from <code>buf</code> between <code>from</code> and
     * <code>to</code>, of which <code>openingText</code> is the value. As in the local@domain form, a
     * text holding a quoted string is read again as a local part: RFC 2047 section 5 forbids encoded
     * words in a quoted string, and the opening text decodes one that starts with "=?". Bare text
     * keeps its encoded words decoded (MIME4J-253).
     */
    private Mailbox createMailbox(final String openingText, final ByteSequence buf, final int from, final int to) {
        if (!holdsQuote(buf, from, to)) {
            return createMailbox(openingText);
        }
        String localPart = parseLocalPart(buf, new ParserCursor(from, to), null);
        return localPart.length() > 0 ? new Mailbox(null, null, localPart, null) : null;
    }

    /**
     * Parses the localPart @ domain form, the cursor being on the "@" and <code>openingText</code> the
     * value read from <code>start</code>. For where the domain ends, see
     * {@link DomainPosition#BARE_ADDRESS}. The text after it, up to the next "," or ";", is:
     * <ul>
     * <li>with the address, the display name of the angle address that ends it, as the sender should
     *  have quoted it: "a@b &lt;c@d&gt;", "a@b via List &lt;c@d&gt;"</li>
     * <li>kept in the domain otherwise: "a@b c@d", "a@b John" and "a@b [mailto:a@b]" are each one
     *  invalid address, that a later validation can reject, rather than the valid-looking a@b that
     *  the sender did not write alone</li>
     * </ul>
     */
    private Mailbox parseAddrSpec(final String openingText, final ByteSequence buf, final ParserCursor cursor,
            final int start, final BitSet delimiters, final UnclosedLiterals unclosed) {
        int pos = cursor.getPos();
        // Without joined whitespace nor quoted string, parsing it as a local part gives the
        // same text; a quoted string must be read again, as the opening text decodes one
        // that looks like an encoded word, which RFC 2047 section 5 forbids in an addr-spec
        String localPart = openingText.indexOf(' ') < 0 && !holdsQuote(buf, start, pos)
            ? openingText
            : parseLocalPart(buf, new ParserCursor(start, pos), null);
        cursor.updatePos(pos + 1);
        // The delimiters of the address lists and groups are already in the set: no union for each address
        BitSet stopSet = delimiters == COMMA_ONLY || delimiters == GROUP_MAILBOX_DELIMITERS
            ? ADDR_SPEC_DOMAIN_STOP
            : union(ADDR_SPEC_DOMAIN_STOP, delimiters);
        String domain = parseDomain(buf, cursor, stopSet, unclosed, DomainPosition.BARE_ADDRESS);
        if (cursor.atEnd() || (isDelimiter(buf, cursor, stopSet) && buf.byteAt(cursor.getPos()) != OPENING_BRACKET)) {
            return new Mailbox(null, null, localPart, domain);
        }
        int trailerStart = cursor.getPos();
        skipBracketedText(buf, cursor, unclosed);
        int textStart = cursor.getPos();
        // Only looks for its end: the value of the text is needed when it is a display name
        this.parser.skipAddressValue(buf, cursor, stopSet);
        if (!cursor.atEnd() && buf.byteAt(cursor.getPos()) == OPENING_BRACKET) {
            String trailer = this.parser.parseAddressValue(buf, new ParserCursor(textStart, cursor.getPos()), stopSet);
            String address = localPart + '@' + domain;
            Mailbox named = parseMailboxAddress(
                trailer.isEmpty() ? address : address + ' ' + trailer, buf, cursor, unclosed);
            if (!named.getLocalPart().isEmpty() || named.getDomain() != null) {
                return named;
            }
            // "a@b <>": the brackets hold no address, they are text as what follows them is
            while (!cursor.atEnd() && buf.byteAt(cursor.getPos()) != COMMA && buf.byteAt(cursor.getPos()) != SEMICOLON
                    && !isDelimiter(buf, cursor, delimiters)) {
                if (buf.byteAt(cursor.getPos()) == OPENING_BRACKET) {
                    cursor.updatePos(cursor.getPos() + 1);
                }
                this.parser.skipAddressValue(buf, cursor, stopSet);
            }
        }
        return new Mailbox(null, null, localPart, domain + ' ' + unfolded(buf, trailerStart, cursor.getPos()));
    }

    /**
     * The text from <code>from</code> to <code>to</code> as it is written, but for its line breaks and the
     * white space that ends it: its quotes and brackets still hold the delimiters that are in them.
     */
    private static String unfolded(final ByteSequence buf, final int from, final int to) {
        int end = to;
        while (end > from && CharsetUtil.isWhitespace((char) (buf.byteAt(end - 1) & 0xff))) {
            end--;
        }
        int lineBreak = from;
        while (lineBreak < end && buf.byteAt(lineBreak) != '\r' && buf.byteAt(lineBreak) != '\n') {
            lineBreak++;
        }
        if (lineBreak == end) {
            // Nothing to delete, nothing to copy
            return ContentUtil.decode(StandardCharsets.UTF_8, buf, from, end - from);
        }
        ByteArrayBuffer text = new ByteArrayBuffer(end - from);
        for (int i = from; i < end; i++) {
            byte b = buf.byteAt(i);
            if (b != '\r' && b != '\n') {
                text.append(b);
            }
        }
        return ContentUtil.decode(StandardCharsets.UTF_8, text);
    }

    private static boolean isDelimiter(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return delimiters != null && delimiters.get(buf.byteAt(cursor.getPos()) & 0xff);
    }

    /** Skips the "[...]" that may follow an address, such as the "[mailto:a@b]" of Outlook. */
    private void skipBracketedText(final ByteSequence buf, final ParserCursor cursor, final UnclosedLiterals unclosed) {
        while (!cursor.atEnd() && buf.byteAt(cursor.getPos()) == '[' && !unclosed.isUnclosed(cursor.getPos())
                && copyDomainLiteral(buf, cursor, unclosed) != null) {
            this.parser.skipAllWhiteSpace(buf, cursor);
        }
    }

    /**
     * Parses one mailbox. The cursor is then at the end, on one of the <code>delimiters</code>, or on what
     * ended the address: a ";" or a ",", or what follows the ">" of an angle address. A caller reading a
     * list checks what the cursor is on before it skips it.
     */
    public Mailbox parseMailbox(
            final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return parseMailbox(buf, cursor, delimiters, union(MAILBOX_STOP, delimiters), new UnclosedLiterals());
    }

    private Mailbox parseMailbox(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
            final BitSet stopSet, final UnclosedLiterals unclosed) {
        int start = cursor.getPos();
        String openingText = this.parser.parseAddressValue(buf, cursor, stopSet);
        if (cursor.atEnd()) {
            return createMailbox(openingText, buf, start, cursor.getPos());
        }
        int pos = cursor.getPos();
        char current = (char) (buf.byteAt(pos) & 0xff);
        if (current == OPENING_BRACKET) {
            // name <localPart @ domain> form
            return parseMailboxAddress(openingText, buf, cursor, unclosed);
        } else if (current == AT) {
            // localPart @ domain form
            return parseAddrSpec(openingText, buf, cursor, start, delimiters, unclosed);
        } else {
            return createMailbox(openingText, buf, start, cursor.getPos());
        }
    }

    public Mailbox parseMailbox(final CharSequence text) {
        ByteSequence raw = ContentUtil.encode(text);
        ParserCursor cursor = new ParserCursor(0, raw.length());
        return parseMailbox(raw, cursor, null);
    }

    List<Mailbox> parseMailboxes(
            final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return parseMailboxes(buf, cursor, delimiters, new UnclosedLiterals());
    }

    private List<Mailbox> parseMailboxes(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
            final UnclosedLiterals unclosed) {
        BitSet bitset;
        BitSet mailboxStop;
        if (delimiters == SEMICOLON_ONLY) {
            bitset = GROUP_MAILBOX_DELIMITERS;
            mailboxStop = GROUP_MAILBOX_STOP;
        } else {
            bitset = union(COMMA_ONLY, delimiters);
            mailboxStop = union(MAILBOX_STOP, bitset);
        }
        List<Mailbox> mboxes = new ArrayList<Mailbox>();
        while (!cursor.atEnd()) {
            int pos = cursor.getPos();
            int current = (char) (buf.byteAt(pos) & 0xff);
            if (delimiters != null && delimiters.get(current)) {
                break;
            } else if (current == COMMA) {
                cursor.updatePos(pos + 1);
            } else {
                Mailbox mbox = parseMailbox(buf, cursor, bitset, mailboxStop, unclosed);
                if (mbox != null) {
                    mboxes.add(mbox);
                }
            }
        }
        return mboxes;
    }

    public Group parseGroup(final ByteSequence buf, final ParserCursor cursor) {
        String name = this.parser.parseAddressValue(buf, cursor, COLON_ONLY);
        if (cursor.atEnd()) {
            return new Group(decodeGroupName(name), Collections.<Mailbox>emptyList());
        }
        int pos = cursor.getPos();
        int current = (char) (buf.byteAt(pos) & 0xff);
        if (current == COLON) {
            cursor.updatePos(pos + 1);
        }
        List<Mailbox> mboxes = parseMailboxes(buf, cursor, SEMICOLON_ONLY);
        return new Group(decodeGroupName(name), mboxes);
    }

    public Group parseGroup(final CharSequence text) {
        ByteSequence raw = ContentUtil.encode(text);
        ParserCursor cursor = new ParserCursor(0, raw.length());
        return parseGroup(raw, cursor);
    }

    /**
     * Parses one address. The cursor is then at the end, on one of the <code>delimiters</code>, or on what
     * ended the address: a ";" or a ",", or what follows the ">" of an angle address. A caller reading a
     * list checks what the cursor is on before it skips it.
     */
    public Address parseAddress(
            final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters) {
        return parseAddress(buf, cursor, delimiters, union(ADDRESS_STOP, delimiters), new UnclosedLiterals());
    }

    private Address parseAddress(final ByteSequence buf, final ParserCursor cursor, final BitSet delimiters,
            final BitSet stopSet, final UnclosedLiterals unclosed) {
        int start = cursor.getPos();
        String openingText = this.parser.parseAddressValue(buf, cursor, stopSet);
        if (cursor.atEnd()) {
            return createMailbox(openingText, buf, start, cursor.getPos());
        }
        int pos = cursor.getPos();
        char current = (char) (buf.byteAt(pos) & 0xff);
        if (current == OPENING_BRACKET) {
            // name <localPart @ domain> form
            return parseMailboxAddress(openingText, buf, cursor, unclosed);
        } else if (current == AT) {
            // localPart @ domain form
            return parseAddrSpec(openingText, buf, cursor, start, delimiters, unclosed);
        } else if (current == COLON) {
            // group-name: localPart @ domain, name <localPart @ domain>; form
            cursor.updatePos(pos + 1);
            List<Mailbox> mboxes = parseMailboxes(buf, cursor, SEMICOLON_ONLY, unclosed);
            if (!cursor.atEnd()) {
                pos = cursor.getPos();
                current = (char) (buf.byteAt(pos) & 0xff);
                if (current == SEMICOLON) {
                    cursor.updatePos(pos + 1);
                }
            }
            return new Group(decodeGroupName(openingText), mboxes);
        } else {
            return createMailbox(openingText, buf, start, cursor.getPos());
        }
    }

    public Address parseAddress(final CharSequence text) {
        ByteSequence raw = ContentUtil.encode(text);
        ParserCursor cursor = new ParserCursor(0, raw.length());
        return parseAddress(raw, cursor, null);
    }

    public AddressList parseAddressList(final ByteSequence buf, final ParserCursor cursor) {
        List<Address> addresses = new ArrayList<Address>();
        UnclosedLiterals unclosed = new UnclosedLiterals();
        for (;;) {
            // A separator is skipped whatever the white space and comments before it
            this.parser.skipAllWhiteSpace(buf, cursor);
            if (cursor.atEnd()) {
                break;
            }
            int pos = cursor.getPos();
            int current = (char) (buf.byteAt(pos) & 0xff);
            if (current == COMMA || current == SEMICOLON) {
                // ";" too, the list separator of some senders: the one ending a group is read with it
                cursor.updatePos(pos + 1);
            } else {
                Address address = parseAddress(buf, cursor, COMMA_ONLY, ADDRESS_IN_LIST_STOP, unclosed);
                if (address != null) {
                    addresses.add(address);
                }
            }
        }
        return new AddressList(addresses, false);
    }

    public AddressList parseAddressList(final CharSequence text) {
        ByteSequence raw = ContentUtil.encode(text);
        ParserCursor cursor = new ParserCursor(0, raw.length());
        return parseAddressList(raw, cursor);
    }

    /**
     * The capacity of a builder for what is left under the cursor, capped: a domain or a local part is short.
     */
    private static int initialCapacity(final ParserCursor cursor) {
        return Math.max(16, Math.min(64, cursor.getUpperBound() - cursor.getPos()));
    }

    /**
     * A builder holding the first piece of a domain or a local part, to which more pieces are joined.
     */
    private static StringBuilder builderOf(final String first, final ParserCursor cursor) {
        // The capacity the builder had before it was created lazily, unless the first piece is
        // longer: a long token grows through the same sizes, no larger arrays
        return new StringBuilder(Math.max(initialCapacity(cursor), first.length() + 16)).append(first);
    }

    private static String joined(final String first, final StringBuilder dst) {
        if (dst != null) {
            return dst.toString();
        }
        return first != null ? first : "";
    }

}
