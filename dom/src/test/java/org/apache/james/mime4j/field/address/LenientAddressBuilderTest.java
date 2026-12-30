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

import org.apache.james.mime4j.codec.DecodeMonitor;
import org.apache.james.mime4j.dom.address.Address;
import org.apache.james.mime4j.dom.address.AddressList;
import org.apache.james.mime4j.dom.address.DomainList;
import org.apache.james.mime4j.dom.address.Group;
import org.apache.james.mime4j.dom.address.Mailbox;
import org.apache.james.mime4j.dom.address.MailboxList;
import org.apache.james.mime4j.stream.ParserCursor;
import org.apache.james.mime4j.stream.RawFieldParser;
import org.apache.james.mime4j.util.ByteSequence;
import org.apache.james.mime4j.util.ContentUtil;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class LenientAddressBuilderTest {

    private LenientAddressParser parser;

    @Before
    public void setUp() throws Exception {
        parser = LenientAddressParser.DEFAULT;
    }

    @Test
    public void testParseDomain() throws Exception {
        String s = "machine (comment).  example (dot). com  ; more stuff";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        String domain = parser.parseDomain(raw, cursor, RawFieldParser.INIT_BITSET(';'));
        Assert.assertEquals("machine.example.com", domain);
    }

    @Test
    public void testParseMailboxAddress() throws Exception {
        String s = "<  some  one @ some host . some where . com >";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox mailbox = parser.parseMailboxAddress(null, raw, cursor);
        Assert.assertEquals("some one@some host . some where . com", mailbox.getAddress());
    }

    @Test
    public void testParseMailboxNullAddress() throws Exception {
        String s = "<>";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox mailbox = parser.parseMailboxAddress(null, raw, cursor);
        Assert.assertEquals("", mailbox.getAddress());
    }

    @Test
    public void testParseMailboxEmptyAddress() throws Exception {
        String s = "<    >";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox mailbox = parser.parseMailboxAddress(null, raw, cursor);
        Assert.assertEquals("", mailbox.getAddress());
    }

    @Test
    public void testParseAddressQuotedLocalPart() throws Exception {
        String s = "<  \"some  one\"   @ some host . some where . com >";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox mailbox = parser.parseMailboxAddress(null, raw, cursor);
        Assert.assertEquals("some  one@some host . some where . com", mailbox.getAddress());
    }

    @Test
    public void testEmbeddedQuotes() throws Exception {
        String s = "=?utf-8?Q?\"Dupont,_Gr=C3=A9goire\" <greg@gmail.com>";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Address address = parser.parseAddress(raw, cursor, RawFieldParser.INIT_BITSET(','));
        Assert.assertNotNull(address);
        Assert.assertTrue(address instanceof Mailbox);
        Mailbox mailbox = (Mailbox) address;
        Assert.assertEquals("greg@gmail.com", mailbox.getAddress());
        Assert.assertEquals("=?utf-8?Q?Dupont,_Gr=C3=A9goire", mailbox.getName());
    }

    @Test // MIME4J-327
    public void testNameUTF8Support() throws Exception {
        String s = "\"시험\" <koreantest@example.com>";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, raw.length());

        Address address = parser.parseAddress(raw, cursor, RawFieldParser.INIT_BITSET(','));
        Assert.assertNotNull(address);
        Assert.assertTrue(address instanceof Mailbox);
        Mailbox mailbox = (Mailbox) address;
        Assert.assertEquals("시험", mailbox.getName());
        Assert.assertEquals("koreantest@example.com", mailbox.getAddress());
    }

    @Test
    public void shouldTolerateMalformedEncoding() throws Exception {
        String s = "\"=?windows-1251?B?onsonsmekqixrbahkinyv?=\" <atfilpd@louisphaethon.co.ua>";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox address = (Mailbox) parser.parseAddress(raw, cursor, RawFieldParser.INIT_BITSET(','));

        Assert.assertEquals("atfilpd@louisphaethon.co.ua", address.getAddress());
        Assert.assertEquals("ў{(ћЙћ’Ё±\u00AD¶Ў’)т", address.getName());
    }

    @Test
    public void testParseAddressTruncated() throws Exception {
        String s = "<  some  one  ";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox mailbox = parser.parseMailboxAddress(null, raw, cursor);
        Assert.assertEquals("some one", mailbox.getAddress());
    }

    @Test
    public void testParseAddressTrailingComments() throws Exception {
        String s = "< someone@somehost.somewhere.com  > (garbage) ; ";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox mailbox = parser.parseMailboxAddress(null, raw, cursor);
        Assert.assertEquals("someone@somehost.somewhere.com", mailbox.getAddress());
        Assert.assertEquals(';', raw.byteAt(cursor.getPos()));
    }

    @Test
    public void testParseAddressTrailingGarbage() throws Exception {
        String s = "< someone@somehost.somewhere.com  > garbage) ; ";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox mailbox = parser.parseMailboxAddress(null, raw, cursor);
        Assert.assertEquals("someone@somehost.somewhere.com", mailbox.getAddress());
        Assert.assertEquals('g', raw.byteAt(cursor.getPos()));
    }

    @Test
    public void testParseRoute() throws Exception {
        String s = "  @a, @b, @c :me@home";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        DomainList route = parser.parseRoute(raw, cursor, null);
        Assert.assertNotNull(route);
        Assert.assertEquals(3, route.size());
        Assert.assertEquals("a", route.get(0));
        Assert.assertEquals("b", route.get(1));
        Assert.assertEquals("c", route.get(2));
        Assert.assertEquals('m', raw.byteAt(cursor.getPos()));
    }

    @Test
    public void testParseRouteWithEmptyElement() throws Exception {
        Mailbox mailbox = parser.parseMailbox("<@a,,@b:c@d>");
        Assert.assertEquals("c", mailbox.getLocalPart());
        Assert.assertEquals("d", mailbox.getDomain());
        DomainList route = mailbox.getRoute();
        Assert.assertNotNull(route);
        Assert.assertEquals(2, route.size());
        Assert.assertEquals("a", route.get(0));
        Assert.assertEquals("b", route.get(1));

        AddressList list = parser.parseAddressList("x <@a, ,@b:c@d>, e@f");
        Assert.assertEquals(2, list.size());
        Assert.assertEquals("c@d", ((Mailbox) list.get(0)).getAddress());
        Assert.assertEquals("e@f", ((Mailbox) list.get(1)).getAddress());
    }

    @Test
    public void testParseRouteEndingWithComma() throws Exception {
        Mailbox mailbox = parser.parseMailbox("<@a, (x) ,:c@d>");
        Assert.assertEquals("c@d", mailbox.getAddress());
        Assert.assertEquals(1, mailbox.getRoute().size());
        Assert.assertEquals("a", mailbox.getRoute().get(0));
    }

    @Test
    public void testParseRouteEmptyElementsMatchStrictParser() throws Exception {
        String[] inputs = {"<@a,,@b:c@d>", "<@a, ,@b:c@d>", "<@a,(x),@b:c@d>", "<@a,,,@b,,@e:c@d>",
            "x <@a,,@b:c@d>"};
        for (String input : inputs) {
            Mailbox strict = DefaultAddressParser.DEFAULT.parseMailbox(input);
            Mailbox lenient = parser.parseMailbox(input);
            Assert.assertEquals(input, strict.getAddress(), lenient.getAddress());
            Assert.assertEquals(input, strict.getRoute().toRouteString(), lenient.getRoute().toRouteString());
        }
    }

    @Test
    public void testParseRouteCommaNotFollowedByDomainKeepsCursor() throws Exception {
        String s = "@a,,b";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        DomainList route = parser.parseRoute(raw, cursor, null);
        Assert.assertEquals(1, route.size());
        Assert.assertEquals(3, cursor.getPos());
    }

    @Test
    public void testParseRouteEmptyElementsBeforeColonConsumeTheColon() throws Exception {
        String s = "@a,,:x";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        DomainList route = parser.parseRoute(raw, cursor, null);
        Assert.assertEquals(1, route.size());
        Assert.assertEquals(5, cursor.getPos());
    }

    @Test
    public void testParseAddressStartingWithAt() throws Exception {
        String s = "<@somehost.com@somehost.com>";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        Mailbox mailbox = parser.parseMailboxAddress(null, raw, cursor);
        Assert.assertEquals("", mailbox.getLocalPart());
        Assert.assertEquals(null, mailbox.getDomain());
        DomainList route = mailbox.getRoute();
        Assert.assertNotNull(route);
        Assert.assertEquals(2, route.size());
        Assert.assertEquals("somehost.com", route.get(0));
        Assert.assertEquals("somehost.com", route.get(1));
    }

    @Test
    public void testParseRouteDomainsSeparatedByAtMatchStrictParser() throws Exception {
        String[] inputs = {"<@a@[x,y]:b@c>", "<@a@[x:y]:b@c>", "x <@a@b@[x,y]:b@c>", "<@a @b:b@c>",
            "<@a(x)@b,,@d:b@c>"};
        for (String input : inputs) {
            Mailbox strict = DefaultAddressParser.DEFAULT.parseMailbox(input);
            Mailbox lenient = parser.parseMailbox(input);
            Assert.assertEquals(input, "b@c", strict.getAddress());
            Assert.assertEquals(input, strict.getAddress(), lenient.getAddress());
            Assert.assertEquals(input, strict.getRoute().toRouteString(), lenient.getRoute().toRouteString());
        }
    }

    @Test
    public void testParseRouteEmptyDomainsBetweenAtsAreDropped() throws Exception {
        Mailbox mailbox = parser.parseMailbox("<@@a@@b:b@c>");
        Assert.assertEquals("b@c", mailbox.getAddress());
        Assert.assertEquals("@a,@b", mailbox.getRoute().toRouteString());
    }

    @Test
    public void testParseNoRoute() throws Exception {
        String s = "stuff";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());

        DomainList route = parser.parseRoute(raw, cursor, null);
        Assert.assertNull(route);
    }

    @Test
    public void testParseMailbox() throws Exception {
        Mailbox mailbox1 = parser.parseMailbox("John Doe <jdoe@machine(comment).  example>");
        Assert.assertEquals("John Doe", mailbox1.getName());
        Assert.assertEquals("jdoe", mailbox1.getLocalPart());
        Assert.assertEquals("machine. example", mailbox1.getDomain());

        Mailbox mailbox2 = parser.parseMailbox("Mary Smith \t    \t\t  <mary@example.net>");
        Assert.assertEquals("Mary Smith", mailbox2.getName());
        Assert.assertEquals("mary", mailbox2.getLocalPart());
        Assert.assertEquals("example.net", mailbox2.getDomain());

        Mailbox mailbox3 = parser.parseMailbox("john.doe@acme.org");
        Assert.assertNull(mailbox3.getName());
        Assert.assertEquals("john.doe@acme.org", mailbox3.getAddress());

        Mailbox mailbox4 = parser.parseMailbox("Mary Smith <mary@example.net>");
        Assert.assertEquals("Mary Smith", mailbox4.getName());
        Assert.assertEquals("mary@example.net", mailbox4.getAddress());

        // non-ascii should be allowed in quoted strings
        Mailbox mailbox5 = parser.parseMailbox(
                "\"Hans M\374ller\" <hans.mueller@acme.org>");
        Assert.assertEquals("Hans M\374ller", mailbox5.getName());
        Assert.assertEquals("hans.mueller@acme.org", mailbox5.getAddress());

        // UTF8 should be allowed in atoms too now
        Mailbox mailbox6 = parser.parseMailbox(
                "<dr.müller@dr-müller-lüdenscheid.de>");
        Assert.assertEquals("dr.müller@dr-müller-lüdenscheid.de", mailbox6.getAddress());
    }

    @Test
    public void testParseMailboxEncoded() throws ParseException {
        Mailbox mailbox1 = parser.parseMailbox("=?ISO-8859-1?B?c3R1ZmY=?= <stuff@localhost.localdomain>");
        Assert.assertEquals("stuff", mailbox1.getName());
        Assert.assertEquals("stuff", mailbox1.getLocalPart());
        Assert.assertEquals("localhost.localdomain", mailbox1.getDomain());
    }

    @Test
    public void testParseMailboxEncodedLocalPart() throws ParseException {
        Mailbox mailbox1 = parser.parseMailbox("=?utf-8?B?S8OlcmUuU8OmdHJl?=");
        Assert.assertEquals("Kåre.Sætre", mailbox1.getLocalPart());
    }

    @Test
    public void testParseMailboxEncodedLocalPartDecodingToAMailboxIsNotDecoded() throws ParseException {
        // "\"Kåre Sætre\" <ks@domain.com>" in base64
        String encoded = "=?utf-8?B?IkvDpXJlIFPDpnRyZSIgPGtzQGRvbWFpbi5jb20+?=";
        Mailbox mailbox1 = parser.parseMailbox(encoded);
        Assert.assertEquals(encoded, mailbox1.getLocalPart());
        Assert.assertNull(mailbox1.getDomain());
    }

    @Test
    public void testParseMailboxNonASCII() throws Exception {
        Mailbox mailbox1 = parser.parseMailbox(
                "Hans M\374ller <hans.mueller@acme.org>");
        Assert.assertEquals("Hans M\374ller", mailbox1.getName());
        Assert.assertEquals("hans.mueller@acme.org", mailbox1.getAddress());
    }

    @Test
    public void testParseAddressListNonASCII() throws Exception {
        String wire = "Gr\u00fc\u00dfe <hans.mueller@acme.org>";
        Mailbox parsed = parser.parseAddressList(wire).flatten().get(0);
        Assert.assertEquals("Gr\u00fc\u00dfe", parsed.getName());
        Assert.assertEquals("hans.mueller@acme.org", parsed.getAddress());
    }

    @Test
    public void testParseAddressNonASCII() throws Exception {
        String wire = "Gr\u00fc\u00dfe <hans.mueller@acme.org>";
        Mailbox parsed = (Mailbox) parser.parseAddress(wire);
        Assert.assertEquals("Gr\u00fc\u00dfe", parsed.getName());
        Assert.assertEquals("hans.mueller@acme.org", parsed.getAddress());
    }

    @Test
    public void testParseGroupNonASCII() throws Exception {
        String wire = "Gr\u00fc\u00dfe: hans.mueller@acme.org;";
        Group group = parser.parseGroup(wire);
        Assert.assertEquals("Gr\u00fc\u00dfe", group.getName());
        Assert.assertEquals("hans.mueller@acme.org", group.getMailboxes().get(0).getAddress());
    }

    @Test
    public void testParsePartialQuotes() throws Exception {
        Mailbox mailbox1 = parser.parseMailbox(
                "Hans \"M\374ller\" is a good fella <hans.mueller@acme.org>");
        Assert.assertEquals("Hans M\374ller is a good fella", mailbox1.getName());
        Assert.assertEquals("hans.mueller@acme.org", mailbox1.getAddress());
    }

    @Test
    public void testParseMailboxObsoleteSynatax() throws Exception {
        Mailbox mailbox1 = parser.parseMailbox("< (route)(obsolete) " +
                "@host1.domain1 , @host2 . domain2:  foo@bar.org>");
        Assert.assertEquals(null, mailbox1.getName());
        Assert.assertEquals("foo", mailbox1.getLocalPart());
        Assert.assertEquals("bar.org", mailbox1.getDomain());
        DomainList domainList = mailbox1.getRoute();
        Assert.assertNotNull(domainList);
        Assert.assertEquals(2, domainList.size());
        Assert.assertEquals("host1.domain1", domainList.get(0));
        Assert.assertEquals("host2.domain2", domainList.get(1));
    }

    @Test
    public void testParseMailboxEmpty() throws Exception {
        Mailbox mailbox1 = parser.parseMailbox("  ");
        Assert.assertNull(mailbox1);
    }

    @Test
    public void testParseMailboxList() throws Exception {
        String s = "a , b, ,,, c, d,;garbage";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        List<Mailbox> mailboxes = parser.parseMailboxes(raw, cursor, RawFieldParser.INIT_BITSET(';'));
        Assert.assertEquals(4, mailboxes.size());

        Mailbox mailbox1 = mailboxes.get(0);
        Assert.assertEquals("a", mailbox1.getAddress());
        Mailbox mailbox2 = mailboxes.get(1);
        Assert.assertEquals("b", mailbox2.getAddress());
        Mailbox mailbox3 = mailboxes.get(2);
        Assert.assertEquals("c", mailbox3.getAddress());
        Mailbox mailbox4 = mailboxes.get(3);
        Assert.assertEquals("d", mailbox4.getAddress());
        Assert.assertEquals(';', raw.byteAt(cursor.getPos()));
    }

    @Test
    public void testParseMailboxListEmpty() throws Exception {
        String s = "   ";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        List<Mailbox> mailboxes = parser.parseMailboxes(raw, cursor, RawFieldParser.INIT_BITSET(';'));
        Assert.assertEquals(0, mailboxes.size());
    }

    @Test
    public void testParseGroup() throws Exception {
        String s = "group: john.doe@acme.org, Mary Smith <mary@example.net>";
        ByteSequence raw = ContentUtil.encode(s);
        ParserCursor cursor = new ParserCursor(0, s.length());
        Group group = parser.parseGroup(raw, cursor);
        Assert.assertEquals("group", group.getName());

        MailboxList mailboxes = group.getMailboxes();
        Assert.assertEquals(2, mailboxes.size());

        Mailbox mailbox1 = mailboxes.get(0);
        Assert.assertNull(mailbox1.getName());
        Assert.assertEquals("john.doe@acme.org", mailbox1.getAddress());

        Mailbox mailbox2 = mailboxes.get(1);
        Assert.assertEquals("Mary Smith", mailbox2.getName());
        Assert.assertEquals("mary@example.net", mailbox2.getAddress());
    }

    @Test
    public void testParseInvalidGroup() throws Exception {
        Group group = parser.parseGroup("john.doe@acme.org");
        Assert.assertEquals("john.doe@acme.org", group.getName());

        MailboxList mailboxes = group.getMailboxes();
        Assert.assertEquals(0, mailboxes.size());
    }

    @Test
    public void testParseAddress() throws Exception {
        Address address = parser.parseAddress("Mary Smith <mary@example.net>");
        Assert.assertTrue(address instanceof Mailbox);
        Mailbox mbox = (Mailbox) address;
        Assert.assertEquals("Mary Smith", mbox.getName());
        Assert.assertEquals("mary@example.net", mbox.getAddress());

        address = parser.parseAddress("group: Mary Smith <mary@example.net>;");
        Assert.assertTrue(address instanceof Group);
        Group group = (Group) address;
        Assert.assertEquals("group", group.getName());
        MailboxList mailboxes = group.getMailboxes();
        Assert.assertEquals(1, mailboxes.size());
        mbox = mailboxes.get(0);
        Assert.assertEquals("Mary Smith", mbox.getName());
        Assert.assertEquals("mary@example.net", mbox.getAddress());
    }

    @Test
    public void testParseAddressWithQuotedEmailAddressInName() throws Exception {
        Address address = parser.parseAddress("\"test@test.com\" <test@test.com>");
        Assert.assertTrue(address instanceof Mailbox);
        Assert.assertEquals("test@test.com", ((Mailbox) address).getName());
        Assert.assertEquals("test@test.com", ((Mailbox) address).getAddress());
    }

    @Test
    public void testParseAddressWithUnquotedEmailAddressInName() throws Exception {
        Address address = parser.parseAddress("test@test.com <test@test.com>");
        Assert.assertTrue(address instanceof Mailbox);
        Assert.assertEquals("test@test.com", ((Mailbox) address).getName());
        Assert.assertEquals("test@test.com", ((Mailbox) address).getAddress());
    }

    @Test
    public void testParseAddressList() throws Exception {
        AddressList addrList1 = parser.parseAddressList("John Doe <jdoe@machine(comment).  example>");
        Assert.assertEquals(1, addrList1.size());
        Mailbox mailbox1 = (Mailbox) addrList1.get(0);
        Assert.assertEquals("John Doe", mailbox1.getName());
        Assert.assertEquals("jdoe", mailbox1.getLocalPart());
        Assert.assertEquals("machine. example", mailbox1.getDomain());

        AddressList addrList2 = parser.parseAddressList("Mary Smith \t    \t\t  <mary@example.net>");
        Assert.assertEquals(1, addrList2.size());
        Mailbox mailbox2 = (Mailbox) addrList2.get(0);
        Assert.assertEquals("Mary Smith", mailbox2.getName());
        Assert.assertEquals("mary", mailbox2.getLocalPart());
        Assert.assertEquals("example.net", mailbox2.getDomain());
    }

    @Test
    public void testEmptyGroup() throws Exception {
        AddressList addrList = parser.parseAddressList("undisclosed-recipients:;");
        Assert.assertEquals(1, addrList.size());
        Group group = (Group) addrList.get(0);
        Assert.assertEquals(0, group.getMailboxes().size());
        Assert.assertEquals("undisclosed-recipients", group.getName());
    }

    @Test
    public void testMessyGroupAndMailbox() throws Exception {
        AddressList addrList = parser.parseAddressList(
                "Marketing  folks :  Jane Smith < jane @ example . net >," +
                        " \" Jack \\\"Jackie\\\" Jones \" < jjones@example.com > (comment(comment)); ,, (comment)  ," +
                        " <@example . net,@example(ignore\\)).com:(ignore)john@(ignore)example.net>");
        Assert.assertEquals(2, addrList.size());

        Group group = (Group) addrList.get(0);
        Assert.assertEquals("Marketing folks", group.getName());
        Assert.assertEquals(2, group.getMailboxes().size());

        Mailbox mailbox1 = group.getMailboxes().get(0);
        Mailbox mailbox2 = group.getMailboxes().get(1);

        Assert.assertEquals("Jane Smith", mailbox1.getName());
        Assert.assertEquals("jane", mailbox1.getLocalPart());
        Assert.assertEquals("example . net", mailbox1.getDomain());

        Assert.assertEquals(" Jack \"Jackie\" Jones ", mailbox2.getName());
        Assert.assertEquals("jjones", mailbox2.getLocalPart());
        Assert.assertEquals("example.com", mailbox2.getDomain());

        Mailbox mailbox = (Mailbox) addrList.get(1);
        Assert.assertEquals("john", mailbox.getLocalPart());
        Assert.assertEquals("example.net", mailbox.getDomain());
        Assert.assertEquals(2, mailbox.getRoute().size());
        Assert.assertEquals("example.net", mailbox.getRoute().get(0));
        Assert.assertEquals("example.com", mailbox.getRoute().get(1));
    }

    @Test
    public void testEmptyAddressList() throws Exception {
        Assert.assertEquals(0, parser.parseAddressList("").size());
        Assert.assertEquals(0, parser.parseAddressList("  \t   \t ").size());
        Assert.assertEquals(0, parser.parseAddressList("  \t  ,  , , ,,, , \t ").size());
    }

    @Test
    public void testSimpleForm() throws Exception {
        AddressList addrList = parser.parseAddressList("\"a b c d e f g\" (comment) @example.net");
        Assert.assertEquals(1, addrList.size());
        Mailbox mailbox = (Mailbox) addrList.get(0);
        Assert.assertEquals("a b c d e f g", mailbox.getLocalPart());
        Assert.assertEquals("example.net", mailbox.getDomain());
    }

    @Test
    public void testFlatten() throws Exception {
        AddressList addrList = parser.parseAddressList("dev : one@example.com, two@example.com; , ,,, marketing:three@example.com ,four@example.com;, five@example.com");
        Assert.assertEquals(3, addrList.size());
        Assert.assertEquals(5, addrList.flatten().size());
    }

    @Test
    public void testTortureTest() throws Exception {

        // Source: http://mailformat.dan.info/headers/from.html
        // (Commented out pending confirmation of legality--I think the local-part is illegal.)
        // AddressList.parse("\"Guy Macon\" <guymacon+\" http://www.guymacon.com/ \"00@spamcop.net>");

        // Taken mostly from RFC822.

        // Just make sure these are recognized as legal address lists;
        // there shouldn't be any aspect of the RFC that is tested here
        // but not in the other unit tests.

        parser.parseAddressList("Alfred Neuman <Neuman@BBN-TENEXA>");
        parser.parseAddressList("Neuman@BBN-TENEXA");
        parser.parseAddressList("\"George, Ted\" <Shared@Group.Arpanet>");
        parser.parseAddressList("Wilt . (the Stilt) Chamberlain@NBA.US");

        // NOTE: In RFC822 8.1.5, the following example did not have "Galloping Gourmet"
        // in double-quotes.  I can only assume this was a typo, since 6.2.4 specifically
        // disallows spaces in unquoted local-part.
        parser.parseAddressList("     Gourmets:  Pompous Person <WhoZiWhatZit@Cordon-Bleu>," +
                "                Childs@WGBH.Boston, \"Galloping Gourmet\"@" +
                "                ANT.Down-Under (Australian National Television)," +
                "                Cheapie@Discount-Liquors;," +
                "       Cruisers:  Port@Portugal, Jones@SEA;," +
                "         Another@Somewhere.SomeOrg");

        // NOTE: In RFC822 8.3.3, the following example ended with a lone ">" after
        // Tops-20-Host.  I can only assume this was a typo, since 6.1 clearly shows
        // ">" requires a matching "<".
        parser.parseAddressList("Important folk:" +
                "                   Tom Softwood <Balsa@Tree.Root>," +
                "                   \"Sam Irving\"@Other-Host;," +
                "                 Standard Distribution:" +
                "                   /main/davis/people/standard@Other-Host," +
                "                   \"<Jones>standard.dist.3\"@Tops-20-Host;");

        // The following are from a Usenet post by Dan J. Bernstein:
        // http://groups.google.com/groups?selm=1996Aug1418.21.01.28081%40koobera.math.uic.edu
        parser.parseAddressList("\":sysmail\"@  Some-Group.\t         Some-Org, Muhammed.(I am  the greatest) Ali @(the)Vegas.WBA");
        parser.parseAddressList("me@home.com (comment (nested (deeply\\))))");
        parser.parseAddressList("mailing list: me@home.com, route two <you@work.com>, them@play.com ;");

    }

    @Test
    public void angleAddrWithoutDomainShouldNotSwallowFollowingAddresses() {
        AddressList list = parser.parseAddressList("<postmaster>, alice@example.com, bob@example.com");

        Assert.assertEquals(3, list.size());
        Mailbox first = (Mailbox) list.get(0);
        Assert.assertEquals("postmaster", first.getLocalPart());
        Assert.assertNull(first.getDomain());
        Assert.assertEquals("alice@example.com", ((Mailbox) list.get(1)).getAddress());
        Assert.assertEquals("bob@example.com", ((Mailbox) list.get(2)).getAddress());
    }

    @Test
    public void angleAddrWithoutDomainShouldNotSwallowFollowingGroupMembers() {
        AddressList list = parser.parseAddressList("group: \"a\" <local>, \"b\" <b@example.com>;, c@example.com");

        Assert.assertEquals(2, list.size());
        Group group = (Group) list.get(0);
        Assert.assertEquals(2, group.getMailboxes().size());
        Assert.assertEquals("local", group.getMailboxes().get(0).getLocalPart());
        Assert.assertNull(group.getMailboxes().get(0).getDomain());
        Assert.assertEquals("b@example.com", group.getMailboxes().get(1).getAddress());
        Assert.assertEquals("c@example.com", ((Mailbox) list.get(1)).getAddress());
    }

    @Test
    public void emptyAngleAddressShouldReadBackFromTheFormatter() {
        for (String text : new String[] {"<", "<>", "name <>"}) {
            Mailbox mailbox = parser.parseMailbox(text);
            String encoded = AddressFormatter.DEFAULT.encode(mailbox);
            Mailbox readBack = parser.parseMailbox(encoded);

            Assert.assertNotNull(encoded, readBack);
            Assert.assertEquals(encoded, mailbox.getName(), readBack.getName());
            Assert.assertEquals(encoded, mailbox.getAddress(), readBack.getAddress());
        }
    }

    @Test
    public void groupNamesShouldBeDecoded() {
        AddressList list = parser.parseAddressList("=?ISO-8859-1?B?6SIiIg==?=:;, =?UTF-8?B?Ojrml6XmnKw=?=: a@example.com;");

        Assert.assertEquals("é\"\"\"", ((Group) list.get(0)).getName());
        Assert.assertEquals("::日本", ((Group) list.get(1)).getName());
        Assert.assertEquals("é", parser.parseGroup("=?ISO-8859-1?Q?=E9?=: a@example.com;").getName());
    }

    @Test
    public void whitespaceAroundDotsOfALocalPartShouldNotBeKept() {
        Assert.assertEquals("john.doe", parser.parseMailbox("john . doe@example.com").getLocalPart());
        Assert.assertEquals("john.doe", ((Mailbox) parser.parseAddress("john . doe@example.com")).getLocalPart());
        Assert.assertEquals("john.doe", parser.parseMailbox("John <john . doe@example.com>").getLocalPart());

        AddressList list = parser.parseAddressList("a@b.c, john . doe @example.com");
        Assert.assertEquals("john.doe", ((Mailbox) list.get(1)).getLocalPart());
    }

    @Test
    public void quotedWhitespaceOfALocalPartShouldBeKept() {
        Assert.assertEquals("john . doe", parser.parseMailbox("\"john . doe\"@example.com").getLocalPart());
    }

    @Test
    public void parenthesisInADomainLiteralShouldNotStartAComment() throws Exception {
        String value = "user@[192.168.0.(1], other@example.com";
        AddressList lenient = parser.parseAddressList(value);
        AddressList strict = DefaultAddressParser.DEFAULT.parseAddressList(value);

        Assert.assertEquals(2, strict.flatten().size());
        Assert.assertEquals(2, lenient.flatten().size());
        Assert.assertEquals(strict.flatten().get(0).getDomain(), lenient.flatten().get(0).getDomain());
        Assert.assertEquals("other@example.com", lenient.flatten().get(1).getAddress());
        Assert.assertEquals("[1.2.3.4]", parser.parseMailbox("John <john@[1.2.3.4]>").getDomain());
    }

    @Test
    public void nonAsciiDomainLiteralShouldBeDecodedAsUtf8() throws Exception {
        String value = "a@[é], b@example.com";
        ByteSequence raw = ContentUtil.encode(value);

        AddressList list = parser.parseAddressList(raw, new ParserCursor(0, raw.length()));

        Assert.assertEquals("[é]", ((Mailbox) list.get(0)).getDomain());
        Assert.assertEquals("b@example.com", ((Mailbox) list.get(1)).getAddress());
    }

    @Test
    public void formattedLocalPartShouldNotLoseItsContent() {
        // The parser deletes a bare CR, as MimeUtil#unfold does: build the local part directly
        Mailbox parsed = new Mailbox("\\\r", null);
        String encoded = AddressFormatter.DEFAULT.encode(parsed);
        Mailbox again = (Mailbox) parser.parseAddressList(encoded).get(0);

        Assert.assertEquals(-1, encoded.indexOf('\r'));
        Assert.assertEquals(parsed.getLocalPart().replace("\r", ""), again.getLocalPart());
    }

    @Test
    public void displayNameWhitespaceShouldReadBackFromTheFormatter() {
        for (String name : new String[] {"J  J", " a", "D ", "N\tD", "\tDo   ", "John Doe"}) {
            String encoded = AddressFormatter.DEFAULT.encode(new Mailbox(name, "a", "example.com"));

            Assert.assertEquals(encoded, name, parser.parseMailbox(encoded).getName());
            String group = AddressFormatter.DEFAULT.encode(new Group(name, new MailboxList(new ArrayList<>(), true)));
            Assert.assertEquals(group, name, ((Group) parser.parseAddressList(group).get(0)).getName());
        }
        Assert.assertEquals("John Doe <a@example.com>", AddressFormatter.DEFAULT.encode(new Mailbox("John Doe", "a", "example.com")));
    }

    @Test
    public void aDomainNeutralizedToNothingShouldNotLeaveAnAt() {
        Mailbox parsed = (Mailbox) parser.parseAddress("@\"");
        String encoded = AddressFormatter.DEFAULT.encode(parsed);

        Assert.assertEquals("<>", encoded);
        Assert.assertEquals("a", AddressFormatter.DEFAULT.encode(new Mailbox("a", ",;")));
        Assert.assertEquals("John <a>", AddressFormatter.DEFAULT.encode(new Mailbox("John", "a", "<>")));
    }

    @Test(timeout = 2000)
    public void parseAddressListShouldBeLinearOnManyUnclosedDomainLiterals() {
        StringBuilder sb = new StringBuilder("a@b");
        for (int i = 0; i < 100000; i++) {
            sb.append("[x .");
        }
        AddressList list = parser.parseAddressList(sb);
        Assert.assertEquals(1, list.size());
        Assert.assertEquals("b[x .[x .[x", ((Mailbox) list.get(0)).getDomain().substring(0, 11));
    }

    @Test(timeout = 5000)
    public void parseAddressListShouldBeLinearOnEscapedCommasAfterUnclosedDomainLiterals() {
        // each unit alone, and alternated with domains of another delimiter set
        String[] units = {"a@[\\,", "g:a@[\\;", "a@[ \\,", "a@[\\\r\n,", "<a@[\\>", "a@[\\,<b@[x>"};
        for (String unit : units) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 20000; i++) {
                sb.append(unit);
            }
            AddressList list = parser.parseAddressList(sb);
            if (unit.equals("a@[\\,")) {
                Assert.assertEquals(20000, list.size());
                Assert.assertEquals("[\\", ((Mailbox) list.get(0)).getDomain());
            }
        }
    }

    private static String describe(AddressList list) {
        StringBuilder sb = new StringBuilder();
        for (Address address : list) {
            sb.append(sb.length() == 0 ? "" : " | ");
            if (address instanceof Group) {
                Group group = (Group) address;
                sb.append(group.getName()).append(":{")
                    .append(describe(new AddressList(new ArrayList<Address>(group.getMailboxes()), true))).append('}');
            } else {
                Mailbox mailbox = (Mailbox) address;
                sb.append(mailbox.getName() == null ? "" : mailbox.getName() + " ")
                    .append('<').append(mailbox.getAddress()).append('>');
            }
        }
        return sb.toString();
    }

    @Test
    public void theDomainOfAnAddrSpecShouldEndBeforeTheNextAddress() {
        String[][] expectations = {
            // an address as the display name
            {"bob@d.tld <alice@e.tld>", "bob@d.tld <alice@e.tld>"},
            {"bob@d.tld<alice@e.tld>, c@d", "bob@d.tld <alice@e.tld> | <c@d>"},
            {"bob@d.tld (x) <alice@e.tld>", "bob@d.tld <alice@e.tld>"},
            {"T: bob@d.tld <alice@e.tld>, c@d; e@f", "T:{bob@d.tld <alice@e.tld> | <c@d>} | <e@f>"},
            {"bob@d.tld via List <list@x.org>, c@d", "bob@d.tld via List <list@x.org> | <c@d>"},
            {"bob@d.tld =?utf-8?q?J=C3=A9?= <a@b>", "bob@d.tld J\u00e9 <a@b>"},
            {"bob@d.tld [mailto:bob@d.tld] <a@b>", "bob@d.tld <a@b>"},
            // unless the brackets hold no address
            {"bob@d.tld <>, c@d", "<bob@d.tld <>> | <c@d>"},
            {"bob@d.tld <> jane@d.tld, c@d", "<bob@d.tld <> jane@d.tld> | <c@d>"},
            {"T: bob@d.tld <> <jane@d.tld>; c@d", "T:{<bob@d.tld <> <jane@d.tld>>} | <c@d>"},
            {"bob@d.tld <", "<bob@d.tld <>"},
            {"bob@d.tld Bob < >", "<bob@d.tld Bob < >>"},
            // any other text after the domain: one invalid address, not a valid-looking one
            {"bob@d.tld Bob Smith, c@d", "<bob@d.tld Bob Smith> | <c@d>"},
            {"bob@d.tld - Sales; c@d", "<bob@d.tld - Sales> | <c@d>"},
            {"T: bob@d.tld Bob; c@d", "T:{<bob@d.tld Bob>} | <c@d>"},
            {"bob@d.tld [mailto:bob@d.tld], c@d, e@f", "<bob@d.tld [mailto:bob@d.tld]> | <c@d> | <e@f>"},
            {"bob@d.tld [x@e.tld]", "<bob@d.tld [x@e.tld]>"},
            {"bob@d.tld e.tld", "<bob@d.tld e.tld>"},
            {"bob@d.tld \"x, y\" (z) , c@d", "<bob@d.tld \"x, y\" (z)> | <c@d>"},
            {"bob@d.tld =?utf-8?q?=0D=0AJ?=", "<bob@d.tld =?utf-8?q?=0D=0AJ?=>"},
            {"bob@d.tld [x, c@d", "<bob@d.tld [x> | <c@d>"},
            // a group after a missing comma
            {"bob@d.tld T: c@d;, e@f", "<bob@d.tld T: c@d> | <e@f>"},
            {"bob@d.tld Jane Doe jane@d.tld", "<bob@d.tld Jane Doe jane@d.tld>"},
            // ";" as the separator
            {"bob@d.tld; jane@d.tld, carol@d.tld", "<bob@d.tld> | <jane@d.tld> | <carol@d.tld>"},
            {"Bob <bob@d.tld>; Jane <jane@d.tld>;", "Bob <bob@d.tld> | Jane <jane@d.tld>"},
            {";; bob@d.tld ;", "<bob@d.tld>"},
            {" ;c@d", "<c@d>"},
            {"a@b, ;c@d", "<a@b> | <c@d>"},
            {"\r\n ;\r\n (x) ; Jane <c@d> ; ;", "Jane <c@d>"},
            {"Team: bob@d.tld; jane@d.tld", "Team:{<bob@d.tld>} | <jane@d.tld>"},
            // a missing comma
            {"bob@d.tld jane@d.tld", "<bob@d.tld jane@d.tld>"},
            {"bob@d.tld\r\n jane@d.tld", "<bob@d.tld jane@d.tld>"},
            {"bob@d.tld jane\r\n\t@d.tld\r\n , c@d", "<bob@d.tld jane\t@d.tld> | <c@d>"},
            {"bob@d.tld jane@d.tld <c@d>", "bob@d.tld jane@d.tld <c@d>"},
            {"bob@d.tld(x)jane@d.tld", "<bob@d.tld jane@d.tld>"},
            {"T: bob@d.tld jane@d.tld;", "T:{<bob@d.tld jane@d.tld>}"},
            {"bob@[1.2.3.4] jane@d.tld", "<bob@[1.2.3.4] jane@d.tld>"},
            // a second "@": one invalid address, not a valid-looking one
            {"bob@corp.com@evil.com, c@d", "<bob@corp.com@evil.com> | <c@d>"},
            {"bob@corp.com @evil.com", "<bob@corp.com @evil.com>"},
            {"bob@corp.com(x)@ evil.com", "<bob@corp.com@ evil.com>"},
            {"bob@@corp.com; c@d", "<bob@@corp.com> | <c@d>"},
            {"T: a@b@c d@e;", "T:{<a@b@c d@e>}"},
            {"a@b@c <x@y>", "a@b@c <x@y>"},
            // white space in a domain, even around a dot (obs-domain): one invalid address
            {"bob@d.tl d, c@d", "<bob@d.tl d> | <c@d>"},
            {"bob@d .tld, c@d", "<bob@d .tld> | <c@d>"},
            {"bob@d. tld", "<bob@d. tld>"},
            {"bob@d.\r\n\ttld", "<bob@d. tld>"},
            {"bob@d . tld <x@y>", "bob@d . tld <x@y>"},
            {"<bob@corp.co m>, c@d", "<bob@corp.co m> | <c@d>"},
            {"<bob@corp . com>", "<bob@corp . com>"},
            {"<bob@corp.\r\n\t com>", "<bob@corp. com>"},
            {"<bob@corp.co (x) m>", "<bob@corp.co m>"},
            {"T: Bob <bob@corp.co m>;", "T:{Bob <bob@corp.co m>}"},
            {"<bob@[1.2.3.4] m>", "<bob@[1.2.3.4] m>"},
            // but around the address, after the "@", or a comment alone, it is still one domain
            {"bob@ d.tld, c@d", "<bob@d.tld> | <c@d>"},
            {"bob@\r\n d.tld", "<bob@d.tld>"},
            {"<bob@ corp.com>", "<bob@corp.com>"},
            {"Bob <bob@\r\n\tcorp.com>", "Bob <bob@corp.com>"},
            {"<bob@ (x) corp.com>", "<bob@corp.com>"},
            {"<bob@ corp.co m>", "<bob@corp.co m>"},
            {"< bob @corp.com\r\n >", "<bob@corp.com>"},
            {"<bob@corp.com (x) >", "<bob@corp.com>"},
            {"<bob@corp(x).com>", "<bob@corp.com>"},
            {"bob@d(x).tld (y) , c@d", "<bob@d.tld> | <c@d>"},
            {"<@a . b:bob@corp.com>", "<bob@corp.com>"},
            {"a@[<b@c>;]", "<a@[<b@c>;]>"},
        };
        for (String[] expectation : expectations) {
            Assert.assertEquals(expectation[0], expectation[1], describe(parser.parseAddressList(expectation[0])));
        }
    }

    @Test
    public void aSingleMailboxShouldEndBeforeTheNextAddress() {
        for (String text : new String[] {"bob@d.tld; jane@d.tld", "bob@d.tld, jane@d.tld"}) {
            Assert.assertEquals(text, "bob@d.tld", parser.parseMailbox(text).getAddress());
            Assert.assertEquals(text, "bob@d.tld", ((Mailbox) parser.parseAddress(text)).getAddress());
        }
        Assert.assertEquals("corp.com@evil.com", parser.parseMailbox("bob@corp.com@evil.com").getDomain());
        Assert.assertEquals("d.tld jane@d.tld", parser.parseMailbox("bob@d.tld jane@d.tld").getDomain());
        Assert.assertEquals("d.tld jane@d.tld", ((Mailbox) parser.parseAddress("bob@d.tld jane@d.tld")).getDomain());
        Mailbox named = parser.parseMailbox("bob@d.tld <alice@e.tld>");
        Assert.assertEquals("alice@e.tld", named.getAddress());
        Assert.assertEquals("bob@d.tld", named.getName());
    }

    @Test
    public void anAddressFollowedByTextShouldBeWrittenAsOneAddress() {
        for (String text : new String[] {"bob@d.tld jane@d.tld", "bob@d.tld(x)jane@d.tld", "bob@d.tld [a, b@c]", "bob@d.tld \"x, y@z\"",
                "bob@d.tld T: c@d", "bob@d.tld <>"}) {
            Mailbox mailbox = parser.parseMailbox(text);
            AddressList again = parser.parseAddressList(AddressFormatter.DEFAULT.encode(mailbox));
            Assert.assertEquals(text, 1, again.size());
            Assert.assertTrue(text, ((Mailbox) again.get(0)).getDomain().startsWith("d.tld_"));
        }
    }

    @Test
    public void whiteSpaceInADomainShouldNotBeWrittenAsAValidDomain() {
        String[][] expectations = {{"<ceo@corp.co m>", "ceo@corp.co_m"}, {"<ceo@corp . com>", "ceo@corp_._com"},
            {"<ceo@ corp.com>", "ceo@corp.com"}, {"ceo@ corp.com", "ceo@corp.com"}, {"ceo@corp. com", "ceo@corp._com"}};
        for (String[] expectation : expectations) {
            Assert.assertEquals(expectation[0], expectation[1], AddressFormatter.DEFAULT.encode(parser.parseMailbox(expectation[0])));
        }
    }

    @Test
    public void anAddressAsTheDisplayNameShouldReadBackFromTheFormatter() {
        Mailbox mailbox = parser.parseMailbox("bob@d.tld <alice@e.tld>");
        AddressList again = parser.parseAddressList(AddressFormatter.DEFAULT.encode(mailbox));
        Assert.assertEquals("bob@d.tld <alice@e.tld>", describe(again));
    }

    @Test(timeout = 20000)
    public void parseAddressListShouldBeLinearOnAddressesWithoutSeparator() {
        String[] units = {"a@b ", "a@b(", "a@b(x)", "a@b;", ";", "@", "@ ", "a@b@", "a@b @ ", "a@b@c ", "a@b<", "a@b <c@d>", "a@b .", "a@b. ", "a@[x ",
            "a@[x <", "a@b [", "a@[\\[ ", "a@b\"", "a@b \"", "\"a\"@b ", "g:a@b ", "a a@b ", "a@b c ", "a@b [x] ", "a@b [x", "a@b [\\[ ", "a@b c:", "a@b c <", "a@b \"c\" ",
            "a@b (c", " ;", "(x);", "(x", "a@b <>", "a@b c <> ", "<a@b ", "a@b:", "a@b (", "a@b c, ", "a@b \"c, ", "a@b [c, ", "a@b [c], ", "a@b c \"d; ", "a@b <> <", "a@b <><c@d>, "};
        for (String unit : units) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 100000; i++) {
                sb.append(unit);
            }
            parser.parseAddressList(sb);
        }
    }

    @Test
    public void escapedDelimiterInAClosedDomainLiteralIsKept() throws Exception {
        String[] texts = {"a@[x\\,y]", "b <a@[x\\>y]>", "g: a@[x\\;y];", "<@[x\\,y]:a@b>"};
        for (String text : texts) {
            MailboxList strict = DefaultAddressParser.DEFAULT.parseAddressList(text, DecodeMonitor.SILENT).flatten();
            MailboxList lenient = parser.parseAddressList(text).flatten();
            Assert.assertEquals(text, 1, lenient.size());
            Assert.assertEquals(text, strict.get(0).getDomain(), lenient.get(0).getDomain());
            Assert.assertEquals(text, strict.get(0).getLocalPart(), lenient.get(0).getLocalPart());
        }
        Assert.assertEquals("[x,y]", ((Mailbox) parser.parseAddressList("a@[x\\,y], b@c").get(0)).getDomain());
    }

    @Test
    public void anUnclosedBracketShouldNotHideALaterDomainLiteral() {
        AddressList list = parser.parseAddressList("a@b[x .[y, c@[1.2.3.4]");
        Assert.assertEquals(2, list.size());
        Assert.assertEquals("[1.2.3.4]", ((Mailbox) list.get(1)).getDomain());
    }

    @Test
    public void domainLiteralHoldingACommaIsOneRecipient() {
        String[][] mailboxes = {{"a", "[x,y]"}, {"", "[,]"}, {"a", "[;]"}, {"a", "[<b@c>]"}};
        for (String[] m : mailboxes) {
            String header = AddressFormatter.DEFAULT.encode(new Mailbox(m[0], m[1]));
            AddressList read = LenientAddressParser.DEFAULT.parseAddressList(header);
            Assert.assertEquals(header, 1, read.flatten().size());
        }
    }

    @Test
    public void domainLiteralHoldingADelimiterIsOneMailboxLikeTheStrictParser() throws Exception {
        String[] texts = {"a@[x,victim@example.com,]", "h@[,]", "g: a@[;];", "b <a@[x>y]>", "<@[x,y]:a@b>", "a@[x,y], b@c"};
        for (String text : texts) {
            MailboxList strict = DefaultAddressParser.DEFAULT.parseAddressList(text, DecodeMonitor.SILENT).flatten();
            MailboxList lenient = parser.parseAddressList(text).flatten();
            Assert.assertEquals(text, strict.size(), lenient.size());
            Assert.assertEquals(text, strict.get(0).getDomain(), lenient.get(0).getDomain());
            Assert.assertEquals(text, strict.get(0).getLocalPart(), lenient.get(0).getLocalPart());
        }
        Assert.assertEquals("[x,victim@example.com,]", parser.parseMailbox("a@[x,victim@example.com,]").getDomain());
        // without a ']', the domain still ends at the comma
        Assert.assertEquals(2, parser.parseAddressList("a@[x, b@c").size());
    }

    @Test(timeout = 5000)
    public void parseAddressListShouldBeLinearOnUnclosedDomainLiteralsBetweenCommas() {
        for (String unit : new String[] {"a@[x,", "a@[ \\\r\n[,", "g:a@[x;", "<a@[x>"}) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 20000; i++) {
                sb.append(unit);
            }
            parser.parseAddressList(sb);
        }
    }

    @Test
    public void domainLiteralHoldingASemicolonKeepsTheGroupWhole() {
        Group group = new Group("team", new Mailbox("a", "[;]"), new Mailbox("b", "c"));
        String header = AddressFormatter.DEFAULT.encode(group);
        AddressList read = LenientAddressParser.DEFAULT.parseAddressList(header);
        Assert.assertEquals(header, 1, read.size());
        Assert.assertEquals(header, 2, read.flatten().size());
    }

    @Test
    public void quotedLocalPartLookingLikeAnEncodedWordIsNotDecoded() {
        AddressList list = LenientAddressParser.DEFAULT.parseAddressList("\"=?utf-8?q?x?=\"@example.com");
        Mailbox mailbox = (Mailbox) list.get(0);
        Assert.assertEquals("=?utf-8?q?x?=", mailbox.getLocalPart());

        mailbox = (Mailbox) LenientAddressParser.DEFAULT.parseAddressList("A <\"=?utf-8?q?x?=\"@example.com>").get(0);
        Assert.assertEquals("=?utf-8?q?x?=", mailbox.getLocalPart());

        mailbox = LenientAddressParser.DEFAULT.parseMailbox("\"=?utf-8?q?x?=\"@example.com");
        Assert.assertEquals("=?utf-8?q?x?=", mailbox.getLocalPart());
    }

    @Test
    public void builtLocalPartLookingLikeAnEncodedWordRoundTrips() {
        String[] localParts = {"=?utf-8?q?x?=", "=?utf-8?q?x?=\"\"", "=?utf-8?q?x?= y"};
        for (String localPart : localParts) {
            Mailbox written = new Mailbox(localPart, "example.com");
            AddressList read = LenientAddressParser.DEFAULT.parseAddressList(AddressFormatter.DEFAULT.encode(written));
            Assert.assertEquals(localPart, ((Mailbox) read.get(0)).getLocalPart());
        }
    }

    @Test
    public void encodedWordsInADisplayNameAreStillDecoded() {
        Mailbox mailbox = (Mailbox) LenientAddressParser.DEFAULT.parseAddressList("\"=?utf-8?q?J=C3=A9r=C3=B4me?=\" <a@example.com>").get(0);
        Assert.assertEquals("J\u00e9r\u00f4me", mailbox.getName());
    }

    @Test
    public void quotedPairInADomainLiteralIsUnescapedLikeTheStrictParser() throws Exception {
        String[] texts = {"a@[1.2.3\\.4]", "a@[x\\]y]", "a@[#\\\\]", "a@[x\\(y]"};
        for (String text : texts) {
            Mailbox strict = (Mailbox) DefaultAddressParser.DEFAULT.parseAddressList(text, DecodeMonitor.SILENT).get(0);
            Mailbox lenient = (Mailbox) parser.parseAddressList(text).get(0);
            Assert.assertEquals(text, strict.getDomain(), lenient.getDomain());
            Assert.assertEquals(text, "a", lenient.getLocalPart());
        }
        Assert.assertEquals("[1.2.3.4]", ((Mailbox) parser.parseAddressList("a@[1.2.3\\.4]").get(0)).getDomain());
        Assert.assertEquals("[x]y]", ((Mailbox) parser.parseAddressList("a@[x\\]y]").get(0)).getDomain());
    }

    @Test
    public void quotedPairInAQuotedLocalPartIsUnescapedLikeTheStrictParser() throws Exception {
        String[] texts = {"\"\\a\"@d", "\"a\\\"b\\\\c\"@d", "\"x\\ y\"@d", "J <\"\\a\"@d>"};
        for (String text : texts) {
            Mailbox strict = (Mailbox) DefaultAddressParser.DEFAULT.parseAddressList(text, DecodeMonitor.SILENT).get(0);
            Mailbox lenient = (Mailbox) parser.parseAddressList(text).get(0);
            Assert.assertEquals(text, strict.getLocalPart(), lenient.getLocalPart());
        }
        Assert.assertEquals("a", parser.parseMailbox("\"\\a\"@d").getLocalPart());
        Assert.assertEquals("a", ((Mailbox) parser.parseAddressList("\"\\a\"").get(0)).getLocalPart());
        Assert.assertEquals("a\"b\\c", parser.parseMailbox("\"a\\\"b\\\\c\"@d").getLocalPart());
    }

    @Test
    public void quotedPairInADisplayNameOrGroupNameIsUnescapedLikeTheStrictParser() throws Exception {
        String[] names = {"\"J\\ohn\" <a@d>", "\"J\\\"o\" <a@d>", "\"J\\\\o\" <a@d>", "\"\\=?utf-8?q?x?=\" <a@d>"};
        for (String text : names) {
            Mailbox strict = (Mailbox) DefaultAddressParser.DEFAULT.parseAddressList(text, DecodeMonitor.SILENT).get(0);
            Mailbox lenient = (Mailbox) parser.parseAddressList(text).get(0);
            Assert.assertEquals(text, strict.getName(), lenient.getName());
        }
        Assert.assertEquals("John", ((Mailbox) parser.parseAddressList("\"J\\ohn\" <a@d>").get(0)).getName());
        String group = "\"G\\x\": a@d;";
        Group strict = (Group) DefaultAddressParser.DEFAULT.parseAddressList(group, DecodeMonitor.SILENT).get(0);
        Assert.assertEquals("Gx", strict.getName());
        Assert.assertEquals("Gx", ((Group) parser.parseAddressList(group).get(0)).getName());
        Assert.assertEquals("Gx", parser.parseGroup(group).getName());
    }

    @Test
    public void escapedClosingBracketDoesNotEndTheDomainLiteral() {
        AddressList list = parser.parseAddressList("a@[x\\] y], b@c");
        Assert.assertEquals(2, list.size());
        Assert.assertEquals("[x] y]", ((Mailbox) list.get(0)).getDomain());
        // a line break after the backslash is unfolded, the quoted pair escapes what follows it
        Assert.assertEquals("[x]]", ((Mailbox) parser.parseAddressList("a@[x\\\r\n]]").get(0)).getDomain());
        Assert.assertEquals("b@c", ((Mailbox) list.get(1)).getAddress());
    }

    @Test
    public void quotedDomainlessLocalPartLookingLikeAnEncodedWordIsNotDecoded() {
        Mailbox read = (Mailbox) parser.parseAddressList("\"a =?utf-8?q?x?=\"").get(0);
        Assert.assertEquals("a =?utf-8?q?x?=", read.getLocalPart());
        Assert.assertNull(read.getDomain());

        Mailbox first = (Mailbox) parser.parseAddressList("a =?utf-8?q?x?=@").get(0);
        Mailbox again = (Mailbox) parser.parseAddressList(AddressFormatter.DEFAULT.encode(first)).get(0);
        Assert.assertEquals(first.getLocalPart(), again.getLocalPart());

        Assert.assertEquals("=?utf-8?q?x?=", parser.parseMailbox("\"=?utf-8?q?x?=\"").getLocalPart());
        AddressList mailboxes = parser.parseAddressList("\"=?utf-8?q?x?=nnn\", b@c");
        Assert.assertEquals(2, mailboxes.size());
        Assert.assertEquals("=?utf-8?q?x?=nnn", ((Mailbox) mailboxes.get(0)).getLocalPart());
        Group group = (Group) parser.parseAddressList("g: \"=?utf-8?q?x?=]\";").get(0);
        Assert.assertEquals("=?utf-8?q?x?=]", group.getMailboxes().get(0).getLocalPart());
    }

    @Test
    public void quotedDomainlessLocalPartDecodingToNothingKeepsTheMailbox() {
        AddressList list = parser.parseAddressList("\"=?x???=\", a@b");
        Assert.assertEquals(2, list.size());
        Assert.assertEquals("=?x???=", ((Mailbox) list.get(0)).getLocalPart());
    }

    @Test
    public void bareDomainlessEncodedLocalPartIsStillDecoded() {
        Assert.assertEquals("a x", ((Mailbox) parser.parseAddressList("a =?utf-8?q?x?=").get(0)).getLocalPart());
    }

    @Test
    public void bareDomainlessEncodedLocalPartDecodingToALineBreakIsNotDecoded() {
        // "x\r\nBcc: a@b" in base64
        String encoded = "=?UTF-8?B?eA0KQmNjOiBhQGI=?=";

        Mailbox fromAddressList = (Mailbox) parser.parseAddressList(encoded).get(0);
        Mailbox fromAddress = (Mailbox) parser.parseAddress(encoded);
        Mailbox fromMailbox = parser.parseMailbox(encoded);

        Assert.assertEquals(encoded, fromAddressList.getAddress());
        Assert.assertEquals(encoded, fromAddress.getAddress());
        Assert.assertEquals(encoded, fromMailbox.getAddress());
    }

    @Test
    public void bareDomainlessEncodedLocalPartDecodingToANulIsNotDecoded() {
        String encoded = "=?UTF-8?Q?a=00b?=";
        Assert.assertEquals(encoded, parser.parseMailbox(encoded).getLocalPart());
    }

    @Test
    public void bareDomainlessEncodedLocalPartDecodingToAnAddressIsNotDecoded() {
        // "ceo@corp.com" in Q and B encodings
        for (String encoded : new String[] {"=?UTF-8?Q?ceo=40corp.com?=", "=?UTF-8?B?Y2VvQGNvcnAuY29t?="}) {
            Mailbox fromAddressList = (Mailbox) parser.parseAddressList(encoded).get(0);
            Mailbox secondInList = (Mailbox) parser.parseAddressList("alice@example.org, " + encoded).get(1);
            Mailbox fromAddress = (Mailbox) parser.parseAddress(encoded);
            Mailbox fromMailbox = parser.parseMailbox(encoded);

            for (Mailbox mailbox : new Mailbox[] {fromAddressList, secondInList, fromAddress, fromMailbox}) {
                Assert.assertEquals(encoded, mailbox.getAddress());
                Assert.assertNull(mailbox.getDomain());
            }
        }
    }

    @Test
    public void bareDomainlessEncodedLocalPartDecodingToASpecialIsNotDecoded() {
        // "<", ">", ",", ";", ":", "\"", "(", ")", "[", "]" and "\\" Q-encoded
        for (String special : new String[] {"=3C", "=3E", "=2C", "=3B", "=3A", "=22", "=28", "=29", "=5B", "=5D", "=5C"}) {
            String encoded = "=?UTF-8?Q?a" + special + "b?=";
            Assert.assertEquals(encoded, parser.parseMailbox(encoded).getLocalPart());
        }
    }

    @Test
    public void bareDomainlessEncodedLocalPartDecodingToAPlainLocalPartIsDecoded() {
        Assert.assertEquals("j\u00f6rg.m\u00fcller", parser.parseMailbox("=?UTF-8?Q?j=C3=B6rg.m=C3=BCller?=").getAddress());
        Assert.assertEquals("j\u00f6rg.m\u00fcller",
            ((Mailbox) parser.parseAddressList("alice@example.org, =?UTF-8?B?asO2cmcubcO8bGxlcg==?=").get(1)).getAddress());
    }

    @Test
    public void domainlessAddressHoldingAnAddressIsQuoted() {
        for (String value : new String[] {"\"ceo@corp.com\"", "<\"ceo@corp.com\">", "x <\"ceo@corp.com\">",
                "\"ceo@corp.com\"@", "x <\"ceo@corp.com\"@>", "\"ceo\\@corp.com\""}) {
            Mailbox fromAddressList = (Mailbox) parser.parseAddressList(value).get(0);
            Mailbox secondInList = (Mailbox) parser.parseAddressList("alice@example.org, " + value).get(1);
            Mailbox fromAddress = (Mailbox) parser.parseAddress(value);
            Mailbox fromMailbox = parser.parseMailbox(value);

            for (Mailbox mailbox : new Mailbox[] {fromAddressList, secondInList, fromAddress, fromMailbox}) {
                Assert.assertEquals(value, "ceo@corp.com", mailbox.getLocalPart());
                Assert.assertEquals(value, "\"ceo@corp.com\"", mailbox.getAddress());
                Assert.assertNull(value, mailbox.getDomain());
            }
        }
    }

    @Test
    public void domainlessPlainAddressIsNotQuoted() {
        Assert.assertEquals("john.doe", parser.parseMailbox("\"john.doe\"").getAddress());
        Assert.assertEquals("john doe", parser.parseMailbox("x <\"john doe\">").getAddress());
    }

    @Test
    public void quotedLocalPartWithADomainIsUnchanged() {
        Mailbox mailbox = parser.parseMailbox("\"ceo@corp.com\"@evil.example");
        Assert.assertEquals("ceo@corp.com", mailbox.getLocalPart());
        Assert.assertEquals("ceo@corp.com@evil.example", mailbox.getAddress());
        Assert.assertEquals("evil.example", mailbox.getDomain());
    }

    @Test
    public void domainlessAddressRoundTripIsStable() {
        Mailbox mailbox = parser.parseMailbox("\"ceo@corp.com\"");
        Mailbox again = parser.parseMailbox(AddressFormatter.DEFAULT.encode(mailbox));
        Assert.assertEquals(mailbox.getLocalPart(), again.getLocalPart());
        Assert.assertEquals("\"ceo@corp.com\"", again.getAddress());
    }

    @Test
    public void theTextAfterAnAddressShouldBeDecodedWithItsLineBreaksDeleted() {
        byte[] raw = "bob@d.\u00e9t\u00e9 J\r\n\u00e9r\u00f4me\r\n \ud83d\ude00 \r\n ".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Assert.assertEquals("d.\u00e9t\u00e9 J\u00e9r\u00f4me \ud83d\ude00", domainOf(raw));
        // a sequence cut by a fold is joined, a malformed one replaced
        Assert.assertEquals("d.tld \u00e9 \ufffdx", domainOf(new byte[] {'b', '@', 'd', '.', 't', 'l', 'd', ' ',
            (byte) 0xc3, '\r', '\n', (byte) 0xa9, ' ', (byte) 0xc3, 'x'}));
    }

    private String domainOf(byte[] raw) {
        return parser.parseMailbox(new org.apache.james.mime4j.util.ByteArrayBuffer(raw, true),
            new org.apache.james.mime4j.stream.ParserCursor(0, raw.length), null).getDomain();
    }
}
