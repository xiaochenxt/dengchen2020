package io.github.dengchen2020.core.aot;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.data.redis.core.RedisOperations;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class RedisBoundApiAotTest {

    @Test
    void boundApiUsageFailsFast() {
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(getClass().getClassLoader());
        factory.registerSingleton("application", new Application());
        var error = assertThrows(IllegalStateException.class,
                () -> new RedisBoundApiAotProcessor().processAheadOfTime(factory));
        assertTrue(error.getMessage().contains("BoundValueOperations"), error.getMessage());
    }

    @SpringBootConfiguration
    public static class Application {}

    public static class BoundCalls {
        public void call(RedisOperations<String, String> operations) {
            operations.boundValueOps("key").set("value");
        }
    }
}
