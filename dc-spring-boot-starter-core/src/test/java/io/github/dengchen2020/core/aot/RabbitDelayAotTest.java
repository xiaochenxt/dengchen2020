package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.amqp.rabbitmq091.RabbitDelayTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class RabbitDelayAotTest {

    @Test
    void sendPayloadsResolveTypes() throws Exception {
        var calls = scan(ValidCalls.class);
        assertEquals(3, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void frameworkPayloadsAreIgnored() throws Exception {
        var calls = scan(JdkCalls.class);
        assertEquals(2, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void objectPayloadFailsFast() throws Exception {
        var calls = scan(ObjectCalls.class);
        assertEquals(1, calls.size());
        var error = assertThrows(IllegalStateException.class, () -> resolve(calls));
        assertTrue(error.getMessage().contains("java.lang.Object"), error.getMessage());
    }

    @Test
    void skipsWhenRabbitTemplateIsAbsent() {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("org.springframework.amqp.rabbit.core.")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(loader);
        factory.registerSingleton("application", new Application());
        assertNull(new RabbitDelayAotProcessor().processAheadOfTime(factory));
    }

    private static Set<Class<?>> resolve(List<BindingCallScanner.CallSite> calls) {
        return BindingResolver.resolve(calls, RabbitDelayAotTest.class.getClassLoader(), RabbitDelayAotProcessor.LABEL);
    }

    private static List<BindingCallScanner.CallSite> scan(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            var calls = new ArrayList<BindingCallScanner.CallSite>();
            BindingCallScanner.scanClass(new ClassReader(Objects.requireNonNull(in)), calls,
                    RabbitDelayAotProcessor.OWNER_RULES);
            return calls;
        }
    }

    public static class Target {
        public String name;
    }

    @SpringBootConfiguration
    public static class Application {}

    public static class ValidCalls {
        public void call(RabbitDelayTemplate template) {
            template.send("rk", new Target());
            template.send("rk", new Target(), Duration.ofSeconds(10));
            template.send("ex", "rk", new Target(), null);
        }
    }

    public static class JdkCalls {
        public void call(RabbitDelayTemplate template) {
            template.send("rk", "text");
            template.send("rk", 123);
        }
    }

    public static class ObjectCalls {
        public void call(RabbitDelayTemplate template, Object payload) {
            template.send("rk", payload);
        }
    }
}
