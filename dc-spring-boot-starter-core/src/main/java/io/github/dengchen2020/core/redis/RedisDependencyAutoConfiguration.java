package io.github.dengchen2020.core.redis;

import io.github.dengchen2020.core.scheduled.ScheduledPreventConcurrencyAop;
import io.github.dengchen2020.core.utils.JsonHelper;
import org.aopalliance.intercept.MethodInterceptor;
import org.jspecify.annotations.NonNull;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.StaticMethodMatcherPointcutAdvisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.context.annotation.Scope;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.config.RedisListenerConfigurer;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.messaging.RedisMessageSendingTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisMessageConverters;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializerMessageConverter;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.util.MimeType;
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

    @ConditionalOnBooleanProperty(value = "dc.redis.connection.warm-up.enabled")
    @Bean
    static RedisConnectionWarmUp redisConnectionWarmUp() {
        return new RedisConnectionWarmUp();
    }

    @Bean
    static RedisTemplateExposeConnectionBeanPostProcessor redisTemplateExposeConnectionBeanPostProcessor() {
        return new RedisTemplateExposeConnectionBeanPostProcessor();
    }

    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @ConditionalOnMissingBean
    @Bean
    static GenericJacksonJsonRedisSerializer.GenericJacksonJsonRedisSerializerBuilder<JsonMapper.Builder> genericJackson2JsonRedisSerializerBuilder(JsonHelper jsonHelper){
        var builder = jsonHelper.getNonNullMapper().rebuild();
        return GenericJacksonJsonRedisSerializer.builder(() -> builder).enableSpringCacheNullValueSupport();
    }

    @Bean
    static RedisListenerConfigurer dcRedisListenerConfigurer(GenericJacksonJsonRedisSerializer.GenericJacksonJsonRedisSerializerBuilder<JsonMapper.Builder> genericJacksonJsonRedisSerializerBuilder) {
        var serializer = genericJacksonJsonRedisSerializerBuilder.build();
        return new RedisListenerConfigurer() {
            @Override
            public void configureMessageConverters(RedisMessageConverters.@NonNull Builder builder) {
                builder.addCustomConverter(new SerializerMessageConverter(serializer));
            }
        };
    }

    @ConditionalOnMissingBean
    @Bean
    static RedisMessageSendingTemplate redisMessageSendingTemplate(StringRedisTemplate stringRedisTemplate, GenericJacksonJsonRedisSerializer.GenericJacksonJsonRedisSerializerBuilder<JsonMapper.Builder> genericJacksonJsonRedisSerializerBuilder) {
        var template = new RedisMessageSendingTemplate(stringRedisTemplate);
        var serializer = genericJacksonJsonRedisSerializerBuilder.build();
        var mimeTypes = new MimeType[] { new MimeType("application", "json"),
                new MimeType("application", "*+json") };
        var converter = RedisMessageConverters.createMessageConverter(builder -> builder.addCustomConverter(new SerializerMessageConverter(serializer, mimeTypes)));
        template.setMessageConverter(converter);
        return template;
    }

    @ConditionalOnMissingBean
    @Bean
    static RedisMessagePublisher redisMessagePublisher(RedisConnectionFactory redisConnectionFactory, GenericJacksonJsonRedisSerializer.GenericJacksonJsonRedisSerializerBuilder<JsonMapper.Builder> genericJacksonJsonRedisSerializerBuilder){
        var redisTemplate = new RedisTemplate<byte[], byte[]>();
        redisTemplate.setConnectionFactory(redisConnectionFactory);
        redisTemplate.setDefaultSerializer(RedisSerializer.byteArray());
        redisTemplate.setExposeConnection(true);
        redisTemplate.afterPropertiesSet();
        return new RedisMessagePublisher(redisTemplate, genericJacksonJsonRedisSerializerBuilder.build());
    }

    @Bean
    static ScheduledPreventConcurrencyAop scheduledPreventConcurrencyAop(StringRedisTemplate redisTemplate, Environment environment){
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
