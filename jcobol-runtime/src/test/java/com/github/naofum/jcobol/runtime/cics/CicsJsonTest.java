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

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CicsJsonTest {

    @Test
    void parsesTopLevelObject() {
        Map<String, Object> json = CicsJson.parseObject("""
                {
                  "name": "Alice",
                  "amount": 1200,
                  "active": true,
                  "note": null,
                  "nested": {"a": 1}
                }
                """);

        assertThat(json.get("name")).isEqualTo("Alice");
        assertThat(json.get("amount")).isEqualTo(new BigDecimal("1200"));
        assertThat(json.get("active")).isEqualTo(Boolean.TRUE);
        assertThat(json).containsKey("note");
        assertThat(json.get("note")).isNull();
        assertThat(json.get("nested").toString()).isEqualTo("{\"a\": 1}");
    }

    @Test
    void resolvesNestedPaths() {
        Map<String, Object> json = CicsJson.parseObject("""
                {
                  "customer": {"id": "C001", "name": "Alice"},
                  "items": [{"sku": "A1"}, {"sku": "B2"}]
                }
                """);

        assertThat(CicsJson.resolve(json, "customer.id"))
                .isEqualTo("C001");
        assertThat(CicsJson.resolve(json, "items[1].sku"))
                .isEqualTo("B2");
        assertThat(CicsJson.resolve(json, "items.0.sku"))
                .isEqualTo("A1");
        assertThat(CicsJson.resolve(json, "items[2].sku")).isNull();
    }

    @Test
    void expandsNestedContainerPaths() {
        Map<String, Object> flat = new java.util.LinkedHashMap<>();
        flat.put("customer.id", "C001");
        flat.put("customer.name", "Alice");
        flat.put("items[0].sku", "A1");
        flat.put("items[1].sku", "B2");
        flat.put("tags.0", "first");
        flat.put("tags.1", "second");

        assertThat(CicsJson.writeObject(CicsJson.expandPaths(flat)))
                .isEqualTo("{\"customer\":{\"id\":\"C001\",\"name\":\"Alice\"},"
                        + "\"items\":[{\"sku\":\"A1\"},{\"sku\":\"B2\"}],"
                        + "\"tags\":[\"first\",\"second\"]}");
    }

    @Test
    void writesRawJsonValue() {
        Map<String, Object> json = new java.util.LinkedHashMap<>();
        json.put("nested", new CicsJson.RawJson("{\"a\":1}"));

        assertThat(CicsJson.writeObject(json))
                .isEqualTo("{\"nested\":{\"a\":1}}");
    }

    @Test
    void writesNestedValues() {
        Map<String, Object> json = new java.util.LinkedHashMap<>();
        json.put("nested", Map.of("a", 1));
        json.put("items", java.util.List.of("x", "y"));

        assertThat(CicsJson.writeObject(json))
                .isEqualTo("{\"nested\":{\"a\":1},\"items\":[\"x\",\"y\"]}");
    }
}
