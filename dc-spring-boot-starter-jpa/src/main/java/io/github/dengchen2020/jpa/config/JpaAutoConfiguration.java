package io.github.dengchen2020.jpa.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.querydsl.sql.SQLTemplates;
import io.github.dengchen2020.jpa.base.DcEvaluationContextExtension;
import io.github.dengchen2020.jpa.base.QuerydslJdbcRepositoryExecutor;
import io.github.dengchen2020.jpa.base.RepositoryFragmentsCustomizer;
import io.github.dengchen2020.jpa.hibernate.PhysicalNamingStrategySnakeCaseImpl;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.MappingSettings;
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * jpa自动配置
 * @author xiaochen
 * @since 2024/6/3
 */
@Configuration(proxyBeanMethods = false)
public final class JpaAutoConfiguration {

    @Bean
    HibernatePropertiesCustomizer dcHibernatePropertiesCustomizer(Environment environment, ObjectProvider<ObjectMapper> objectMapper) {
        return hibernateProperties -> {
            var active = environment.getActiveProfiles();
            if (active.length != 1 || !"dev".equals(active[0])) { // 如果只启用了一个环境配置并且是开发环境，此时才允许自动建表
                // 禁用自动建表
                hibernateProperties.remove(AvailableSettings.HBM2DDL_AUTO);
                // 禁用启动时检查命名查询
                hibernateProperties.put("hibernate.query.startup_check", false);
            }
            if (environment.getProperty("dc.jpa.properties.hibernate.dynamic-insert", Boolean.class, true)) {
                hibernateProperties.put("dc.hibernate.dynamic_insert", true);
            }
            if (environment.getProperty("dc.jpa.properties.hibernate.dynamic-update", Boolean.class, true)) {
                hibernateProperties.put("dc.hibernate.dynamic_update", true);
            }
            if (environment.getProperty("spring.jpa.hibernate.naming.physical-strategy") == null) {
                hibernateProperties.put(MappingSettings.PHYSICAL_NAMING_STRATEGY, PhysicalNamingStrategySnakeCaseImpl.class.getName());
            }
            if (!environment.getProperty("dc.jpa.properties.hibernate.postgres.text-length-limit.enabled", Boolean.class, false)) {
                hibernateProperties.put("dc.hibernate.postgres.text-length-limit.enabled", false);
            }
            var json = objectMapper.getIfAvailable();
            if (json != null) hibernateProperties.put(MappingSettings.JSON_FORMAT_MAPPER, new JacksonJsonFormatMapper(json));
        };
    }

    @ConditionalOnMissingBean
    @Bean
    DcEvaluationContextExtension dcEvaluationContextExtension() {
        return new DcEvaluationContextExtension();
    }

    @ConditionalOnClass(SQLTemplates.class)
    @Configuration(proxyBeanMethods = false)
    static final class QuerydslJdbcAutoConfiguration {

        @Bean
        RepositoryFragmentsCustomizer baseJdbcRepositoryFragmentsContributor() {
            return (metadata, entityInformation, entityManager, resolver) -> new QuerydslJdbcRepositoryExecutor<>(entityInformation, entityManager, resolver);
        }

    }

}
