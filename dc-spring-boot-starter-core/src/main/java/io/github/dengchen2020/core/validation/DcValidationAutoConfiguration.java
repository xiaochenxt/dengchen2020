package io.github.dengchen2020.core.validation;

import jakarta.validation.Validator;
import org.hibernate.validator.BaseHibernateValidatorConfiguration;
import org.hibernate.validator.internal.engine.ConfigurationImpl;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.validation.MessageInterpolatorFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/**
 * 未引入 spring-boot-starter-validation 时注册 {@link LocalValidatorFactoryBean}，默认 fail-fast
 * （{@code dc.validation.fail-fast=false} 关闭），校验消息走 Spring {@code MessageSource}。
 *
 * @author xiaochen
 * @since 2025/6/6
 */
@ConditionalOnClass({LocalValidatorFactoryBean.class, ConfigurationImpl.class})
@ConditionalOnMissingClass("org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration")
@Configuration(proxyBeanMethods = false)
public final class DcValidationAutoConfiguration {

    @ConditionalOnMissingBean(Validator.class)
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    @Bean
    static LocalValidatorFactoryBean validator(ApplicationContext applicationContext) {
        var failFast = applicationContext.getEnvironment().getProperty("dc.validation.fail-fast", Boolean.class, true);
        var validator = new LocalValidatorFactoryBean();
        validator.setConfigurationInitializer(configuration -> {
            if (configuration instanceof ConfigurationImpl configurationImpl) {
                if (configurationImpl.getProperties().get(BaseHibernateValidatorConfiguration.FAIL_FAST) == null) {
                    configurationImpl.failFast(failFast);
                }
            }
        });
        validator.setMessageInterpolator(new MessageInterpolatorFactory(applicationContext).getObject());
        return validator;
    }

}
