package io.github.dengchen2020.core.redis;

import io.github.dengchen2020.core.scheduled.ScheduledPreventConcurrencyAop;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.StaticMethodMatcherPointcutAdvisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Method;

/**
 * 引入redis依赖后的自动配置
 * @author xiaochen
 * @since 2024/7/3
 */
@AutoConfigureAfter(DataRedisAutoConfiguration.class)
@ConditionalOnBean(RedisConnectionFactory.class)
@Configuration(proxyBeanMethods = false)
public final class RedisDependencyAutoConfiguration {

    @ConditionalOnProperty(value = "dc.redis.connection.warm-up.enabled", havingValue = "true", matchIfMissing = true)
    @Bean
    static RedisConnectionWarmUp redisConnectionWarmUp() {
        return new RedisConnectionWarmUp();
    }

    @ConditionalOnMissingBean
    @Bean
    RedisMessagePublisher redisMessagePublisher(RedisConnectionFactory redisConnectionFactory, GenericJacksonJsonRedisSerializer.GenericJacksonJsonRedisSerializerBuilder<JsonMapper.Builder> genericJacksonJsonRedisSerializerBuilder){
        var redisTemplate = new RedisTemplate<byte[], byte[]>();
        redisTemplate.setConnectionFactory(redisConnectionFactory);
        redisTemplate.setDefaultSerializer(RedisSerializer.byteArray());
        redisTemplate.afterPropertiesSet();
        return new RedisMessagePublisher(redisTemplate, genericJacksonJsonRedisSerializerBuilder.build());
    }

    @Bean
    ScheduledPreventConcurrencyAop scheduledPreventConcurrencyAop(StringRedisTemplate redisTemplate, Environment environment){
        return new ScheduledPreventConcurrencyAop(redisTemplate, environment);
    }

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static Advisor scheduledPreventConcurrencyAdvisor(ObjectProvider<ScheduledPreventConcurrencyAop> scheduledPreventConcurrencyAop) {
        var advisor = new StaticMethodMatcherPointcutAdvisor(
                (MethodInterceptor) invocation -> scheduledPreventConcurrencyAop.getObject().invoke(invocation)) {
            @Override
            public boolean matches(Method method, Class<?> targetClass) {
                return AnnotatedElementUtils.hasAnnotation(method, Scheduled.class);
            }
        };
        advisor.setOrder(ScheduledPreventConcurrencyAop.ORDER);
        return advisor;
    }

}
