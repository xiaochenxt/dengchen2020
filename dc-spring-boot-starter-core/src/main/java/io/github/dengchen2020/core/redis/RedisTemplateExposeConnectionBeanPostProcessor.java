package io.github.dengchen2020.core.redis;

import org.jspecify.annotations.NonNull;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.data.redis.core.RedisTemplate;

/**
 * 将 {@link RedisTemplate} 的连接暴露模式设为 true。
 * <p>关闭每次执行时创建的 close-suppressing 连接代理，使构建期移除
 * {@code RedisRuntimeHints} 为连接与命令接口注册的反射提示后仍可正常执行命令。</p>
 *
 * @author xiaochen
 * @since 2026/12/22
 */
final class RedisTemplateExposeConnectionBeanPostProcessor implements BeanPostProcessor {

    @Override
    public @NonNull Object postProcessBeforeInitialization(@NonNull Object bean, @NonNull String beanName) throws BeansException {
        if (bean instanceof RedisTemplate<?, ?> redisTemplate) {
            redisTemplate.setExposeConnection(true);
        }
        return bean;
    }
}
