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

package org.apache.james.mime4j.io;

import org.apache.james.mime4j.util.ByteArrayBuffer;
import org.apache.james.mime4j.util.RecycledByteArrayBuffer;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Input stream capable of reading lines of text.
 */
public abstract class LineReaderInputStream extends FilterInputStream {

    protected LineReaderInputStream(InputStream in) {
        super(in);
    }

    /**
     * Reads one line of text into the given {@link ByteArrayBuffer}.
     *
     * @param dst Destination
     * @return number of bytes copied or <code>-1</code> if the end of
     * the stream has been reached.
     *
     * @throws MaxLineLimitException if the line exceeds a limit on
     *   the line length imposed by a subclass.
     * @throws IOException in case of an I/O error.
     */
    public abstract int readLine(final ByteArrayBuffer dst)
            throws MaxLineLimitException, IOException;

    /**
     * Reads one line of text into the given {@link ByteArrayBuffer}, but stops once
     * <code>dst</code> holds more than <code>maxLen</code> bytes and no line feed: the rest of
     * the line is then left unread, so that a caller with its own bound does not buffer a line
     * it is bound to reject, whatever the line length limit of this stream.
     *
     * <p>The default implementation ignores <code>maxLen</code>.</p>
     *
     * @param dst Destination
     * @param maxLen bound on the bytes held by <code>dst</code> before the line is cut short,
     *   a non positive value disables it
     * @return number of bytes copied or <code>-1</code> if the end of
     * the stream has been reached.
     *
     * @throws MaxLineLimitException if the line exceeds a limit on
     *   the line length imposed by a subclass.
     * @throws IOException in case of an I/O error.
     */
    public int readLine(final ByteArrayBuffer dst, int maxLen)
            throws MaxLineLimitException, IOException {
        return readLine(dst);
    }

    /**
     * Whether the last line read may hold a CR that is not right before its LF. <code>false</code> is
     * exact: the caller does not need to look for one. The default implementation does not know, and
     * returns <code>true</code>.
     */
    public boolean mayHoldBareCr() {
        return true;
    }

    /**
     * Whether a line read with {@link #readLine(ByteArrayBuffer, int)} was cut short by its bound.
     */
    public static boolean isCutShort(ByteArrayBuffer dst, int maxLen) {
        int len = dst.length();
        return maxLen > 0 && len > maxLen && dst.byteAt(len - 1) != '\n';
    }

    /**
     * Tries to unread the last read line.
     *
     * Implementation may refuse to unread a new buffer until the previous
     * unread one has been competely consumed.
     *
     * Implementations will directly use the byte array backed by buf, so
     * make sure to not alter it anymore once this method has been called.
     *
     * @return true if the unread has been succesfull.
     */
    public abstract boolean unread(ByteArrayBuffer buf);
    public abstract boolean unread(RecycledByteArrayBuffer buf);

    /**
     * Whether the line read so far in <code>dst</code> exceeds <code>maxLineLen</code>: a line of
     * exactly <code>maxLineLen</code> bytes is accepted. The line is measured as if it ended with a
     * single LF, whatever its actual terminator or the lack of one, so that a line accepted with a
     * LF (or at the end of the input) is also accepted once written with CRLF.
     */
    protected static boolean exceedsMaxLineLen(ByteArrayBuffer dst, int maxLineLen) {
        if (maxLineLen <= 0) {
            return false;
        }
        int len = dst.length();
        if (len > 0 && dst.byteAt(len - 1) == '\n') {
            len--;
        }
        // Also a CR whose LF is not read yet
        if (len > 0 && dst.byteAt(len - 1) == '\r') {
            len--;
        }
        return len + 1 > maxLineLen;
    }

}
