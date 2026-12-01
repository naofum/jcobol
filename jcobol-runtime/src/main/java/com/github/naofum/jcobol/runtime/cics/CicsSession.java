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
package com.github.naofum.jcobol.runtime.cics;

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

    public String nextTransactionId() {
        return nextTransactionId;
    }

    public void setNextTransactionId(String nextTransactionId) {
        this.nextTransactionId = nextTransactionId;
    }

    public byte[] commarea() {
        return commarea == null ? null : commarea.clone();
    }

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

    /** Serializes this session into a portable binary form. */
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

    /** Restores a session encoded by {@link #encode()}. */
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

    public boolean isEmpty() {
        return nextTransactionId == null
                && (commarea == null || commarea.length == 0)
                && queues.isEmpty();
    }
}
