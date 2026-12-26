package io.github.dengchen2020.core.aot;

import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class JdbcClientAotTest {

    @Test
    void queryResultsResolveTypes() throws Exception {
        var calls = scan(ValidCalls.class);
        assertEquals(2, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void frameworkResultsAreIgnored() throws Exception {
        var calls = scan(FrameworkCalls.class);
        assertEquals(2, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void objectResultsFailFast() throws Exception {
        var calls = scan(ObjectCalls.class);
        assertEquals(1, calls.size());
        var error = assertThrows(IllegalStateException.class, () -> resolve(calls));
        assertTrue(error.getMessage().contains("java.lang.Object"), error.getMessage());
    }

    @Test
    void skipsWhenJdbcClientIsAbsent() {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("org.springframework.jdbc.core.simple.")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(loader);
        factory.registerSingleton("application", new Application());
        assertNull(new JdbcClientAotProcessor().processAheadOfTime(factory));
    }

    private static Set<Class<?>> resolve(List<BindingCallScanner.CallSite> calls) {
        return BindingResolver.resolve(calls, JdbcClientAotTest.class.getClassLoader(),
                JdbcClientAotProcessor.LABEL, BindingResolver::isFrameworkClass);
    }

    private static List<BindingCallScanner.CallSite> scan(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            var calls = new ArrayList<BindingCallScanner.CallSite>();
            BindingCallScanner.scanClass(new ClassReader(Objects.requireNonNull(in)), calls,
                    JdbcClientAotProcessor.OWNER_RULES);
            return calls;
        }
    }

    public static class Target {
        public String name;
    }

    @SpringBootConfiguration
    public static class Application {}

    public static class ValidCalls {
        public void call(JdbcClient client, String name) {
            client.sql("select * from t where name = :name").param(name).query(Target.class).list();
            client.sql("select * from t").query(Target.class).single();
        }
    }

    public static class FrameworkCalls {
        public void call(JdbcClient client) {
            client.sql("select name from t").query(String.class).list();
            client.sql("select count(*) from t").query(Integer.class).single();
        }
    }

    public static class ObjectCalls {
        public void call(JdbcClient client) {
            client.sql("select * from t").query(Object.class).list();
        }
    }
}
