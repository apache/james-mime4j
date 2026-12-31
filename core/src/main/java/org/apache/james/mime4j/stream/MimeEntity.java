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

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;

import org.apache.james.mime4j.MimeException;
import org.apache.james.mime4j.MimeIOException;
import org.apache.james.mime4j.codec.Base64InputStream;
import org.apache.james.mime4j.codec.DecodeMonitor;
import org.apache.james.mime4j.codec.QuotedPrintableInputStream;
import org.apache.james.mime4j.io.BufferedLineReaderInputStream;
import org.apache.james.mime4j.io.LimitedInputStream;
import org.apache.james.mime4j.io.LineNumberSource;
import org.apache.james.mime4j.io.LineReaderInputStream;
import org.apache.james.mime4j.io.LineReaderInputStreamAdaptor;
import org.apache.james.mime4j.io.MaxContentLengthLimitException;
import org.apache.james.mime4j.io.MaxHeaderLengthLimitException;
import org.apache.james.mime4j.io.MaxHeaderLimitException;
import org.apache.james.mime4j.io.MaxLineLimitException;
import org.apache.james.mime4j.io.MimeBoundaryInputStream;
import org.apache.james.mime4j.util.BufferRecycler;
import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.CharsetUtil;
import org.apache.james.mime4j.util.MimeUtil;
import org.apache.james.mime4j.util.RecycledByteArrayBuffer;

class MimeEntity implements EntityStateMachine {
    protected static final ThreadLocal<SoftReference<BufferRecycler>> _recyclerRef = new ThreadLocal<>();

    public static BufferRecycler getBufferRecycler() {
        SoftReference<BufferRecycler> ref = _recyclerRef.get();
        BufferRecycler br = (ref == null) ? null : ref.get();

        if (br == null) {
            br = new BufferRecycler();
            ref = new SoftReference<>(br);
            _recyclerRef.set(ref);
        }
        return br;
    }

    private final EntityState endState;
    private final MimeConfig config;
    private final DecodeMonitor monitor;
    private final FieldBuilder fieldBuilder;
    private final BodyDescriptorBuilder bodyDescBuilder;

    private final ByteArrayBuffer linebuf;
    /** A line read whole that holds bare CRs, null when there is none: the header lines from headerLinesPos are not read yet. */
    private ByteArrayBuffer headerLines;
    private int headerLinesPos;
    /** The bytes received of the current field when CRs of its line ends were dropped and it may have to be unread, or null. */
    private ByteArrayBuffer receivedField;
    private int droppedCrs;
    private final LineNumberSource lineSource;
    private final BufferedLineReaderInputStream inbuffer;

    private EntityState state;
    private int lineCount;
    private boolean endOfHeader;
    private int headerCount;
    private Field field;
    private BodyDescriptor body;

    private RecursionMode recursionMode;
    private MimeBoundaryInputStream currentMimePartStream;
    private boolean stopped;
    /** The entity this body part or encapsulated message belongs to, null for the root. */
    private MimeEntity parent;
    /** Whether the content of this entity was parsed as an encapsulated message. */
    private boolean encapsulating;
    /** The decoder of the encapsulated message, closed once this entity has read its content. */
    private InputStream encapsulatedDecoder;
    private LineReaderInputStreamAdaptor dataStream;
    /** The limited view of {@link #dataStream}, shared by every reader of the current content. */
    private InputStream limitedContentStream;
    private LineReaderInputStreamAdaptor limitedContentStreamSource;

    private byte[] tmpbuf;

    MimeEntity(
            LineNumberSource lineSource,
            InputStream instream,
            MimeConfig config,
            EntityState startState,
            EntityState endState,
            DecodeMonitor monitor,
            FieldBuilder fieldBuilder,
            BodyDescriptorBuilder bodyDescBuilder) {
        super();
        this.config = config;
        this.state = startState;
        this.endState = endState;
        this.monitor = monitor;
        this.fieldBuilder = fieldBuilder;
        this.bodyDescBuilder = bodyDescBuilder;
        this.linebuf = new ByteArrayBuffer(64);
        this.lineCount = 0;
        this.endOfHeader = false;
        this.headerCount = 0;
        this.lineSource = lineSource;
        this.inbuffer = new BufferedLineReaderInputStream(
                instream,
                4 * 1024,
                config.getMaxLineLen());
        this.dataStream = new LineReaderInputStreamAdaptor(
                inbuffer,
                config.getMaxLineLen());
    }

