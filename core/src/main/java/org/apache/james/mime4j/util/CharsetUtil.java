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

import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.UnsupportedCharsetException;
import java.nio.charset.spi.CharsetProvider;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

import org.apache.james.mime4j.Charsets;

/**
 * Utility class for working with character sets.
 */
public class CharsetUtil {

    /**
     * The charsets of this JVM by name and alias, loaded once. {@link Charset#forName(String)} asks the charset
     * providers again each time it is given a name that the JDK does not support itself.
     */
    private static final class KnownCharsets {
        /** null when the charsets cannot be listed, for instance because a charset provider cannot be loaded or memory is missing */
        private static final Map<String, Charset> BY_NAME = load();

        private static Map<String, Charset> load() {
            try {
                Map<String, Charset> charsets = new HashMap<>();
                for (Charset charset : Charset.availableCharsets().values()) {
                    addNames(charsets, charset);
                }
                // A charset that the JDK also has is not listed above, while Charset.forName finds its other aliases
                for (CharsetProvider provider : ServiceLoader.load(CharsetProvider.class, ClassLoader.getSystemClassLoader())) {
                    provider.charsets().forEachRemaining(charset -> addNames(charsets, charset));
                }
                return charsets;
            } catch (ServiceConfigurationError | LinkageError | VirtualMachineError | RuntimeException e) {
                return null;
            }
        }

        private static void addNames(Map<String, Charset> charsets, Charset charset) {
            add(charsets, charset.name());
            for (String alias : charset.aliases()) {
                add(charsets, alias);
            }
        }

        private static void add(Map<String, Charset> charsets, String name) {
            Charset charset = forName(name);
            if (charset != null) {
                // As it is written, in lower case and in upper case: the usual spellings are found with no copy
                charsets.put(name, charset);
                charsets.put(name.toLowerCase(Locale.ROOT), charset);
                charsets.put(name.toUpperCase(Locale.ROOT), charset);
            }
        }
    }

    private static Charset forName(String name) {
        try {
            return Charset.forName(name);
        } catch (IllegalCharsetNameException ex) {
            return null;
        } catch (UnsupportedCharsetException ex) {
            return null;
        }
    }

    /** carriage return - line feed sequence */
    public static final String CRLF = "\r\n";

    /** US-ASCII CR, carriage return (13) */
    public static final int CR = '\r';

    /** US-ASCII LF, line feed (10) */
    public static final int LF = '\n';

    /** US-ASCII SP, space (32) */
    public static final int SP = ' ';

    /** US-ASCII HT, horizontal-tab (9) */
    public static final int HT = '\t';

    /**
     * Returns <code>true</code> if the specified character falls into the US
     * ASCII character set (Unicode range 0000 to 007f).
     *
     * @param ch
     *            character to test.
     * @return <code>true</code> if the specified character falls into the US
     *         ASCII character set, <code>false</code> otherwise.
     */
    public static boolean isASCII(char ch) {
        return (0xFF80 & ch) == 0;
    }

    /**
     * Returns <code>true</code> if the specified byte array consists entirely of
     * US ASCII characters.
     *
     * @param raw
     *            byte array to test.
     * @return <code>true</code> if the specified string consists entirely of
     *         US ASCII characters, <code>false</code> otherwise.
     */
    public static boolean isASCII(ByteSequence raw) {
        for (int i = 0; i < raw.length(); i++) {
            if (!isASCII((char) (raw.byteAt(i) & 0xff)))
                return false;
        }
        return true;
    }

