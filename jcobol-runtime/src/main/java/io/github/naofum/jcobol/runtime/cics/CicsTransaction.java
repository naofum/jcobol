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

import io.github.naofum.jcobol.encoding.CharacterConversionException;
import io.github.naofum.jcobol.runtime.CobolField;
import io.github.naofum.jcobol.runtime.CobolProgram;
import io.github.naofum.jcobol.runtime.Internal;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Request-scoped CICS state shared by generated code and the adapter. */
/**
 * Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CicsTransaction {

    public enum TransferMode {
        LINK,
        XCTL
    }

    private static final int MAX_TRANSFER_DEPTH = 32;

    public record ContainerValue(Object value, boolean numeric) {
    }

    private final CicsRequest request;
    private final CicsResponse response = new CicsResponse();
    private final String transactionId;
    private final String taskId;
    private final String userId;
    private final CicsSession session;
    private final Map<String, Object> requestContainers;
    private final Map<String, ContainerValue> responseContainers =
            new LinkedHashMap<>();
    private final Map<Integer, CicsRuntime.Handler> handlers =
            new LinkedHashMap<>();
    private final Map<String, Supplier<CobolProgram>> programs =
            new LinkedHashMap<>();
    private final Deque<TransferMode> transfers = new ArrayDeque<>();
    private final Map<String, Integer> queueCursors = new LinkedHashMap<>();
    private final Map<String, List<byte[]>> localQueues = new LinkedHashMap<>();
    private byte[] commarea;
    private String abendHandler;
    private String abendCode;
    private boolean rawBodySent;
    private boolean abended;

    public CicsTransaction(
            CicsRequest request,
            CicsSession session,
            String transactionId,
            String taskId,
            String userId,
            Map<String, Object> requestContainers) {
        this(request, session, transactionId, taskId, userId,
                requestContainers, Map.of());
    }

    public CicsTransaction(
            CicsRequest request,
            CicsSession session,
            String transactionId,
            String taskId,
            String userId,
            Map<String, Object> requestContainers,
            Map<String, Supplier<CobolProgram>> programs) {
        this.request = request;
        this.session = session;
        this.transactionId = transactionId;
        this.taskId = taskId;
        this.userId = userId == null ? "" : userId;
        this.requestContainers = requestContainers == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(requestContainers);
        if (programs != null) {
            programs.forEach((name, factory) ->
                    this.programs.put(name.toUpperCase(Locale.ROOT), factory));
        }
        if (session != null && session.commarea() != null) {
            setCommarea(session.commarea());
        }
    }

    public CicsRequest request() {
        return request;
    }

    public CicsResponse response() {
        return response;
    }

    public String transactionId() {
        return transactionId;
    }

    public String taskId() {
        return taskId;
    }

    public String userId() {
        return userId;
    }

    public CicsSession session() {
        return session;
    }

    public byte[] commarea() {
        return commarea == null ? null : commarea.clone();
    }

    public void setCommarea(byte[] commarea) {
        this.commarea = commarea == null ? null : commarea.clone();
        if (this.commarea == null) {
            requestContainers.remove("COMMAREA");
        } else {
            requestContainers.put(
                    "COMMAREA",
                    new String(this.commarea, StandardCharsets.UTF_8));
        }
    }

    public void bindEib(CobolProgram program) {
        setEib(program, "EIBTRNID", transactionId);
        setEib(program, "EIBUSER", userId);
        setEib(program, "EIBTASKN", Long.parseLong(taskId));
        setEib(program, "EIBRESP", 0);
        setEib(program, "EIBRESP2", 0);
        setEib(program, "EIBCALEN",
                commarea == null ? 0 : commarea.length);
    }

    public Supplier<CobolProgram> program(String name) {
        return name == null
                ? null : programs.get(name.toUpperCase(Locale.ROOT));
    }

    public void setAbendHandler(String programName) {
        abendHandler = programName == null || programName.isBlank()
                ? null : programName.toUpperCase(Locale.ROOT);
    }

    public String abendHandler() {
        return abendHandler;
    }

    public String takeAbendHandler() {
        String handler = abendHandler;
        abendHandler = null;
        return handler;
    }

    public void restoreAbendHandler(String handler) {
        abendHandler = handler;
    }

    public void clearAbendHandler() {
        abendHandler = null;
    }

    public void setAbendCode(String code) {
        abendCode = code;
    }

    public String abendCode() {
        return abendCode;
    }

    public void enterTransfer(TransferMode mode) {
        if (transfers.size() >= MAX_TRANSFER_DEPTH) {
            throw new CicsAbendException(
                    "INVREQ", CicsCondition.INVREQ.resp(), 0,
                    "CICS LINK/XCTL nesting is too deep");
        }
        transfers.push(mode);
    }

    public void leaveTransfer() {
        if (!transfers.isEmpty()) {
            transfers.pop();
        }
    }

    public TransferMode transferMode() {
        return transfers.peek();
    }

    public void markRawBodySent() {
        rawBodySent = true;
    }

    public boolean abended() {
        return abended;
    }

    public CicsResult getContainer(String name, CobolField target) {
        Object value = findRequestContainer(name);
        if (value == null && CicsJson.isPath(name)) {
            value = CicsJson.resolve(requestContainers, name);
        }
        if (value == null) {
            return CicsResult.of(CicsCondition.NOTFND);
        }
        if (target.picture().isNumeric()) {
            try {
                target.setDecimal(value instanceof BigDecimal decimal
                        ? decimal : new BigDecimal(value.toString()));
                return CicsResult.ok();
            } catch (NumberFormatException e) {
                return CicsResult.of(CicsCondition.INVREQ);
            }
        }
        try {
            if (value instanceof Map<?, ?> || value instanceof List<?>) {
                target.setString(CicsJson.toJson(value));
            } else {
                target.setString(value.toString());
            }
        } catch (CharacterConversionException e) {
            return CicsResult.of(CicsCondition.CODEPAGEERR);
        }
        return CicsResult.ok();
    }

    public CicsResult putContainer(String name, CobolField source) {
        if ("COMMAREA".equalsIgnoreCase(name)) {
            setCommarea(source.getBytes());
            return CicsResult.ok();
        }
        if (source.picture().isNumeric()) {
            responseContainers.put(name,
                    new ContainerValue(source.getDecimal(), true));
        } else {
            responseContainers.put(name,
                    new ContainerValue(
                            source.getString().stripTrailing(), false));
        }
        return CicsResult.ok();
    }

    public CicsResult deleteContainer(String name) {
        if ("COMMAREA".equalsIgnoreCase(name)) {
            setCommarea(null);
            return CicsResult.ok();
        }
        responseContainers.remove(name);
        return CicsResult.ok();
    }

    public CicsResult writeQueue(
            String name,
            CobolField source,
            Integer item,
            boolean rewrite,
            CobolField numItems) {
        if (name == null || name.isBlank() || source == null) {
            return CicsResult.of(CicsCondition.INVREQ);
        }
        if (rewrite && item == null) {
            return CicsResult.of(CicsCondition.INVREQ);
        }
        String key = name.toUpperCase(Locale.ROOT);
        List<byte[]> existing = existingQueue(key);
        if (rewrite && existing == null) {
            return CicsResult.of(CicsCondition.QIDERR);
        }
        if (existing == null && item != null && item > 1) {
            return CicsResult.of(CicsCondition.ITEMERR);
        }
        List<byte[]> queue = existing != null ? existing : queue(key);
        byte[] data = source.getBytes();
        if (item == null) {
            queue.add(data);
        } else {
            if (item < 1) {
                return CicsResult.of(CicsCondition.ITEMERR);
            }
            int index = item - 1;
            if (rewrite) {
                if (index >= queue.size()) {
                    return CicsResult.of(CicsCondition.ITEMERR);
                }
                queue.set(index, data);
            } else {
                if (index > queue.size()) {
                    return CicsResult.of(CicsCondition.ITEMERR);
                }
                queue.add(index, data);
            }
        }
        setNumItems(numItems, queue.size());
        return CicsResult.ok();
    }

    public CicsResult readQueue(
            String name,
            CobolField target,
            Integer item,
            boolean next,
            CobolField numItems) {
        if (name == null || name.isBlank() || target == null) {
            return CicsResult.of(CicsCondition.INVREQ);
        }
        String key = name.toUpperCase(Locale.ROOT);
        List<byte[]> queue = existingQueue(key);
        if (queue == null) {
            return CicsResult.of(CicsCondition.QIDERR);
        }
        int size = queue.size();
        setNumItems(numItems, size);
        int index;
        if (item != null) {
            if (item < 1 || item > size) {
                return CicsResult.of(CicsCondition.ITEMERR);
            }
            index = item - 1;
        } else if (next) {
            int cursor = queueCursors.getOrDefault(key, 0);
            if (cursor >= size) {
                return CicsResult.of(CicsCondition.ITEMERR);
            }
            index = cursor;
            queueCursors.put(key, cursor + 1);
        } else {
            if (size == 0) {
                return CicsResult.of(CicsCondition.ITEMERR);
            }
            index = 0;
        }
        byte[] data = queue.get(index);
        target.setBytes(data);
        return data.length > target.length()
                ? CicsResult.of(CicsCondition.LENGTHERR)
                : CicsResult.ok();
    }

    public CicsResult deleteQueue(String name) {
        if (name == null || name.isBlank()) {
            return CicsResult.of(CicsCondition.INVREQ);
        }
        String key = name.toUpperCase(Locale.ROOT);
        if (existingQueue(key) == null) {
            return CicsResult.of(CicsCondition.QIDERR);
        }
        removeQueue(key);
        queueCursors.remove(key);
        return CicsResult.ok();
    }

    public void addHandler(int resp, CicsRuntime.Handler handler) {
        handlers.put(resp, handler);
    }

    public CicsRuntime.Handler handler(int resp) {
        return handlers.get(resp);
    }

    public void clearHandlers() {
        handlers.clear();
    }

    public Map<Integer, CicsRuntime.Handler> snapshotHandlers() {
        return Map.copyOf(handlers);
    }

    public void restoreHandlers(
            Map<Integer, CicsRuntime.Handler> snapshot) {
        handlers.clear();
        if (snapshot != null) {
            handlers.putAll(snapshot);
        }
    }

    public void abend(CicsAbendException exception) {
        abended = true;
        response.setStatus(500);
        response.setHeader("Content-Type", "application/json; charset=UTF-8");
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("error", exception.code());
        error.put("resp", exception.resp());
        error.put("resp2", exception.resp2());
        error.put("message", exception.getMessage());
        response.setBody(CicsJson.writeObject(error));
    }

    public void finish() {
        if (abended) {
            return;
        }
        if (!rawBodySent && !responseContainers.isEmpty()) {
            Map<String, Object> flat = new LinkedHashMap<>();
            for (Map.Entry<String, ContainerValue> entry
                    : responseContainers.entrySet()) {
                flat.put(entry.getKey(), entry.getValue().value());
            }
            Map<String, Object> json = CicsJson.expandPaths(flat);
            response.setHeader("Content-Type", "application/json; charset=UTF-8");
            response.setBody(CicsJson.writeObject(json));
        } else if (rawBodySent
                && response.header("Content-Type") == null) {
            response.setHeader("Content-Type", "application/json; charset=UTF-8");
        }
    }

    public void returnTransaction(String nextTransactionId) {
        if (session != null) {
            session.setCommarea(commarea);
            if (nextTransactionId != null) {
                session.setNextTransactionId(nextTransactionId);
                response.setHeader("X-CICS-Transid",
                        nextTransactionId.toUpperCase(Locale.ROOT));
            }
        }
    }

    private Object findRequestContainer(String name) {
        if (name == null) {
            return null;
        }
        if (requestContainers.containsKey(name)) {
            return requestContainers.get(name);
        }
        for (Map.Entry<String, Object> entry : requestContainers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private List<byte[]> existingQueue(String key) {
        return session == null
                ? localQueues.get(key) : session.existingQueue(key);
    }

    private List<byte[]> queue(String key) {
        return session == null
                ? localQueues.computeIfAbsent(key, ignored -> new ArrayList<>())
                : session.queue(key);
    }

    private void removeQueue(String key) {
        if (session == null) {
            localQueues.remove(key);
        } else {
            session.removeQueue(key);
        }
    }

    private static void setNumItems(CobolField field, int count) {
        if (field != null) {
            field.setDecimal(BigDecimal.valueOf(count));
        }
    }

    private static void setEib(
            CobolProgram program, String name, Object value) {
        try {
            program.set(name, value);
        } catch (RuntimeException ignored) {
            // The program does not declare this optional EIB field.
        }
    }
}