    MimeEntity(
            LineNumberSource lineSource,
            InputStream instream,
            MimeConfig config,
            BodyDescriptorBuilder bodyDescBuilder) {
        this(lineSource, instream, config,
                EntityState.T_START_MESSAGE, EntityState.T_END_MESSAGE,
                config.isStrictParsing() ? DecodeMonitor.STRICT : DecodeMonitor.SILENT,
                new DefaultFieldBuilder(fieldLengthLimit(config)),
                bodyDescBuilder);
    }

    MimeEntity(
            LineNumberSource lineSource,
            InputStream instream,
            FieldBuilder fieldBuilder,
            BodyDescriptorBuilder bodyDescBuilder) {
        this(lineSource, instream, MimeConfig.DEFAULT,
                EntityState.T_START_MESSAGE, EntityState.T_END_MESSAGE,
                DecodeMonitor.SILENT,
                fieldBuilder,
                bodyDescBuilder);
    }

    MimeEntity(
            LineNumberSource lineSource,
            InputStream instream,
            BodyDescriptorBuilder bodyDescBuilder) {
        this(lineSource, instream, MimeConfig.DEFAULT,
                EntityState.T_START_MESSAGE, EntityState.T_END_MESSAGE,
                DecodeMonitor.SILENT,
                new DefaultFieldBuilder(-1),
                bodyDescBuilder);
    }

    public EntityState getState() {
        return state;
    }

    public RecursionMode getRecursionMode() {
        return recursionMode;
    }

    public void setRecursionMode(RecursionMode recursionMode) {
        this.recursionMode = recursionMode;
    }

    public void stop() {
        stopSoft();
        inbuffer.release();
        getBufferRecycler().releaseByteBuffer(0, tmpbuf);
    }

