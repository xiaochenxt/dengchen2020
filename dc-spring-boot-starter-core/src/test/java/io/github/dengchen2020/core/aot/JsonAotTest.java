package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.utils.JsonHelper;
import io.github.dengchen2020.core.utils.JsonUtils;
import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.asm.Type;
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
    void objectTargetsFailFast() throws Exception {
        for (var type : List.of(ObjectClassTarget.class, ObjectReference.class)) {
            var calls = scan(type);
            assertEquals(1, calls.size(), type.getSimpleName());
            var error = assertThrows(IllegalStateException.class, () -> resolve(calls), type.getSimpleName());
            assertTrue(error.getMessage().contains("java.lang.Object"), error.getMessage());
        }
    }

    @Test
    void objectInsideContainersAreIgnored() throws Exception {
        for (var type : List.of(ObjectMapReference.class, ObjectListReference.class)) {
            var calls = scan(type);
            assertEquals(1, calls.size(), type.getSimpleName());
            assertTrue(resolve(calls).isEmpty(), type.getSimpleName());
        }
    }

    @Test
    void wildcardsFollowObjectRule() {
        // ? 与 ? super 等价于 Object，顶层出现即构建期失败；? extends 按上界注册；容器内的通配符忽略
        for (var signature : List.of(
                "Ltools/jackson/core/type/TypeReference<*>;",
                "Ltools/jackson/core/type/TypeReference<-L" + Type.getInternalName(Target.class) + ";>;")) {
            var scan = scanWildcard(signature);
            assertEquals(1, scan.calls().size());
            var error = assertThrows(IllegalStateException.class,
                    () -> BindingResolver.resolve(scan.calls(), scan.loader(), JsonAotProcessor.LABEL));
            assertTrue(error.getMessage().contains("通配符"), error.getMessage());
        }
        var upper = scanWildcard("Ltools/jackson/core/type/TypeReference<+L" + Type.getInternalName(Target.class) + ";>;");
        assertEquals(Set.of(Target.class), BindingResolver.resolve(upper.calls(), upper.loader(), JsonAotProcessor.LABEL));
        var nested = scanWildcard("Ltools/jackson/core/type/TypeReference<Ljava/util/Map<Ljava/lang/String;*>;>;");
        assertTrue(BindingResolver.resolve(nested.calls(), nested.loader(), JsonAotProcessor.LABEL).isEmpty());
    }

    @Test
    void objectArrayAndUpperBoundObjectFailFast() throws Exception {
        var calls = scan(ObjectArrayReference.class);
        assertEquals(1, calls.size());
        var arrayError = assertThrows(IllegalStateException.class, () -> resolve(calls));
        assertTrue(arrayError.getMessage().contains("java.lang.Object"), arrayError.getMessage());

        var wildcard = scanWildcard("Ltools/jackson/core/type/TypeReference<+Ljava/lang/Object;>;");
        var wildcardError = assertThrows(IllegalStateException.class,
                () -> BindingResolver.resolve(wildcard.calls(), wildcard.loader(), JsonAotProcessor.LABEL));
        assertTrue(wildcardError.getMessage().contains("java.lang.Object"), wildcardError.getMessage());
    }

    @Test
    void storedReferencesAreResolved() throws Exception {
        var calls = scan(StoredReference.class);
        assertEquals(1, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void kotlinStyleCheckcastKeepsAnonymousType() {
        // Kotlin 编译 object : TypeReference<T>() {} 时会在构造后插入 checkcast TypeReference
        var loader = kotlinStyleLoader(kotlinStyleAnonymousBytes());
        var calls = scan(kotlinStyleCallBytes(), loader);
        assertEquals(1, calls.size());
        assertEquals(Set.of(Target.class), BindingResolver.resolve(calls, loader, JsonAotProcessor.LABEL));
    }

    @Test
    void branchAssignedReferenceIsInvalidated() throws Exception {
        // 分支内重新赋值的局部变量在汇合点必须失效，不能把某条路径的类型当成所有路径的结果
        var calls = scan(BranchAssignedReference.class);
        assertEquals(1, calls.size());
        var error = assertThrows(IllegalStateException.class, () -> resolve(calls));
        assertTrue(error.getMessage().contains("泛型引用无法静态确定"), error.getMessage());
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

    private static List<BindingCallScanner.CallSite> scan(byte[] bytes, ClassLoader loader) {
        var calls = new ArrayList<BindingCallScanner.CallSite>();
        BindingCallScanner.scanClass(new ClassReader(bytes), calls, JsonAotProcessor.OWNER_RULES);
        return calls;
    }

    private static ClassLoader kotlinStyleLoader(byte[] anonymous) {
        return new ClassLoader(JsonAotTest.class.getClassLoader()) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                if ("test/KotlinStyleCalls$1.class".equals(name)) {
                    return new java.io.ByteArrayInputStream(anonymous);
                }
                return super.getResourceAsStream(name);
            }
        };
    }

    private static byte[] kotlinStyleAnonymousBytes() {
        var cw = new org.springframework.asm.ClassWriter(0);
        cw.visit(org.springframework.asm.Opcodes.V17, org.springframework.asm.Opcodes.ACC_PUBLIC,
                "test/KotlinStyleCalls$1",
                "Ltools/jackson/core/type/TypeReference<Ljava/util/List<L" + Type.getInternalName(Target.class) + ";>;>;",
                "tools/jackson/core/type/TypeReference", null);
        var mv = cw.visitMethod(org.springframework.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(org.springframework.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.springframework.asm.Opcodes.INVOKESPECIAL,
                "tools/jackson/core/type/TypeReference", "<init>", "()V", false);
        mv.visitInsn(org.springframework.asm.Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] kotlinStyleCallBytes() {
        var cw = new org.springframework.asm.ClassWriter(0);
        cw.visit(org.springframework.asm.Opcodes.V17, org.springframework.asm.Opcodes.ACC_PUBLIC,
                "test/KotlinStyleCalls", null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.springframework.asm.Opcodes.ACC_PUBLIC | org.springframework.asm.Opcodes.ACC_STATIC,
                "call", "()V", null, null);
        mv.visitCode();
        mv.visitLdcInsn("{}");
        mv.visitTypeInsn(org.springframework.asm.Opcodes.NEW, "test/KotlinStyleCalls$1");
        mv.visitInsn(org.springframework.asm.Opcodes.DUP);
        mv.visitMethodInsn(org.springframework.asm.Opcodes.INVOKESPECIAL,
                "test/KotlinStyleCalls$1", "<init>", "()V", false);
        mv.visitTypeInsn(org.springframework.asm.Opcodes.CHECKCAST, "tools/jackson/core/type/TypeReference");
        mv.visitMethodInsn(org.springframework.asm.Opcodes.INVOKESTATIC,
                "io/github/dengchen2020/core/utils/JsonUtils", "fromJson",
                "(Ljava/lang/String;Ltools/jackson/core/type/TypeReference;)Ljava/lang/Object;", false);
        mv.visitInsn(org.springframework.asm.Opcodes.POP);
        mv.visitInsn(org.springframework.asm.Opcodes.RETURN);
        mv.visitMaxs(2, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private record WildcardScan(ClassLoader loader, List<BindingCallScanner.CallSite> calls) {}

    private static WildcardScan scanWildcard(String signature) {
        var anonymousName = "test/WildcardCalls$1";
        var cw = new org.springframework.asm.ClassWriter(0);
        cw.visit(org.springframework.asm.Opcodes.V17, org.springframework.asm.Opcodes.ACC_PUBLIC,
                anonymousName, signature, "tools/jackson/core/type/TypeReference", null);
        var ctor = cw.visitMethod(org.springframework.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(org.springframework.asm.Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(org.springframework.asm.Opcodes.INVOKESPECIAL,
                "tools/jackson/core/type/TypeReference", "<init>", "()V", false);
        ctor.visitInsn(org.springframework.asm.Opcodes.RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();
        cw.visitEnd();
        var anonymous = cw.toByteArray();

        var callCw = new org.springframework.asm.ClassWriter(0);
        callCw.visit(org.springframework.asm.Opcodes.V17, org.springframework.asm.Opcodes.ACC_PUBLIC,
                "test/WildcardCalls", null, "java/lang/Object", null);
        var mv = callCw.visitMethod(
                org.springframework.asm.Opcodes.ACC_PUBLIC | org.springframework.asm.Opcodes.ACC_STATIC,
                "call", "()V", null, null);
        mv.visitCode();
        mv.visitLdcInsn("{}");
        mv.visitTypeInsn(org.springframework.asm.Opcodes.NEW, anonymousName);
        mv.visitInsn(org.springframework.asm.Opcodes.DUP);
        mv.visitMethodInsn(org.springframework.asm.Opcodes.INVOKESPECIAL, anonymousName, "<init>", "()V", false);
        mv.visitMethodInsn(org.springframework.asm.Opcodes.INVOKESTATIC,
                "io/github/dengchen2020/core/utils/JsonUtils", "fromJson",
                "(Ljava/lang/String;Ltools/jackson/core/type/TypeReference;)Ljava/lang/Object;", false);
        mv.visitInsn(org.springframework.asm.Opcodes.POP);
        mv.visitInsn(org.springframework.asm.Opcodes.RETURN);
        mv.visitMaxs(2, 0);
        mv.visitEnd();
        callCw.visitEnd();

        var loader = new ClassLoader(JsonAotTest.class.getClassLoader()) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                if ((anonymousName + ".class").equals(name)) {
                    return new java.io.ByteArrayInputStream(anonymous);
                }
                return super.getResourceAsStream(name);
            }
        };
        var calls = new ArrayList<BindingCallScanner.CallSite>();
        BindingCallScanner.scanClass(new ClassReader(callCw.toByteArray()), calls, JsonAotProcessor.OWNER_RULES);
        return new WildcardScan(loader, calls);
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

    public static class ObjectClassTarget {
        public void call(String json) {
            JsonUtils.fromJson(json, Object.class);
        }
    }

    @SuppressWarnings("unused")
    public static class ObjectArrayReference {
        public void call(String json) {
            JsonUtils.fromJson(json, new TypeReference<Object[]>() {});
        }
    }

    public static class ObjectReference {
        public void call(String json) {
            JsonUtils.fromJson(json, new TypeReference<Object>() {});
        }
    }

    public static class ObjectMapReference {
        public void call(String json) {
            JsonUtils.fromJson(json, new TypeReference<Map<String, Object>>() {});
        }
    }

    public static class ObjectListReference {
        public void call(String json) {
            JsonUtils.fromJson(json, new TypeReference<List<Object>>() {});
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

    public static class BranchAssignedReference {
        public void call(boolean flag) {
            TypeReference<List<Target>> reference = new TypeReference<List<Target>>() {};
            if (flag) reference = new TypeReference<List<Target>>() {};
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
