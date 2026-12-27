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

package org.apache.james.mime4j.stream;

import org.apache.james.mime4j.MimeException;

/**
 * Properties used to configure the behavior of MIME stream parsers.
 */
public final class MimeConfig {

    /**
     * Lenient profile, still bounded so a single message cannot exhaust the JVM memory.
     *
     * <p>Its limits can be overridden through system properties, read once at class loading:
     * <ul>
     *     <li>{@code james.mime4j.permissive.max.content.length} (default 100 MB)</li>
     *     <li>{@code james.mime4j.permissive.max.header.count} (default 4096)</li>
     *     <li>{@code james.mime4j.permissive.max.header.length} (default 64 KB)</li>
     *     <li>{@code james.mime4j.permissive.max.line.length} (default -1, unbounded)</li>
     * </ul>
     * A non positive value disables the corresponding check.
     *
     * <p>Body lines are not bounded by default, but header lines always are: a header line is
     * not buffered beyond the header length limit, so a header made of one huge line fails with a
     * {@link org.apache.james.mime4j.io.MaxHeaderLengthLimitException} once that limit is reached.
     * The memory used for the headers of a message is thus bounded when that limit is set; the
     * memory used for a body depends on the {@code BodyFactory}.</p>
     */
    public static final MimeConfig PERMISSIVE = MimeConfig.custom()
        .setMaxContentLen(Long.getLong("james.mime4j.permissive.max.content.length", 100 * 1024 * 1024))
        .setMaxHeaderCount(Integer.getInteger("james.mime4j.permissive.max.header.count", 4096))
        .setMaxHeaderLen(Integer.getInteger("james.mime4j.permissive.max.header.length", 64 * 1024))
        .setMaxLineLen(Integer.getInteger("james.mime4j.permissive.max.line.length", -1))
        .build();
    public static final MimeConfig DEFAULT = new Builder().build();
    public static final MimeConfig STRICT = new Builder()
        .setStrictParsing(true)
        .setMalformedHeaderStartsBody(false)
        .build();

    private final boolean strictParsing;
    private final int maxLineLen;
    private final int maxHeaderCount;
    private final int maxHeaderLen;
    private final long maxContentLen;
    private final int maxTotalHeaderCount;
    private final long maxTotalHeaderLen;
    private final int maxPartCount;
    private final int maxNestingDepth;
    private final boolean countLineNumbers;
    private final String headlessParsing;
    private final boolean malformedHeaderStartsBody;

    MimeConfig(
            boolean strictParsing,
            int maxLineLen,
            int maxHeaderCount,
            int maxHeaderLen,
            long maxContentLen,
            int maxTotalHeaderCount,
            long maxTotalHeaderLen,
            int maxPartCount,
            int maxNestingDepth,
            boolean countLineNumbers,
            String headlessParsing,
            boolean malformedHeaderStartsBody) {
        this.strictParsing = strictParsing;
        this.countLineNumbers = countLineNumbers;
        this.malformedHeaderStartsBody = malformedHeaderStartsBody;
        this.maxLineLen = maxLineLen;
        this.maxHeaderCount = maxHeaderCount;
        this.maxHeaderLen = maxHeaderLen;
        this.maxContentLen = maxContentLen;
        this.maxTotalHeaderCount = maxTotalHeaderCount;
        this.maxTotalHeaderLen = maxTotalHeaderLen;
        this.maxPartCount = maxPartCount;
        this.maxNestingDepth = maxNestingDepth;
        this.headlessParsing = headlessParsing;
    }

    /**
     * @see Builder#setMalformedHeaderStartsBody(boolean)
     *
     * @return true if malformed header should "end" the headers and be part of
     *         the body
     */
    public boolean isMalformedHeaderStartsBody() {
        return malformedHeaderStartsBody;
    }

    /**
     * Returns the value of the strict parsing mode
     *
     * @see Builder#setStrictParsing(boolean)
     *
     * @return value of the strict parsing mode
     */
    public boolean isStrictParsing() {
        return this.strictParsing;
    }

    /**
     * Returns the maximum line length limit
     *
     * @see Builder#setMaxLineLen(int)
     *
     * @return value of the the maximum line length limit
     */
    public int getMaxLineLen() {
        return this.maxLineLen;
    }

    /**
     * Returns the maximum header limit
     *
     * @see Builder#setMaxHeaderCount(int)
     *
     * @return value of the the maximum header limit
     */
    public int getMaxHeaderCount() {
        return this.maxHeaderCount;
    }

    /**
     * Returns the maximum header length limit
     *
     * @see Builder#setMaxHeaderLen(int)
     *
     * @return value of the maximum header length limit
     */
    public int getMaxHeaderLen() {
        return maxHeaderLen;
    }

