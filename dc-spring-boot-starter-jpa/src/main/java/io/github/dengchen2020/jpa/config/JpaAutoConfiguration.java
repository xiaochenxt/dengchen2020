package io.github.dengchen2020.jpa.config;

import com.querydsl.sql.SQLTemplates;
import io.github.dengchen2020.jpa.base.DcEvaluationContextExtension;
import io.github.dengchen2020.jpa.base.QuerydslJdbcRepositoryFragmentsContributor;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.MappingSettings;
import org.hibernate.type.format.jackson.Jackson3JsonFormatMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NativeDetector;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;

/**
 * jpa自动配置
 * @author xiaochen
 * @since 2024/6/3
 */
@Configuration(proxyBeanMethods = false)
public final class JpaAutoConfiguration {

    @Bean
    static HibernatePropertiesCustomizer dcHibernatePropertiesCustomizer(Environment environment, ObjectProvider<JsonMapper> jsonMapper) {
        return hibernateProperties -> {
            var active = environment.getActiveProfiles();
            if (active.length != 1 || !"dev".equals(active[0]) || NativeDetector.inNativeImage()) { // 如果不是native运行且只启用了一个环境配置并且是开发环境，此时才允许自动建表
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
            if (!environment.getProperty("dc.jpa.properties.hibernate.postgres.text-length-limit.enabled", Boolean.class, false)) {
                hibernateProperties.put("dc.hibernate.postgres.text-length-limit.enabled", false);
            }
            var json = jsonMapper.getIfAvailable();
            if (json != null) hibernateProperties.put(MappingSettings.JSON_FORMAT_MAPPER, new Jackson3JsonFormatMapper(json));
        };
    }

    @ConditionalOnMissingBean
    @Bean
    static DcEvaluationContextExtension dcEvaluationContextExtension() {
        return new DcEvaluationContextExtension();
    }

    @ConditionalOnClass(SQLTemplates.class)
    @Configuration(proxyBeanMethods = false)
    static final class QuerydslJdbcAutoConfiguration {

        @ConditionalOnMissingBean
        @Bean
        static QuerydslJdbcRepositoryFragmentsContributor baseJdbcRepositoryFragmentsContributor() {
            return new QuerydslJdbcRepositoryFragmentsContributor();
        }

    }

    @Bean
    static DcJpaBeanPostProcessor dcJpaBeanPostProcessor() {
        return new DcJpaBeanPostProcessor();
    }

}
