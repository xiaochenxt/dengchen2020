package io.github.dengchen2020.core.redis;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * redis连接预热，在连接工厂初始化完成后立即异步建立连接，避免首次使用时建连耗时阻塞启动
 * <p>预热失败不影响启动，由首次实际使用时抛出异常</p>
 *
 * @author xiaochen
 * @since 2026/12/5
 */
public final class RedisConnectionWarmUp implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(RedisConnectionWarmUp.class);

    @Override
    public @NonNull Object postProcessAfterInitialization(@NonNull Object bean, @NonNull String beanName) throws BeansException {
        if (bean instanceof RedisConnectionFactory connectionFactory) {
            Thread.ofVirtual().name("redis-connection-warm-up").start(() -> warmUp(connectionFactory));
        }
        return bean;
    }

    private static void warmUp(RedisConnectionFactory connectionFactory) {
        try (var connection = connectionFactory.getConnection()) {
            if (log.isDebugEnabled()) log.debug("redis连接开始预热");
            connection.ping();
            if (log.isDebugEnabled()) log.debug("redis连接预热完成");
        } catch (Exception e) {
            if (log.isWarnEnabled()) log.warn("redis连接预热失败：{}", e.getMessage());
        }
    }
}
