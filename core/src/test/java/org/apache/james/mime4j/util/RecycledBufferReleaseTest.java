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

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.io.IOUtils;
import org.apache.james.mime4j.codec.Base64InputStream;
import org.apache.james.mime4j.codec.QuotedPrintableInputStream;
import org.junit.Assert;
import org.junit.Test;

/**
 * A released recycled buffer is never reached again through its former owner.
 */
public class RecycledBufferReleaseTest {

    @Test
    public void retainAfterTheLastReleaseShouldBeRefused() {
        ByteArrayOutputStreamRecycler recycler = new ByteArrayOutputStreamRecycler();
        ByteArrayOutputStreamRecycler.Wrapper wrapper = recycler.allocOutputStream();
        wrapper.release();
        try {
            wrapper.retain();
            Assert.fail("Expected IllegalStateException");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    @Test
    public void getValueAfterTheLastReleaseShouldBeRefused() {
        ByteArrayOutputStreamRecycler recycler = new ByteArrayOutputStreamRecycler();
        ByteArrayOutputStreamRecycler.Wrapper wrapper = recycler.allocOutputStream();
        wrapper.retain();
        wrapper.release();
        Assert.assertNotNull(wrapper.getValue());
        wrapper.release();
        try {
            wrapper.getValue();
            Assert.fail("Expected IllegalStateException");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    @Test
    public void releasingTwiceShouldRecycleTheBufferOnce() {
        ByteArrayOutputStreamRecycler recycler = new ByteArrayOutputStreamRecycler();
        ByteArrayOutputStreamRecycler.Wrapper wrapper = recycler.allocOutputStream();
        wrapper.release();
        wrapper.release();
        Assert.assertTrue(recycler.buffers.size() <= 1);
    }

    @Test
    public void aReleasedByteArrayBufferShouldNotWriteIntoTheRecycledArray() {
        BufferRecycler recycler = new BufferRecycler();
        RecycledByteArrayBuffer buffer = new RecycledByteArrayBuffer(recycler, 16);
        byte[] recycled = buffer.buffer();
        buffer.release();
        buffer.append(new byte[] {'a', 'b'}, 0, 2);

        Assert.assertNotSame(recycled, buffer.buffer());
        Assert.assertEquals("ab", buffer.toString());
        Assert.assertEquals(0, recycled[0]);
    }

    @Test
    public void aBufferUsedOnAnotherThreadShouldNotTouchTheRecycler() throws Exception {
        BufferRecycler recycler = new BufferRecycler();
        byte[] pooled = new byte[100000];
        recycler.releaseByteBuffer(0, pooled);
        RecycledByteArrayBuffer buffer = new RecycledByteArrayBuffer(recycler, new byte[] {'a'}, true);
        runOnAnotherThread(() -> {
            buffer.append(new byte[50000], 0, 50000);
            Assert.assertEquals('a', buffer.byteAt(0));
            Assert.assertEquals(50001, buffer.length());
            buffer.release();
        });
        Assert.assertEquals(0, buffer.capacity());
        Assert.assertEquals(1, recycler._byteBuffers[0].size());
        Assert.assertSame(pooled, recycler._byteBuffers[0].get(0));
    }

    @Test
    public void decodersClosedOnAnotherThreadShouldNotTouchTheRecyclerOfTheirCreator() throws Exception {
        byte[] encoded = new byte[20000];
        Arrays.fill(encoded, (byte) ' ');
        encoded[encoded.length - 1] = 'x';
        InputStream quotedPrintable = new QuotedPrintableInputStream(new ByteArrayInputStream(encoded));
        InputStream base64 = new Base64InputStream(new ByteArrayInputStream("YWJj".getBytes(StandardCharsets.US_ASCII)));
        int qpBuffers = QuotedPrintableInputStream.getBufferRecycler()._byteBuffers[0].size();
        int base64Buffers = Base64InputStream.getBufferRecycler()._byteBuffers[0].size();
        runOnAnotherThread(() -> {
            Assert.assertEquals(encoded.length, IOUtils.toByteArray(quotedPrintable).length);
            Assert.assertEquals("abc", IOUtils.toString(base64, StandardCharsets.US_ASCII));
            quotedPrintable.close();
            base64.close();
        });
        Assert.assertEquals(qpBuffers, QuotedPrintableInputStream.getBufferRecycler()._byteBuffers[0].size());
        Assert.assertEquals(base64Buffers, Base64InputStream.getBufferRecycler()._byteBuffers[0].size());
    }

    private interface Task {
        void run() throws Exception;
    }

    private static void runOnAnotherThread(Task task) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                task.run();
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        thread.start();
        thread.join();
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
    }
}