    public void stopSoft() {
        this.stopped = true;
        if(currentMimePartStream != null) {
            try {
                currentMimePartStream.close();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
        this.inbuffer.truncate();
    }

    private int getLineNumber() {
        if (lineSource == null)
            return -1;
        else
            return lineSource.getLineNumber();
    }

    private LineReaderInputStream getDataStream() {
        return dataStream;
    }

    /**
     * Creates an indicative message suitable for display
     * based on the given event and the current state of the system.
     * @param event <code>Event</code>, not null
     * @return message suitable for use as a message in an exception
     * or for logging
     */
    protected String message(Event event) {
        final String message;
        if (event == null) {
            message = "Event is unexpectedly null.";
        } else {
            message = event.toString();
        }

        int lineNumber = getLineNumber();
        if (lineNumber <= 0)
            return message;
        else
            return "Line " + lineNumber + ": " + message;
    }

    protected void monitor(Event event) throws MimeException, IOException {
        if (monitor.isListening()) {
            String message = message(event);
            if (monitor.warn(message, "ignoring")) {
                throw new MimeParseEventException(event);
            }
        }
    }

    /**
     * The length over which a header field cannot be accepted: maxHeaderLen, or when it is turned
     * off, maxTotalHeaderLen, which a single field cannot exceed either. Without it, turning off
     * maxHeaderLen (as MessageMatcher did) let one field be buffered whole, several times over,
     * before the message wide limit rejected it.
     *
     * @return the limit, or -1 when there is none.
     */
    static int fieldLengthLimit(final MimeConfig config) {
        int maxHeaderLen = config.getMaxHeaderLen();
        if (maxHeaderLen > 0) {
            return maxHeaderLen;
        }
        long maxTotalHeaderLen = config.getMaxTotalHeaderLen();
        return maxTotalHeaderLen > 0 ? (int) Math.min(maxTotalHeaderLen, Integer.MAX_VALUE) : -1;
    }

    /**
     * The length of a header line as {@link DefaultFieldBuilder#append} counts it: a CRLF line end
     * counts as one byte.
     */
    private static int measuredLength(final ByteArrayBuffer line) {
        int len = line.length();
        if (len > 1 && line.byteAt(len - 1) == '\n' && line.byteAt(len - 2) == '\r') {
            return len - 1;
        }
        return len;
    }

    /**
     * A bare CR ends a header line too, as for other mail readers: when the line read holds some,
     * leaves its first header line in {@link #linebuf} and the next ones in {@link #headerLines}.
     * The CRs right before the LF belong to the line end. No byte is changed: what follows the
     * header goes back to the stream as it was received.
     *
     * <p>A CR right before a delimiter of an enclosing multipart ends no line: the delimiter search
     * only looks after a LF, so the delimiter would become the text of this entity, and a delimiter
     * again once the message is written.</p>
     */
    private void splitAtBareCr() throws IOException, MimeException {
        int cr = linebuf.indexOf((byte) '\r');
        // Apart from the hot path: most lines hold no CR but that of their CRLF
        if (cr != -1 && (cr != linebuf.length() - 2 || linebuf.byteAt(cr + 1) != '\n')) {
            splitAt(cr);
        }
    }

    private void splitAt(int cr) throws IOException, MimeException {
        int len = linebuf.length();
        int end = endOfText(linebuf);
        boolean split = cr < end;
        if (!split && len - end <= 2) {
            return;
        }
        if (split) {
            headerLines = new ByteArrayBuffer(linebuf.toByteArray(), true);
            headerLinesPos = 0;
            linebuf.clear();
            nextHeaderLine();
        }
        monitor(Event.BARE_CR_IN_HEADER);
    }

    /** The index of the line end: any number of CRs then a LF, or one CR. */
    private static int endOfText(ByteArrayBuffer line) {
        int end = line.length();
        if (end > 0 && line.byteAt(end - 1) == '\n') {
            end--;
            while (end > 0 && line.byteAt(end - 1) == '\r') {
                end--;
            }
        } else if (end > 0 && line.byteAt(end - 1) == '\r') {
            end--;
        }
        return end;
    }

    /** Adds {@link #linebuf} to the field, with a CRLF for a line end of several CRs. */
    private void appendToField(int maxHeaderLen) throws MimeException {
        int length = linebuf.length();
        if (receivedField == null && (length < 3 || linebuf.byteAt(length - 3) != '\r' || linebuf.byteAt(length - 2) != '\r')) {
            // The usual line end
            fieldBuilder.append(linebuf);
        } else {
            appendWithCrs(maxHeaderLen);
        }
    }

    private void appendWithCrs(int maxHeaderLen) throws MimeException {
        int length = linebuf.length();
        int end = endOfText(linebuf);
        int dropped = length - end - 2;
        keepReceived(dropped, maxHeaderLen);
        if (receivedField != null) {
            receivedField.append(linebuf.buffer(), 0, linebuf.length());
        }
        if (dropped > 0) {
            linebuf.setLength(end);
            linebuf.append('\r');
            linebuf.append('\n');
        }
        fieldBuilder.append(linebuf);
    }

    /** Starts to keep the field as it was received when CRs are dropped from it and it may have to be unread. */
    private void keepReceived(int dropped, int maxHeaderLen) throws MimeException {
        RecycledByteArrayBuffer raw = fieldBuilder.getRaw();
        // Without the raw content, nextField does not unread the field
        if (dropped > 0 && raw != null && config.isMalformedHeaderStartsBody()) {
            // The field does not count them, but they are kept
            droppedCrs += dropped;
            if (maxHeaderLen > 0 && droppedCrs > maxHeaderLen) {
                throw new MaxHeaderLengthLimitException("Maximum header length limit (" + maxHeaderLen + ") exceeded");
            }
            if (receivedField == null) {
                receivedField = new ByteArrayBuffer(raw.length() + linebuf.length());
                receivedField.append(raw.buffer(), 0, raw.length());
            }
        }
    }

    /** Moves the next line of {@link #headerLines} to {@link #linebuf}. */
    private int nextHeaderLine() {
        if (stopped) {
            headerLines = null;
            return -1;
        }
        int length = headerLines.length();
        int cr = headerLines.indexOf((byte) '\r', headerLinesPos, length);
        while (cr != -1 && isEnclosingDelimiter(headerLines, cr + 1)) {
            cr = headerLines.indexOf((byte) '\r', cr + 1, length);
        }
        int next = cr == -1 ? length : cr + 1;
        int lf = next;
        while (lf < length && headerLines.byteAt(lf) == '\r') {
            lf++;
        }
        if (lf == length - 1 && headerLines.byteAt(lf) == '\n') {
            // The CRs right before the LF
            next = length;
        }
        int read = next - headerLinesPos;
        linebuf.append(headerLines.buffer(), headerLinesPos, read);
        headerLinesPos = next;
        if (next == length) {
            headerLines = null;
        }
        return read;
    }

    /** Whether a header line is more than blanks. On the first line, which continues no field, blanks count as text. */
    private static boolean hasText(ByteArrayBuffer line, int from, int to, boolean firstLine) {
        if (firstLine) {
            return to > from;
        }
        for (int i = from; i < to; i++) {
            byte b = line.byteAt(i);
            if (b != CharsetUtil.SP && b != CharsetUtil.HT && b != '\r') {
                return true;
            }
        }
        return false;
    }

    /** Skips the CRs before the text of a line: they are not an empty line, and other mail readers go on with the header. */
    private void skipLeadingCrs(int maxHeaderLen) throws MimeException {
        int from = headerLinesPos;
        int length = headerLines.length();
        // All at once: nextHeaderLine() reads the whole run each time
        while (headerLinesPos < length && headerLines.byteAt(headerLinesPos) == '\r'
                && !isEnclosingDelimiter(headerLines, headerLinesPos + 1)) {
            headerLinesPos++;
        }
        keepReceived(linebuf.length() + headerLinesPos - from, maxHeaderLen);
        if (receivedField != null) {
            receivedField.append(linebuf.buffer(), 0, linebuf.length());
            receivedField.append(headerLines.buffer(), from, headerLinesPos - from);
        }
        linebuf.clear();
    }

    private boolean isEnclosingDelimiter(ByteArrayBuffer line, int from) {
        if (from >= line.length() || line.byteAt(from) != '-') {
            return false;
        }
        for (MimeEntity entity = parent; entity != null; entity = entity.parent) {
            if (entity.currentMimePartStream != null && entity.currentMimePartStream.isDelimiter(line, from)) {
                return true;
            }
        }
        return false;
    }

    /** Gives the lines left in {@link #headerLines} back to the stream: they belong to the body. */
    private boolean unreadHeaderLines(LineReaderInputStream instream) throws IOException {
        if (headerLines == null) {
            return true;
        }
        ByteArrayBuffer rest = new ByteArrayBuffer(headerLines.length() - headerLinesPos);
        rest.append(headerLines.buffer(), headerLinesPos, headerLines.length() - headerLinesPos);
        headerLines = null;
        return instream.unread(rest);
    }

    private void readRawField() throws IOException, MimeException {
        if (endOfHeader)
            throw new IllegalStateException();
        LineReaderInputStream instream = getDataStream();
        // A line of more than maxHeaderLen bytes cannot belong to an accepted field: stop
        // buffering it there, even when the line length is not bounded (MimeConfig.PERMISSIVE)
        int maxHeaderLen = fieldLengthLimit(config);
        int lineBound = maxHeaderLen > 0 && maxHeaderLen < Integer.MAX_VALUE ? maxHeaderLen + 1 : -1;
        try {
            for (;;) {
                // If there's still data stuck in the line buffer
                // copy it to the field buffer
                int len = linebuf.length();
                if (len > 0) {
                    appendToField(maxHeaderLen);
                }
                // Two CRs after some text end the header
                boolean afterBareCr = headerLines != null && len > 0 && linebuf.byteAt(len - 1) == '\r'
                    && hasText(linebuf, 0, len - 1, lineCount == 1);
                linebuf.clear();
                int read;
                if (headerLines != null) {
                    read = nextHeaderLine();
                } else {
                    read = instream.readLine(linebuf, lineBound);
                    // Whether the line was cut short or read whole depends on whether its LF came in
                    // the read that crossed the bound: reject any line over the limit, so that the
                    // field before it is never emitted, whatever the read sizes
                    if (lineBound > 0 && measuredLength(linebuf) > maxHeaderLen) {
                        linebuf.clear();
                        throw new MaxHeaderLengthLimitException(config.getMaxHeaderLen() > 0
                            ? "Maximum header length limit (" + maxHeaderLen + ") exceeded"
                            : "Maximum total header length limit (" + maxHeaderLen + ") exceeded");
                    }
                    if (instream.mayHoldBareCr()) {
                        splitAtBareCr();
                    }
                }
                if (read == -1) {
                    if (!stopped) {
                        // A header cut short by stop() is not a malformed message
                        monitor(Event.HEADERS_PREMATURE_END);
                    }
                    endOfHeader = true;
                    break;
                }
                int first = linebuf.length() == 0 ? '\n' : linebuf.byteAt(0);
                if ((first == '\r' || first == '\n') && endOfText(linebuf) == 0) {
                    if (headerLines != null && !afterBareCr && lineCount > 0) {
                        skipLeadingCrs(maxHeaderLen);
                        continue;
                    }
                    // empty line detected
                    endOfHeader = true;
                    if (headerLines != null) {
                        unreadHeaderLines(instream);
                    }
                    break;
                }
                lineCount++;
                if (lineCount > 1) {
                    int ch = linebuf.byteAt(0);
                    if (ch != CharsetUtil.SP && ch != CharsetUtil.HT) {
                        // new header detected
                        break;
                    }
                }
            }
        } catch (MaxLineLimitException e) {
            throw new MimeException(e);
        }
    }

    protected boolean nextField() throws MimeException, IOException {
        int maxHeaderCount = config.getMaxHeaderCount();
        // the loop is here to transparently skip invalid headers
        for (;;) {
            if (endOfHeader) {
                return false;
            }
            if (maxHeaderCount > 0 && headerCount >= maxHeaderCount) {
                throw new MaxHeaderLimitException("Maximum header limit (" + maxHeaderCount + ") exceeded");
            }
            headerCount++;
            fieldBuilder.reset();
            receivedField = null;
            droppedCrs = 0;
            readRawField();
            try {
                RawField rawfield = fieldBuilder.build();
                if (rawfield == null) {
                    continue;
                }
                if (rawfield.getDelimiterIdx() != rawfield.getName().length()) {
                    monitor(Event.OBSOLETE_HEADER);
                }
                Field parsedField = bodyDescBuilder.addField(rawfield);
                field = parsedField != null ? parsedField : rawfield;
                return true;
            } catch (MimeParseEventException e) {
                if (stopped) {
                    // Nothing, or only the line read ahead, is left to parse: the header ends here
                    return false;
                }
                // the monitor turned an event of a valid field, such as OBSOLETE_HEADER, into a
                // failure: report that event, not INVALID_HEADER, and do not warn a second time
                throw e;
            } catch (MimeException e) {
                if (stopped) {
                    // Nothing, or only the line read ahead, is left to parse: the header ends here
                    return false;
                }
                monitor(Event.INVALID_HEADER);
                if (config.isMalformedHeaderStartsBody()) {
                    LineReaderInputStream instream = getDataStream();
                    RecycledByteArrayBuffer buf = fieldBuilder.getRaw();
                    // Complain, if raw data is not available or cannot be 'unread'
                    // The line read ahead (next field or empty line) belongs to the body too
                    if (buf == null
                        || !unreadHeaderLines(instream)
                        || (linebuf.length() > 0 && !instream.unread(linebuf))
                        || !(receivedField != null ? instream.unread(receivedField) : instream.unread(buf))) {
                        throw new MimeParseEventException(Event.INVALID_HEADER);
                    }
                    linebuf.clear();
                    return false;
                }
            }
        }
    }

    public EntityStateMachine advance() throws IOException, MimeException {
        switch (state) {
        case T_START_MESSAGE:
            state = EntityState.T_START_HEADER;
            break;
        case T_START_BODYPART:
            state = EntityState.T_START_HEADER;
            break;
        case T_START_HEADER:
            bodyDescBuilder.reset();
            advanceToNextField();
            break;
        case T_FIELD:
            advanceToNextField();
            break;
        case T_END_HEADER:
            body = bodyDescBuilder.build();
            String mimeType = body.getMimeType();
            if (recursionMode == RecursionMode.M_FLAT) {
                state = EntityState.T_BODY;
            } else if (MimeUtil.isMultipart(mimeType)) {
                state = EntityState.T_START_MULTIPART;
                clearMimePartStream();
            } else if (recursionMode != RecursionMode.M_NO_RECURSE
                    && MimeUtil.isMessage(mimeType) && !stopped) {
                // Once stopped, the encapsulated message is not parsed: there is nothing left to read
                state = EntityState.T_BODY;
                encapsulating = true;
                return nextMessage();
            } else {
                state = EntityState.T_BODY;
            }
            break;
        case T_START_MULTIPART:
            if (dataStream.isUsed()) {
                advanceToBoundary();
                state = EntityState.T_END_MULTIPART;
                break;
            }
            createMimePartStream();
            state = EntityState.T_PREAMBLE;
            if (currentMimePartStream.isEmptyStream()) {
                // no preamble to report
                return advanceToNextPart();
            }
            break;
        case T_PREAMBLE:
            return advanceToNextPart();
        case T_EPILOGUE:
            state = EntityState.T_END_MULTIPART;
            break;
        case T_BODY:
            drainContent();
            closeEncapsulatedDecoder();
            state = endState;
            break;
        case T_END_MULTIPART:
            state = endState;
            break;
        default:
            if (state == endState) {
                state = EntityState.T_END_OF_STREAM;
                break;
            }
            throw new IllegalStateException("Invalid state: " + stateToString(state));
        }
        return null;
    }

    private void advanceToNextField() throws IOException, MimeException {
        state = nextField() ? EntityState.T_FIELD : EntityState.T_END_HEADER;
    }

    /**
     * Skips what is left of the preamble or of the current part.
     *
     * @return the next part, or <code>null</code> when there is none: this entity is then at the
     *  epilogue, or at the end of the multipart when there is no epilogue either.
     */
    private EntityStateMachine advanceToNextPart() throws IOException, MimeException {
        advanceToBoundary();
        if (stopped) {
            // stop(): the multipart ends here, whatever the part stream still holds. A part cut
            // short is not a malformed message, and no new part starts.
            clearMimePartStream();
            state = EntityState.T_END_MULTIPART;
            return null;
        }
        if (currentMimePartStream.isDelimiterLineMalformed()) {
            monitor(Event.MALFORMED_DELIMITER);
        }
        if (currentMimePartStream.eof() && !currentMimePartStream.isLastPart()) {
            monitor(Event.MIME_BODY_PREMATURE_END);
        } else if (!currentMimePartStream.isLastPart()) {
            clearMimePartStream();
            createMimePartStream();
            return nextMimeEntity();
        }
        boolean noEpilogue = currentMimePartStream.isFullyConsumed();
        clearMimePartStream();
        state = noEpilogue ? EntityState.T_END_MULTIPART : EntityState.T_EPILOGUE;
        return null;
    }

    private void createMimePartStream() throws MimeException, IOException {
        String boundary = body.getBoundary();
        if (boundary == null) {
            throw new MimeException("Multipart body does not have a valid boundary");
        }
        try {
            currentMimePartStream = new MimeBoundaryInputStream(inbuffer, boundary,
                    config.isStrictParsing());
        } catch (IllegalArgumentException e) {
            // thrown when boundary is too long
            throw new MimeException(e.getMessage(), e);
        }
        dataStream = new LineReaderInputStreamAdaptor(
                currentMimePartStream,
                config.getMaxLineLen());
    }

    private void clearMimePartStream() {
        currentMimePartStream = null;
        dataStream = new LineReaderInputStreamAdaptor(
                inbuffer,
                config.getMaxLineLen());
    }

    private void advanceToBoundary() throws IOException, MimeException {
        if (!dataStream.eof()) {
            if (tmpbuf == null) {
                tmpbuf = getBufferRecycler().allocByteBuffer(0, 2048);
            }
            drain(getLimitedContentStream());
        }
    }

    private void drain(InputStream instream) throws IOException, MimeException {
        try {
            while (instream.read(tmpbuf)!= -1) {
            }
        } catch (MimeIOException e) {
            if (e.getCause() instanceof MaxContentLengthLimitException) {
                // A parse error: report it as next() documents
                throw e.getCause();
            }
            throw e;
        }
    }

    /**
     * Applies the content limit to the whole content of a nested entity, here where the bytes
     * already read are counted, including what a decoder read ahead. Left to the parent, the rest
     * would count from 0, so the outcome would depend on the size of the reads. An encapsulated
     * message limits its own entities: what is left of it after them (data after the base64 pad,
     * an epilogue) is read and discarded, whatever its size.
     */
    private void drainContent() throws IOException, MimeException {
        if (parent == null || stopped || config.getMaxContentLen() <= 0) {
            return;
        }
        if (encapsulating) {
            if (tmpbuf == null) {
                tmpbuf = getBufferRecycler().allocByteBuffer(0, 2048);
            }
            drain(dataStream);
        } else {
            advanceToBoundary();
        }
    }

    private EntityStateMachine nextMessage() {
        // optimize nesting of streams returning the "lower" stream instead of
        // always return dataStream (that would add a LineReaderInputStreamAdaptor in the chain)
        InputStream instream = currentMimePartStream != null ? currentMimePartStream : inbuffer;
        InputStream decoded = decodedStream(instream);
        if (decoded != instream) {
            encapsulatedDecoder = decoded;
        }
        return nextMimeEntity(EntityState.T_START_MESSAGE, EntityState.T_END_MESSAGE, new CloseShield(decoded));
    }

    private void closeEncapsulatedDecoder() throws IOException {
        if (encapsulatedDecoder != null) {
            encapsulatedDecoder.close();
            encapsulatedDecoder = null;
        }
    }

    /**
     * Closing a body of the encapsulated message (MimeStreamParser does) must not close what this
     * entity reads after it, as MimeBoundaryInputStream#close guarantees inside a multipart.
     */
    private static final class CloseShield extends FilterInputStream {
        CloseShield(InputStream in) {
            super(in);
        }

        @Override
        public void close() {
        }
    }

    private InputStream decodedStream(InputStream instream) {
        String transferEncoding = body.getTransferEncoding();
        if (MimeUtil.isBase64Encoding(transferEncoding)) {
            instream = new Base64InputStream(instream, monitor);
        } else if (MimeUtil.isQuotedPrintableEncoded(transferEncoding)) {
            instream = new QuotedPrintableInputStream(instream, monitor);
        }
        return instream;
    }

    private EntityStateMachine nextMimeEntity() {
        return nextMimeEntity(EntityState.T_START_BODYPART, EntityState.T_END_BODYPART, currentMimePartStream);
    }

    private EntityStateMachine nextMimeEntity(EntityState startState, EntityState endState, InputStream instream) {
        if (recursionMode == RecursionMode.M_RAW) {
            return new RawEntity(instream);
        } else {
            MimeEntity mimeentity = new MimeEntity(
                    lineSource,
                    instream,
                    config,
                    startState,
                    endState,
                    monitor,
                    fieldBuilder,
                    bodyDescBuilder.newChild());
            mimeentity.setRecursionMode(recursionMode);
            mimeentity.parent = this;
            return mimeentity;
        }
    }

    /**
     * The content limit applies to the whole content, whatever the number of streams it is read
     * through: every call for the same content returns the same stream.
     */
    private InputStream getLimitedContentStream() {
        long maxContentLimit = config.getMaxContentLen();
        if (maxContentLimit <= 0) {
            return dataStream;
        }
        if (limitedContentStreamSource != dataStream) {
            limitedContentStream = new LimitedInputStream(dataStream, maxContentLimit);
            limitedContentStreamSource = dataStream;
        }
        return limitedContentStream;
    }

    /**
     * <p>Gets a descriptor for the current entity.
     * This method is valid if {@link #getState()} returns:</p>
     * <ul>
     * <li>{@link EntityState#T_BODY}</li>
     * <li>{@link EntityState#T_START_MULTIPART}</li>
     * <li>{@link EntityState#T_EPILOGUE}</li>
     * <li>{@link EntityState#T_PREAMBLE}</li>
     * </ul>
     * @return <code>BodyDescriptor</code>, not nulls
     */
    public BodyDescriptor getBodyDescriptor() {
        switch (getState()) {
        case T_BODY:
        case T_START_MULTIPART:
        case T_PREAMBLE:
        case T_EPILOGUE:
        case T_END_OF_STREAM:
            return body;
        default:
            throw new IllegalStateException("Invalid state :" + stateToString(state));
        }
    }

    /**
     * This method is valid, if {@link #getState()} returns {@link EntityState#T_FIELD}.
     * @return String with the fields raw contents.
     * @throws IllegalStateException {@link #getState()} returns another
     *   value than {@link EntityState#T_FIELD}.
     */
    public Field getField() {
        switch (getState()) {
        case T_FIELD:
            return field;
        default:
            throw new IllegalStateException("Invalid state :" + stateToString(state));
        }
    }

    /**
     * @see org.apache.james.mime4j.stream.EntityStateMachine#getContentStream()
     */
    public InputStream getContentStream() {
        switch (state) {
        case T_START_MULTIPART:
        case T_PREAMBLE:
        case T_EPILOGUE:
        case T_BODY:
            return getLimitedContentStream();
        default:
            throw new IllegalStateException("Invalid state: " + stateToString(state));
        }
    }

    /**
     * @see org.apache.james.mime4j.stream.EntityStateMachine#getDecodedContentStream()
     */
    public InputStream getDecodedContentStream() throws IllegalStateException {
        return decodedStream(getContentStream());
    }

    @Override
    public String toString() {
        return getClass().getName() + " [" + stateToString(state)
        + "][" + body.getMimeType() + "][" + body.getBoundary() + "]";
    }

    /**
     * Renders a state as a string suitable for logging.
     * @param state
     * @return rendered as string, not null
     */
    public static String stateToString(EntityState state) {
        final String result;
        switch (state) {
            case T_END_OF_STREAM:
                result = "End of stream";
                break;
            case T_START_MESSAGE:
                result = "Start message";
                break;
            case T_END_MESSAGE:
                result = "End message";
                break;
            case T_RAW_ENTITY:
                result = "Raw entity";
                break;
            case T_START_HEADER:
                result = "Start header";
                break;
            case T_FIELD:
                result = "Field";
                break;
            case T_END_HEADER:
                result = "End header";
                break;
            case T_START_MULTIPART:
                result = "Start multipart";
                break;
            case T_END_MULTIPART:
                result = "End multipart";
                break;
            case T_PREAMBLE:
                result = "Preamble";
                break;
            case T_EPILOGUE:
                result = "Epilogue";
                break;
            case T_START_BODYPART:
                result = "Start bodypart";
                break;
            case T_END_BODYPART:
                result = "End bodypart";
                break;
            case T_BODY:
                result = "Body";
                break;
            default:
                result = "Unknown";
                break;
        }
        return result;
    }

}