    /**
     * Returns the maximum content length limit
     *
     * @see Builder#setMaxContentLen(long)
     *
     * @return value of the the maximum content length limit
     */
    public long getMaxContentLen() {
        return maxContentLen;
    }

    /**
     * Returns the maximum total header count limit
     *
     * @see Builder#setMaxTotalHeaderCount(int)
     *
     * @return value of the maximum total header count limit
     */
    public int getMaxTotalHeaderCount() {
        return maxTotalHeaderCount;
    }

    /**
     * Returns the maximum total header length limit
     *
     * @see Builder#setMaxTotalHeaderLen(long)
     *
     * @return value of the maximum total header length limit
     */
    public long getMaxTotalHeaderLen() {
        return maxTotalHeaderLen;
    }

    /**
     * Returns the maximum part count limit
     *
     * @see Builder#setMaxPartCount(int)
     *
     * @return value of the maximum part count limit
     */
    public int getMaxPartCount() {
        return maxPartCount;
    }

    /**
     * Returns the maximum nesting depth limit
     *
     * @see Builder#setMaxNestingDepth(int)
     *
     * @return value of the maximum nesting depth limit
     */
    public int getMaxNestingDepth() {
        return maxNestingDepth;
    }

    /**
     * Returns the value of the line number counting mode.
     *
     * @return value of the line number counting mode.
     */
    public boolean isCountLineNumbers() {
        return countLineNumbers;
    }

    /**
     * Returns the value of the default content type. When not null, indicates
     * that the parsing should be headless.
     *
     * @return default content type when parsing headless, null otherwise
     * @see org.apache.james.mime4j.parser.MimeStreamParser#parse(java.io.InputStream)
     */
    public String getHeadlessParsing() {
        return headlessParsing;
    }

    @Override
    public String toString() {
        StringBuilder b = new StringBuilder();
        b.append("[strictParsing=").append(strictParsing)
                .append(", maxLineLen=").append(maxLineLen)
                .append(", maxHeaderCount=").append(maxHeaderCount)
                .append(", maxHeaderLen=").append(maxHeaderLen)
                .append(", maxContentLen=").append(maxContentLen)
                .append(", maxTotalHeaderCount=").append(maxTotalHeaderCount)
                .append(", maxTotalHeaderLen=").append(maxTotalHeaderLen)
                .append(", maxPartCount=").append(maxPartCount)
                .append(", maxNestingDepth=").append(maxNestingDepth)
                .append(", countLineNumbers=").append(countLineNumbers)
                .append(", headlessParsing=").append(headlessParsing)
                .append(", malformedHeaderStartsBody=").append(malformedHeaderStartsBody)
                .append("]");
        return b.toString();
    }

    public static MimeConfig.Builder custom() {
        return new Builder();
    }

