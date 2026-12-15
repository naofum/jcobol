/*
 * Copyright 2026 Naofumi Fukue
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.naofum.jcobol.runtime.cics;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Session state used by pseudo-conversational transactions. */
public final class CicsSession {

    private static final int STATE_VERSION = 1;
    private static final int MAX_LENGTH = 64 * 1024 * 1024;

    private String nextTransactionId;
    private byte[] commarea;
    private final Map<String, List<byte[]>> queues = new LinkedHashMap<>();

    /** Creates an empty session. */
    public CicsSession() {
    }

    /**
     * Returns the transaction to run on the next request of this conversation.
     *
     * @return the next transaction identifier, or {@code null} when not set
     */
    public String nextTransactionId() {
        return nextTransactionId;
    }

    /**
     * Sets the transaction to run on the next request of this conversation.
     *
     * @param nextTransactionId the next transaction identifier, or {@code null} to clear it
     */
    public void setNextTransactionId(String nextTransactionId) {
        this.nextTransactionId = nextTransactionId;
    }

    /**
     * Returns a copy of the saved COMMAREA.
     *
     * @return a copy of the COMMAREA, or {@code null} when not set
     */
    public byte[] commarea() {
        return commarea == null ? null : commarea.clone();
    }

    /**
     * Sets the COMMAREA passed to the next transaction. The array is copied.
     *
     * @param commarea the COMMAREA bytes, or {@code null} to clear it
     */
    public void setCommarea(byte[] commarea) {
        this.commarea = commarea == null ? null : commarea.clone();
    }

    List<byte[]> queue(String name) {
        return queues.computeIfAbsent(name, key -> new ArrayList<>());
    }

    List<byte[]> existingQueue(String name) {
        return queues.get(name);
    }

    void removeQueue(String name) {
        queues.remove(name);
    }

    /**
     * Serializes this session into a portable binary form.
     *
     * @return the encoded session state
     */
    public byte[] encode() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                output.writeInt(STATE_VERSION);
                output.writeBoolean(nextTransactionId != null);
                if (nextTransactionId != null) {
                    output.writeUTF(nextTransactionId);
                }
                output.writeBoolean(commarea != null);
                if (commarea != null) {
                    output.writeInt(commarea.length);
                    output.write(commarea);
                }
                output.writeInt(queues.size());
                for (Map.Entry<String, List<byte[]>> entry
                        : queues.entrySet()) {
                    output.writeUTF(entry.getKey());
                    output.writeInt(entry.getValue().size());
                    for (byte[] item : entry.getValue()) {
                        output.writeInt(item.length);
                        output.write(item);
                    }
                }
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot encode CICS session", e);
        }
    }

    /**
     * Restores a session encoded by {@link #encode()}.
     *
     * @param data encoded session state; {@code null} or empty yields a new empty session
     * @return the decoded session
     * @throws IllegalArgumentException if the data is malformed or has an unsupported version
     */
    public static CicsSession decode(byte[] data) {
        if (data == null || data.length == 0) {
            return new CicsSession();
        }
        try (DataInputStream input = new DataInputStream(
                new ByteArrayInputStream(data))) {
            int version = input.readInt();
            if (version != STATE_VERSION) {
                throw new IllegalArgumentException(
                        "Unsupported CICS session version: " + version);
            }
            CicsSession session = new CicsSession();
            if (input.readBoolean()) {
                session.setNextTransactionId(input.readUTF());
            }
            if (input.readBoolean()) {
                byte[] commarea = new byte[readLength(input)];
                input.readFully(commarea);
                session.setCommarea(commarea);
            }
            int queueCount = readLength(input);
            for (int queueIndex = 0; queueIndex < queueCount; queueIndex++) {
                String name = input.readUTF();
                int itemCount = readLength(input);
                List<byte[]> items = session.queue(name);
                for (int itemIndex = 0; itemIndex < itemCount; itemIndex++) {
                    byte[] item = new byte[readLength(input)];
                    input.readFully(item);
                    items.add(item);
                }
            }
            return session;
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    "Cannot decode CICS session", e);
        }
    }

    private static int readLength(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "Invalid CICS session length: " + length);
        }
        return length;
    }

    /**
     * Returns whether this session holds no state.
     *
     * @return {@code true} if there is no next transaction, no non-empty COMMAREA and no queues
     */
    public boolean isEmpty() {
        return nextTransactionId == null
                && (commarea == null || commarea.length == 0)
                && queues.isEmpty();
    }
}
