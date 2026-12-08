package io.github.dengchen2020.core.utils;

import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;

import static org.junit.jupiter.api.Assertions.*;

/** 验证 Supplier 化后 XML 序列化与反序列化行为不变。 */
class XmlHelperRuntimeTest {

    record User(String name, Integer age) {}

    private final XmlHelper helper = XmlHelper.INSTANCE;

    @Test
    void supplierBasedSerializationKeepsBehavior() {
        var user = new User("小郴", 18);
        var xml = helper.toXml(() -> user);
        assertTrue(xml.contains("小郴"), xml);
        assertEquals(xml, helper.toXmlIgnoreNull(() -> user));
    }

    @Test
    void deserializationKeepsBehavior() {
        var xml = helper.toXml(() -> new User("小郴", 18));
        assertEquals(new User("小郴", 18), helper.fromXml(xml, User.class));
        assertEquals(new User("小郴", 18), helper.fromXml(xml, new TypeReference<User>() {}));
    }
}
