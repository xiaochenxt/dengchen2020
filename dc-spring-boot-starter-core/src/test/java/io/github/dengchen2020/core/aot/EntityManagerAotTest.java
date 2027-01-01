package io.github.dengchen2020.core.aot;

import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassWriter;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例由 ASM 构造，jakarta.persistence 不在本模块编译 classpath。 */
public class EntityManagerAotTest {

    private static final String ENTITY_MANAGER = "jakarta/persistence/EntityManager";

    @Test
    void findAndQueriesResolveEntityTypes() {
        var calls = scan(callBytes(false));
        assertEquals(2, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void objectEntityFailsFast() {
        var calls = scan(callBytes(true));
        assertEquals(1, calls.size());
        var error = assertThrows(IllegalStateException.class, () -> resolve(calls));
        assertTrue(error.getMessage().contains("java.lang.Object"), error.getMessage());
    }

    @Test
    void skipsWhenEntityManagerIsAbsent() {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("jakarta.persistence.")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(loader);
        factory.registerSingleton("application", new Application());
        assertNull(new EntityManagerAotProcessor().processAheadOfTime(factory));
    }

    private static Set<Class<?>> resolve(List<BindingCallScanner.CallSite> calls) {
        return BindingResolver.resolve(calls, EntityManagerAotTest.class.getClassLoader(),
                EntityManagerAotProcessor.LABEL, BindingResolver::isFrameworkClass);
    }

    private static List<BindingCallScanner.CallSite> scan(byte[] bytes) {
        var calls = new ArrayList<BindingCallScanner.CallSite>();
        BindingCallScanner.scanClass(new ClassReader(bytes), calls, EntityManagerAotProcessor.OWNER_RULES);
        return calls;
    }

    private static byte[] callBytes(boolean objectEntity) {
        var cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/EntityManagerCalls", null, "java/lang/Object", null);
        var mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call",
                "(L" + ENTITY_MANAGER + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitLdcInsn(Type.getObjectType(Type.getInternalName(objectEntity ? Object.class : Target.class)));
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, ENTITY_MANAGER, "find",
                "(Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;", true);
        mv.visitInsn(Opcodes.POP);
        if (!objectEntity) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitLdcInsn("select t from Target t");
            mv.visitLdcInsn(Type.getObjectType(Type.getInternalName(Target.class)));
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, ENTITY_MANAGER, "createQuery",
                    "(Ljava/lang/String;Ljava/lang/Class;)Ljakarta/persistence/TypedQuery;", true);
            mv.visitInsn(Opcodes.POP);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(3, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    public static class Target {
        public String name;
    }

    @SpringBootConfiguration
    public static class Application {}
}