    /**
     * Returns <code>true</code> if the specified string consists entirely of
     * US ASCII characters.
     *
     * @param s
     *            string to test.
     * @return <code>true</code> if the specified string consists entirely of
     *         US ASCII characters, <code>false</code> otherwise.
     */
    public static boolean isASCII(final String s) {
        if (s == null) {
            throw new IllegalArgumentException("String may not be null");
        }
        final int len = s.length();
        for (int i = 0; i < len; i++) {
            if (!isASCII(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns <code>true</code> if the specified string consists entirely of
     * US ASCII characters.
     *
     * @param s
     *            string to test.
     * @return <code>true</code> if the specified string consists entirely of
     *         US ASCII characters, <code>false</code> otherwise.
     */
    public static boolean isASCII(final CharSequence s) {
        if (s == null) {
            throw new IllegalArgumentException("String may not be null");
        }
        final int len = s.length();
        for (int i = 0; i < len; i++) {
            if (!isASCII(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }
    /**
     * Returns <code>true</code> if the specified character is a whitespace
     * character (CR, LF, SP or HT).
     *
     * @param ch
     *            character to test.
     * @return <code>true</code> if the specified character is a whitespace
     *         character, <code>false</code> otherwise.
     */
    public static boolean isWhitespace(char ch) {
        return ch == SP || ch == HT || ch == CR || ch == LF;
    }

    /**
     * Returns <code>true</code> if the specified string consists entirely of
     * whitespace characters.
     *
     * @param s
     *            string to test.
     * @return <code>true</code> if the specified string consists entirely of
     *         whitespace characters, <code>false</code> otherwise.
     */
    public static boolean isWhitespace(final String s) {
        if (s == null) {
            throw new IllegalArgumentException("String may not be null");
        }
        final int len = s.length();
        for (int i = 0; i < len; i++) {
            if (!isWhitespace(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Removes the leading and trailing whitespace characters (CR, LF, SP or HT). Unlike
     * {@link String#trim()}, other control characters are kept.
     *
     * @param s
     *            string to trim.
     * @return the trimmed string.
     */
    public static String trimWhitespace(final String s) {
        int start = 0;
        int end = s.length();
        while (start < end && isWhitespace(s.charAt(start))) {
            start++;
        }
        while (end > start && isWhitespace(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(start, end);
    }

    /**
     * <p>
     * Returns a {@link Charset} instance if character set with the given name
     * is recognized and supported by Java runtime. Returns <code>null</code>
     * otherwise.
     * </p>
     * <p>
     * This method is a wrapper around {@link Charset#forName(String)} method
     * that catches {@link IllegalCharsetNameException} and
     *  {@link UnsupportedCharsetException} and returns <code>null</code>.
     * </p>
     * <p>
     * The charsets are listed once: a charset provider
     * must list its charsets and their aliases for them to be found.
     * </p>
     */
    public static Charset lookup(final String name) {
        if (name == null) {
            return null;
        }
        if (KnownCharsets.BY_NAME == null) {
            return forName(name);
        }
        Charset charset = KnownCharsets.BY_NAME.get(name);
        if (charset != null) {
            return charset;
        }
        // Another spelling, like Utf-8. Some other characters have an ASCII lower case, like the Kelvin sign
        return isASCII(name) ? KnownCharsets.BY_NAME.get(name.toLowerCase(Locale.ROOT)) : null;
    }

 

    /**
     * Returns a charset that text can be encoded to: the given charset when it can encode,
     * UTF-8 otherwise. Some charsets, like ISO-2022-CN or x-JISAutoDetect, only decode.
     *
     * @param charset a charset, may be <code>null</code>.
     * @return <code>null</code> for <code>null</code>, UTF-8 for a charset that cannot encode,
     * the given charset otherwise.
     */
    public static Charset forEncoding(final Charset charset) {
        if (charset == null || charset.canEncode()) {
            return charset;
        }
        return Charsets.UTF_8;
    }

    /**
     * Returns the charset to encode a text with and to label it with, so that the text is not
     * silently altered. Text that the given charset cannot encode takes UTF-8: that charset may
     * come from a received part, whose text can hold what decoding replaced with U+FFFD. Without
     * a charset, the text stays in the default one (<code>null</code> is returned) or takes UTF-8.
     * <p>
     * A lone surrogate, which no charset encodes, takes UTF-8 too: the encoder writes it as
     * <code>?</code>. It is not a caller's mistake only: the JDK UTF-32 decoder gives one for a
     * surrogate code point of a received part, which its text then holds.
     *
     * @param charset the charset wanted, may be <code>null</code>.
     * @param text the text to encode.
     * @return the charset to use, which callers have to label the text with: it may not be the
     * given one. <code>null</code> when the text fits the default charset and none was given.
     */
    public static Charset forEncoding(final Charset charset, final CharSequence text) {
        Charset cs = forEncoding(charset);
        if (cs == null && Charsets.DEFAULT_CHARSET.newEncoder().canEncode(text)) {
            return null;
        }
        if (cs != null && cs.newEncoder().canEncode(text)) {
            return cs;
        }
        return Charsets.UTF_8;
    }

}
