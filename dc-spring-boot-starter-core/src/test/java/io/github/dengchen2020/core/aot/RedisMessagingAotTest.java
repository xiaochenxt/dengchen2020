package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.redis.RedisMessagePublisher;
import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.messaging.RedisMessageSendingOperations;
import org.springframework.data.redis.messaging.RedisMessageSendingTemplate;
import org.springframework.messaging.core.AbstractMessageSendingTemplate;
import org.springframework.messaging.core.DestinationResolvingMessageSendingOperations;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class RedisMessagingAotTest {

    @Test
    void convertAndSendResolvesPayloadTypes() throws Exception {
        var calls = scan(ValidCalls.class);
        assertEquals(6, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void genericDestinationCallsResolvePayloadTypes() throws Exception {
        var calls = scan(GenericCalls.class);
        assertEquals(4, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void publisherPayloadsResolveTypes() throws Exception {
        var calls = scan(PublisherCalls.class);
        assertEquals(1, calls.size());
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
    void skipsWhenRedisMessagingIsAbsent() {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("org.springframework.data.redis.messaging.")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(loader);
        factory.registerSingleton("application", new Application());
        assertNull(new RedisMessagingAotProcessor().processAheadOfTime(factory));
    }

    private static Set<Class<?>> resolve(List<BindingCallScanner.CallSite> calls) {
        return BindingResolver.resolve(calls, RedisMessagingAotTest.class.getClassLoader(),
                RedisMessagingAotProcessor.LABEL);
    }

    private static List<BindingCallScanner.CallSite> scan(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            var calls = new ArrayList<BindingCallScanner.CallSite>();
            BindingCallScanner.scanClass(new ClassReader(Objects.requireNonNull(in)), calls,
                    RedisMessagingAotProcessor.OWNER_RULES);
            return calls;
        }
    }

    public static class Target {
        public String name;
    }

    @SpringBootConfiguration
    public static class Application {}

    public static class ValidCalls {
        public void call(RedisMessageSendingOperations operations, RedisMessageSendingTemplate template,
                         DestinationResolvingMessageSendingOperations<ChannelTopic> parent, String channel) {
            operations.convertAndSend(channel, new Target());
            operations.convertAndSend(channel, new Target(), Map.of("k", "v"));
            operations.convertAndSend(channel, new Target(), message -> message);
            operations.convertAndSend(channel, new Target(), Map.of("k", "v"), message -> message);
            template.convertAndSend(channel, new Target());
            parent.convertAndSend(channel, new Target());
        }
    }

    public static class GenericCalls {
        public void call(RedisMessageSendingTemplate template, AbstractMessageSendingTemplate<ChannelTopic> parent,
                         ChannelTopic topic) {
            template.convertAndSend(new Target());
            template.convertAndSend(topic, new Target());
            template.convertAndSend(topic, new Target(), Map.of("k", "v"));
            parent.convertAndSend(topic, new Target());
        }
    }

    public static class JdkCalls {
        public void call(RedisMessageSendingOperations operations, String channel) {
            operations.convertAndSend(channel, "text");
            operations.convertAndSend(channel, 123);
        }
    }

    public static class PublisherCalls {
        public void call(RedisMessagePublisher publisher, String channel) {
            publisher.publish(channel, new Target());
            publisher.publish(channel, "text");
        }
    }

    public static class ObjectCalls {
        public void call(RedisMessageSendingOperations operations, String channel, Object payload) {
            operations.convertAndSend(channel, payload);
        }
    }
}
