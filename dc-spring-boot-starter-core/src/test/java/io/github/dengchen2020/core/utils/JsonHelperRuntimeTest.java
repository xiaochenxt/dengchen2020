package io.github.dengchen2020.core.utils;

import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 验证 Supplier 化后序列化与反序列化行为不变。 */
class JsonHelperRuntimeTest {

    record User(String name, Integer age) {}

    private final JsonHelper helper = JsonHelper.INSTANCE;

    @Test
    void supplierBasedSerializationKeepsBehavior() {
        var user = new User("小郴", 18);
        assertEquals("{\"name\":\"小郴\",\"age\":18}", helper.toJson(() -> user));
        assertEquals("{\"name\":\"小郴\",\"age\":18}", helper.toJsonIgnoreNull(() -> user));
        assertArrayEquals("{\"name\":\"小郴\",\"age\":18}".getBytes(StandardCharsets.UTF_8), helper.serialize(() -> user));
        var node = helper.valueToTree(() -> user);
        assertNotNull(node);
        assertTrue(node.toString().contains("小郴"));
    }

    @Test
    void supplierBasedConversionKeepsBehavior() {
        var user = new User("小郴", 18);
        assertEquals(user, helper.convertValue(() -> Map.of("name", "小郴", "age", 18), User.class));
        assertEquals(List.of(user),
                helper.convertValue(() -> List.of(Map.of("name", "小郴", "age", 18)), new TypeReference<List<User>>() {}));
    }

    @Test
    void deserializationKeepsBehavior() {
        var json = "{\"name\":\"小郴\",\"age\":18}";
        assertEquals(new User("小郴", 18), helper.fromJson(json, User.class));
        assertEquals(new User("小郴", 18), helper.fromJson(json, new TypeReference<User>() {}));
        assertEquals(new User("小郴", 18), helper.deserialize(json.getBytes(StandardCharsets.UTF_8), User.class));
    }
}
