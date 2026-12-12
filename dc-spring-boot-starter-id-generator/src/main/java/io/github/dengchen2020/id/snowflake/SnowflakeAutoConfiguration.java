package io.github.dengchen2020.id.snowflake;

import io.github.dengchen2020.id.IdHelper;
import org.jspecify.annotations.NullMarked;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ConfigurationCondition;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 雪花算法自动配置
 * @author xiaochen
 * @since 2024/7/2
 */
@EnableConfigurationProperties(SnowflakeIdGeneratorOptions.class)
@Configuration(proxyBeanMethods = false)
public final class SnowflakeAutoConfiguration {

    @ConditionalOnProperty("dc.id.snowflake.worker-id")
    @Bean
    static SnowflakeIdGenerator snowflakeIdGenerator(SnowflakeIdGeneratorOptions snowflakeIdGeneratorOptions){
        var idGenerator = new SnowflakeIdGenerator(snowflakeIdGeneratorOptions);
        if (snowflakeIdGeneratorOptions.isEagerInit()) {
            IdHelper.setIdGenerator(idGenerator);
        } else {
            IdHelper.setIdGeneratorSupplier(() -> idGenerator);
        }
        return idGenerator;
    }

    /**
     * 自动分配workerId
     * <p>仅在未显式配置 dc.id.snowflake.worker-id 时生效，显式配置时使用配置值</p>
     * <p>依赖redis，需引入</p>
     * <pre>{@code
     * <dependency>
     *     <groupId>org.springframework.boot</groupId>
     *     <artifactId>spring-boot-starter-data-redis</artifactId>
     * </dependency>}</pre>
     */
    @Conditional(OnMissingWorkerIdCondition.class)
    @ConditionalOnBean(RedisConnectionFactory.class)
    @Configuration(proxyBeanMethods = false)
    static class AutoWorkerIdAssignerAutoConfiguration {
        @Bean
        static SnowflakeSmartLifecycle snowflakeSmartLifecycle(RedisConnectionFactory redisConnectionFactory, SnowflakeIdGeneratorOptions snowflakeIdGeneratorOptions){
            return new SnowflakeSmartLifecycle(new StringRedisTemplate(redisConnectionFactory), snowflakeIdGeneratorOptions);
        }
    }

    /**
     * 未显式配置 dc.id.snowflake.worker-id 时匹配
     */
    @NullMarked
    static final class OnMissingWorkerIdCondition extends SpringBootCondition implements ConfigurationCondition {

        private static final String WORKER_ID = "dc.id.snowflake.worker-id";

        @Override
        public ConfigurationPhase getConfigurationPhase() {
            return ConfigurationPhase.PARSE_CONFIGURATION;
        }

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            ConditionMessage.Builder message = ConditionMessage.forCondition("Snowflake workerId");
            return context.getEnvironment().containsProperty(WORKER_ID)
                    ? ConditionOutcome.noMatch(message.because(WORKER_ID + " 已配置，使用配置值"))
                    : ConditionOutcome.match(message.because(WORKER_ID + " 未配置，从redis自动分配"));
        }

    }

}
