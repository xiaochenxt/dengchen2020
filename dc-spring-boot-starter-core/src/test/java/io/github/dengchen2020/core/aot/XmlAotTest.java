package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.utils.JsonUtils;
import io.github.dengchen2020.core.utils.XmlHelper;
import io.github.dengchen2020.core.utils.XmlUtils;
import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class XmlAotTest {

    @Test
    void directCallsResolveEveryReferencedType() throws Exception {
        var calls = scan(ValidCalls.class);
        assertEquals(5, calls.size());
        assertEquals(Set.of(Source.class, Target.class), resolve(calls));
    }

    @Test
    void unrelatedMethodsAreNotCollected() throws Exception {
        assertTrue(scan(UnrelatedCalls.class).isEmpty());
    }

    @Test
    void jdkTypesAreIgnored() throws Exception {
        var calls = scan(JdkCalls.class);
        assertEquals(2, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void jsonCallsAreNotCollected() throws Exception {
        var calls = scan(MixedCalls.class);
        assertEquals(1, calls.size());
        assertEquals(Set.of(Source.class), resolve(calls));
    }

    @Test
    void jacksonNodeTypesAreIgnored() throws Exception {
        var calls = scan(NodeCalls.class);
        assertEquals(2, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void dynamicArgumentsFailFast() throws Exception {
        for (var type : List.of(StoredSupplier.class, ObjectSource.class, StoredClass.class)) {
            var calls = scan(type);
            assertEquals(1, calls.size(), type.getSimpleName());
            var error = assertThrows(IllegalStateException.class, () -> resolve(calls), type.getSimpleName());
            assertTrue(error.getMessage().contains("XmlUtils/XmlHelper AOT 校验失败"), error.getMessage());
        }
    }

    @Test
    void storedReferencesAreResolved() throws Exception {
        var calls = scan(StoredReference.class);
        assertEquals(1, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void skipsWhenXmlMapperIsAbsent() {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("tools.jackson.dataformat.")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(loader);
        factory.registerSingleton("application", new Application());
        assertNull(new XmlAotProcessor().processAheadOfTime(factory));
    }

    private static Set<Class<?>> resolve(List<BindingCallScanner.CallSite> calls) {
        return BindingResolver.resolve(calls, XmlAotTest.class.getClassLoader(), XmlAotProcessor.LABEL);
    }

    private static List<BindingCallScanner.CallSite> scan(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            var calls = new ArrayList<BindingCallScanner.CallSite>();
            BindingCallScanner.scanClass(new ClassReader(Objects.requireNonNull(in)), calls,
                    XmlAotProcessor.OWNER_RULES);
            return calls;
        }
    }

    public static class Source {
        public String name;
    }

    public static class Target {
        public String name;
    }

    @SpringBootConfiguration
    public static class Application {}

    public static class ValidCalls {
        public void calls(Source source) {
            XmlUtils.toXml(() -> source);
            XmlUtils.toXmlIgnoreNull(Source::new);
            XmlUtils.fromXml("<a/>", Target.class);
            XmlHelper.INSTANCE.fromXml("<a/>", new TypeReference<List<Target>>() {});
            XmlHelper.INSTANCE.toXml(() -> source);
        }
    }

    public static class JdkCalls {
        public void call(String text) {
            XmlUtils.toXml(() -> text);
            XmlUtils.fromXml("<a/>", String.class);
        }
    }

    public static class MixedCalls {
        public void call(Source source) {
            JsonUtils.toJson(() -> source);
            XmlUtils.toXml(() -> source);
        }
    }

    public static class NodeCalls {
        public void call(String xml, JsonNode node) {
            XmlUtils.toXml(() -> node);
            XmlUtils.fromXml(xml, JsonNode.class);
        }
    }

    public static class UnrelatedCalls {
        public void call(String xml) {
            XmlUtils.readTree(xml);
            XmlUtils.toStream(XmlUtils.createArrayNode());
        }
    }

    public static class StoredSupplier {
        public void call(Supplier<Object> supplier) {
            XmlUtils.toXml(supplier);
        }
    }

    public static class ObjectSource {
        public void call(Object source) {
            XmlUtils.toXml(() -> source);
        }
    }

    public static class StoredClass {
        public void call(Class<Target> type) {
            XmlUtils.fromXml("<a/>", type);
        }
    }

    public static class StoredReference {
        public void call() {
            var reference = new TypeReference<List<Target>>() {};
            XmlUtils.fromXml("<a/>", reference);
        }
    }
}