    public static MimeConfig.Builder copy(final MimeConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Config may not be null");
        }
        return new Builder()
            .setStrictParsing(config.isStrictParsing())
            .setMaxLineLen(config.getMaxLineLen())
            .setMaxHeaderCount(config.getMaxHeaderCount())
            .setMaxHeaderLen(config.getMaxHeaderLen())
            .setMaxContentLen(config.getMaxContentLen())
            .setMaxTotalHeaderCount(config.getMaxTotalHeaderCount())
            .setMaxTotalHeaderLen(config.getMaxTotalHeaderLen())
            .setMaxPartCount(config.getMaxPartCount())
            .setMaxNestingDepth(config.getMaxNestingDepth())
            .setCountLineNumbers(config.isCountLineNumbers())
            .setHeadlessParsing(config.getHeadlessParsing())
            .setMalformedHeaderStartsBody(config.isMalformedHeaderStartsBody());
    }

    public static class Builder {

        private boolean strictParsing;
        private int maxLineLen;
        private int maxHeaderCount;
        private int maxHeaderLen;
        private long maxContentLen;
        private int maxTotalHeaderCount;
        private long maxTotalHeaderLen;
        private int maxPartCount;
        private int maxNestingDepth;
        private boolean countLineNumbers;
        private String headlessParsing;
        private boolean malformedHeaderStartsBody;

        public Builder() {
            this.strictParsing = false;
            this.countLineNumbers = false;
            this.malformedHeaderStartsBody = false;
            this.maxLineLen = 1000;
            this.maxHeaderCount = 1000;
            this.maxHeaderLen = 10000;
            this.maxContentLen = -1;
            this.maxTotalHeaderCount = 16384;
            this.maxTotalHeaderLen = 1024 * 1024;
            this.maxPartCount = 512;
            this.maxNestingDepth = 64;
            this.headlessParsing = null;
        }

        /**
         * Define the behaviour for dealing with malformed headers while in lenient
         * mode
         *
         * @param malformedHeaderStartsBody
         *            <code>true</code> to make the parser interpret a malformed
         *            header as end of the headers and as part of the body (as if
         *            the CRLF separator was missing). <code>false</code> to simply
         *            ignore malformed headers and continue parsing headers from the
         *            following line.
         */
        public Builder setMalformedHeaderStartsBody(boolean malformedHeaderStartsBody) {
            this.malformedHeaderStartsBody = malformedHeaderStartsBody;
            return this;
        }

        /**
         * Defines whether minor violations of the MIME specification should be
         * tolerated or should result in a {@link MimeException}. If this parameter
         * is set to <code>true</code>, a strict interpretation of the MIME
         * specification will be enforced, If this parameter is set to
         * <code>false</code> minor violations will result in a warning in the log.
         * <p>
         * Default value: <code>false</code>
         *
         * @param strictParsing
         *            value of the strict parsing mode
         */
        public Builder setStrictParsing(boolean strictParsing) {
            this.strictParsing = strictParsing;
            return this;
        }

        /**
         * Sets the maximum line length limit. Parsing of a MIME entity will be
         * terminated with a {@link MimeException} if a line is encountered that
         * exceeds the maximum length limit. If this parameter is set to a non
         * positive value the line length check will be disabled.
         * <p>
         * A line terminator counts as one byte, whether LF or CRLF, so that a line of
         * exactly <code>maxLineLen</code> bytes is accepted: the default accepts the
         * 998 characters + CRLF lines of RFC 5322. A line is measured up to its LF: header
         * lines that end with a bare CR count together.
         * <p>
         * Default value: <code>1000</code>
         *
         * @param maxLineLen
         *            maximum line length limit
         */
        public Builder setMaxLineLen(int maxLineLen) {
            this.maxLineLen = maxLineLen;
            return this;
        }

        /**
         * Sets the maximum header limit. Parsing of a MIME entity will be
         * terminated with a {@link MimeException} if the number of headers exceeds
         * the maximum limit. If this parameter is set to a non positive value the
         * header limit check will be disabled.
         * <p>
         * Default value: <code>1000</code>
         *
         * @param maxHeaderCount
         *            maximum header limit
         */
        public Builder setMaxHeaderCount(int maxHeaderCount) {
            this.maxHeaderCount = maxHeaderCount;
            return this;
        }

        /**
         * Sets the maximum header length limit. Parsing of a MIME entity will be
         * terminated with a {@link MimeException} if the total length of a header
         * exceeds this limit. If this parameter is set to a non positive value the
         * header length check will be disabled.
         * <p>
         * A message header may be folded across multiple lines. This configuration
         * parameter is used to limit the total length of a header, i.e. the sum of
         * the length of all lines the header spans across (including line
         * terminators, each counting as one byte, whether LF or CRLF). A header of
         * exactly <code>maxHeaderLen</code> bytes is accepted. Headers that end with a bare CR
         * count together, up to the next LF.
         * <p>
         * Default value: <code>10000</code>
         *
         * @param maxHeaderLen
         *            maximum header length limit
         */
        public Builder setMaxHeaderLen(int maxHeaderLen) {
            this.maxHeaderLen = maxHeaderLen;
            return this;
        }

        /**
         * Sets the maximum content length limit. Parsing of a MIME entity will be
         * terminated with a {@link MimeException} if a content body exceeds the
         * maximum length limit. If this parameter is set to a non positive value
         * the content length check will be disabled.
         * <p>
         * A content body of exactly <code>maxContentLen</code> bytes is accepted. A longer
         * one raises a {@link org.apache.james.mime4j.io.MaxContentLengthLimitException},
         * wrapped into a {@link org.apache.james.mime4j.MimeIOException} when the body is
         * read through an {@link java.io.InputStream}.
         * <p>
         * Default value: <code>-1</code>
         *
         * @param maxContentLen
         *            maximum content length limit
         */
        public Builder setMaxContentLen(long maxContentLen) {
            this.maxContentLen = maxContentLen;
            return this;
        }

        /**
         * Sets the maximum number of header fields a message may contain in
         * total, across every entity. Parsing will be terminated with a
         * {@link org.apache.james.mime4j.io.MaxHeaderLimitException} if a message
         * carries more fields than this limit. If this parameter is set to a non
         * positive value the total header count check will be disabled.
         * <p>
         * This complements {@link #setMaxHeaderCount(int)}, which is enforced per
         * entity and therefore multiplies by {@link #setMaxPartCount(int)}: a
         * message may hold few enough fields in every single entity yet still
         * carry a very large number of them overall. Only a message wide budget
         * bounds the retained header graph independently of the part count.
         * <p>
         * Default value: <code>16384</code>
         *
         * @param maxTotalHeaderCount
         *            maximum total header count limit
         */
        public Builder setMaxTotalHeaderCount(int maxTotalHeaderCount) {
            this.maxTotalHeaderCount = maxTotalHeaderCount;
            return this;
        }

        /**
         * Sets the maximum number of bytes a message may spend on header fields in
         * total, across every entity. Parsing will be terminated with a
         * {@link org.apache.james.mime4j.io.MaxHeaderLengthLimitException} if a
         * message carries more header bytes than this limit. If this parameter is
         * set to a non positive value the total header length check is disabled.
         * <p>
         * This is to {@link #setMaxHeaderLen(int)} what
         * {@link #setMaxTotalHeaderCount(int)} is to {@link #setMaxHeaderCount(int)}.
         * A per header bound multiplies by the number of entities: {@code Content-Type}
         * and {@code Content-Disposition} occur once per part, so bounding each one
         * still leaves {@link #setMaxPartCount(int)} times that much. Address, group
         * and parameter lists are retained as one object per item, so only a message
         * wide budget on header bytes bounds the retained graph.
         * <p>
         * Default value: <code>1048576</code> (1 MB)
         *
         * @param maxTotalHeaderLen
         *            maximum total header length limit
         */
        public Builder setMaxTotalHeaderLen(long maxTotalHeaderLen) {
            this.maxTotalHeaderLen = maxTotalHeaderLen;
            return this;
        }

        /**
         * Sets the maximum number of MIME entities (body parts and embedded
         * messages) a message may be made of. Parsing will be terminated with a
         * {@link org.apache.james.mime4j.io.MaxPartCountLimitException} if a
         * message contains more entities than this limit. If this parameter is
         * set to a non positive value the part count check will be disabled.
         * <p>
         * The top level message itself is not counted, so a limit of
         * <code>1</code> allows a multipart message holding a single body part.
         * <p>
         * Unlike {@link #setMaxHeaderCount(int)} and
         * {@link #setMaxContentLen(long)}, which are enforced per entity, this
         * limit applies to the message as a whole. Without it a small message
         * made of a very large number of tiny parts can make a consumer
         * building an object graph per part exhaust its memory.
         * <p>
         * Default value: <code>512</code>
         *
         * @param maxPartCount
         *            maximum part count limit
         */
        public Builder setMaxPartCount(int maxPartCount) {
            this.maxPartCount = maxPartCount;
            return this;
        }

        /**
         * Sets the maximum nesting depth of MIME entities. Parsing will be
         * terminated with a
         * {@link org.apache.james.mime4j.io.MaxNestingDepthLimitException} if
         * entities are nested more deeply than this limit. If this parameter is
         * set to a non positive value the nesting depth check will be disabled.
         * <p>
         * The top level message is at depth <code>1</code>, so a limit of
         * <code>2</code> allows a multipart message whose body parts are not
         * themselves multipart or embedded messages.
         * <p>
         * Default value: <code>64</code>
         *
         * @param maxNestingDepth
         *            maximum nesting depth limit
         */
        public Builder setMaxNestingDepth(int maxNestingDepth) {
            this.maxNestingDepth = maxNestingDepth;
            return this;
        }

        /**
         * Defines whether the parser should count line numbers. If enabled line
         * numbers are included in the debug output.
         * <p>
         * Default value: <code>false</code>
         *
         * @param countLineNumbers
         *            value of the line number counting mode.
         */
        public Builder setCountLineNumbers(boolean countLineNumbers) {
            this.countLineNumbers = countLineNumbers;
            return this;
        }

        /**
         * Defines a default content type. When not null, indicates that the parsing
         * should be headless.
         * <p>
         * Default value: <code>null</code>
         *
         * @param contentType
         *            value of the default content type when parsing headless, null
         *            otherwise
         * @see org.apache.james.mime4j.parser.MimeStreamParser#parse(java.io.InputStream)
         */
        public Builder setHeadlessParsing(String contentType) {
            this.headlessParsing = contentType;
            return this;
        }

        public MimeConfig build() {
            return new MimeConfig(
                    strictParsing,
                    maxLineLen,
                    maxHeaderCount,
                    maxHeaderLen,
                    maxContentLen,
                    maxTotalHeaderCount,
                    maxTotalHeaderLen,
                    maxPartCount,
                    maxNestingDepth,
                    countLineNumbers,
                    headlessParsing,
                    malformedHeaderStartsBody);
        }

    }

}
