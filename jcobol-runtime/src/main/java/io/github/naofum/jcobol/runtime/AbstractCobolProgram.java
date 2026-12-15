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
package io.github.naofum.jcobol.runtime;

/**
 * Base class for generated programs. It exposes the working-storage record through the Java API.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public abstract class AbstractCobolProgram implements CobolProgram {

    protected final CobolRecord record;
    private final int recordSize;

    protected AbstractCobolProgram(int recordSize) {
        if (recordSize < 0) {
            throw new IllegalArgumentException("recordSize must be >= 0");
        }
        this.recordSize = recordSize;
        this.record = new CobolRecord(recordSize);
    }

    @Override
    public void set(String fieldName, Object value) {
        record.field(fieldName).setObject(value);
    }

    @Override
    public Object get(String fieldName) {
        return record.field(fieldName).getObject();
    }

    @Override
    public byte[] getBytes(String fieldName) {
        return record.field(fieldName).getBytes();
    }

    @Override
    public void setBytes(String fieldName, byte[] value) {
        record.field(fieldName).setBytes(value);
    }

    @Override
    public <T> T call(String entryPoint, Object... args) {
        throw new UnsupportedOperationException("CALL is not implemented in the PoC: " + entryPoint);
    }

    public int recordSize() {
        return recordSize;
    }

    public CobolRecord record() {
        return record;
    }
}
