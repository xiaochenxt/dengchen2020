package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.utils.JsonHelper;
import io.github.dengchen2020.core.utils.JsonUtils;
import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class JsonAotTest {

    @Test
    void directCallsResolveEveryReferencedType() throws Exception {
        var calls = scan(ValidCalls.class);
        assertEquals(14, calls.size());
        var types = resolve(calls);
        assertEquals(Set.of(Source.class, Target.class), types);
    }

    @Test
    void unrelatedMethodsAreNotCollected() throws Exception {
        assertTrue(scan(UnrelatedCalls.class).isEmpty());
    }

    @Test
    void primitiveClassLiteralsAreIgnored() throws Exception {
        var calls = scan(PrimitiveCalls.class);
        assertEquals(3, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void typeReferenceArraysAndWildcardsResolveElementTypes() throws Exception {
        var calls = scan(GenericCalls.class);
        assertEquals(2, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void jacksonNodeTypesAreIgnored() throws Exception {
        var calls = scan(NodeCalls.class);
        assertEquals(5, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void jdkTypesAreIgnored() throws Exception {
        var calls = scan(JdkCalls.class);
        assertEquals(4, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void erasedNonJdkCollectionSourceOnlyWarns() throws Exception {
        var calls = scan(CustomCollectionCalls.class);
        assertEquals(1, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void dynamicArgumentsFailFast() throws Exception {
        for (var type : List.of(StoredSupplier.class, ObjectSource.class, InterfaceSource.class,
                StoredClass.class, TypeVariableReference.class)) {
            var calls = scan(type);
            assertEquals(1, calls.size(), type.getSimpleName());
            var error = assertThrows(IllegalStateException.class, () -> resolve(calls), type.getSimpleName());
            assertTrue(error.getMessage().contains("JsonUtils/JsonHelper AOT 校验失败"), error.getMessage());
        }
    }

    @Test
    void storedReferencesAreResolved() throws Exception {
        var calls = scan(StoredReference.class);
        assertEquals(1, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void skipsWhenJacksonIsAbsent() {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("tools.jackson.")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(loader);
        factory.registerSingleton("application", new Application());
        assertNull(new JsonAotProcessor().processAheadOfTime(factory));
    }

    private static Set<Class<?>> resolve(List<BindingCallScanner.CallSite> calls) {
        return BindingResolver.resolve(calls, JsonAotTest.class.getClassLoader(), JsonAotProcessor.LABEL);
    }

    private static List<BindingCallScanner.CallSite> scan(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            var calls = new ArrayList<BindingCallScanner.CallSite>();
            BindingCallScanner.scanClass(new ClassReader(Objects.requireNonNull(in)), calls,
                    JsonAotProcessor.OWNER_RULES);
            return calls;
        }
    }

    public static class Source {
        public String name;
    }

    @SpringBootConfiguration
    public static class Application {}

    public static class Target {
        public String name;
    }

    public interface Named {}

    public static class ValidCalls {
        public void calls(Source source) {
            JsonUtils.toJson(() -> source);
            JsonUtils.toJsonIgnoreNull(Source::new);
            JsonUtils.serialize(() -> source);
            JsonUtils.valueToTree(() -> source);
            JsonUtils.convertValue(() -> source, Target.class);
            JsonUtils.convertValue(() -> source, new TypeReference<List<Target>>() {});
            JsonUtils.fromJson("{}", Target.class);
            JsonUtils.fromJson("{}", new TypeReference<Map<String, Target>>() {});
            JsonHelper.INSTANCE.deserialize(new byte[0], Target.class);
            JsonHelper.INSTANCE.deserialize(new byte[0], new TypeReference<Target>() {});
            JsonUtils.readStreamHandleObject(InputStream.nullInputStream(), Target.class, target -> {});
            JsonUtils.readStreamHandleObject(InputStream.nullInputStream(),
                    new TypeReference<List<Target>>() {}, targets -> {});
        }

        public void arrays(Source[] sources) {
            JsonUtils.toJson(() -> sources);
            JsonUtils.fromJson("{}", Target[].class);
        }
    }

    public static class JdkCalls {
        public void call(String text, List<Target> targets) {
            JsonUtils.toJson(() -> text);
            JsonUtils.toJson(() -> targets);
            JsonUtils.fromJson("{}", String.class);
            JsonUtils.fromJson("{}", new TypeReference<List<String>>() {});
        }
    }

    public static class CustomList extends ArrayList<Target> {}

    public static class UnrelatedCalls {
        public void call(String json) {
            JsonUtils.readTree(json);
            JsonUtils.isJsonObject(json);
            JsonUtils.toStream(JsonUtils.createArrayNode());
        }
    }

    public static class PrimitiveCalls {
        public void call(String json) {
            JsonUtils.fromJson(json, int.class);
            JsonUtils.deserialize(new byte[0], byte[].class);
            JsonUtils.fromJson(json, void.class);
        }
    }

    public static class GenericCalls {
        public void call() {
            JsonUtils.fromJson("{}", new TypeReference<Target[]>() {});
            JsonUtils.fromJson("{}", new TypeReference<List<? extends Target>>() {});
        }
    }

    public static class NodeCalls {
        public void call(String json, JsonNode node, ObjectNode object) {
            JsonUtils.toJson(() -> node);
            JsonUtils.toJson(() -> object);
            JsonUtils.fromJson(json, JsonNode.class);
            JsonUtils.fromJson(json, ObjectNode.class);
            JsonUtils.fromJson(json, new TypeReference<ArrayNode>() {});
        }
    }

    public static class CustomCollectionCalls {
        public void call(CustomList list) {
            JsonUtils.toJson(() -> list);
        }
    }

    public static class StoredSupplier {
        public void call(Supplier<Object> supplier) {
            JsonUtils.toJson(supplier);
        }
    }

    public static class ObjectSource {
        public void call(Object source) {
            JsonUtils.toJson(() -> source);
        }
    }

    public static class InterfaceSource {
        public void call(Named named) {
            JsonUtils.toJson(() -> named);
        }
    }

    public static class StoredClass {
        public void call(Class<Target> type) {
            JsonUtils.fromJson("{}", type);
        }
    }

    public static class StoredReference {
        public void call() {
            var reference = new TypeReference<List<Target>>() {};
            JsonUtils.fromJson("{}", reference);
        }
    }

    public static class TypeVariableReference {
        public void call() {
            generic();
        }

        private <T> void generic() {
            JsonUtils.fromJson("{}", new TypeReference<List<T>>() {});
        }
    }
}
