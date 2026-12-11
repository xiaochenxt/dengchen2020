package io.github.dengchen2020.aot.exclude.config;

import io.github.dengchen2020.aot.exclude.AotBeanSupport;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

import java.util.ArrayList;

/**
 * 无条件移除 Jackson 2 的 HTTP 消息转换器配置。
 * <p>{@code Jackson2HttpMessageConvertersConfiguration} 是 {@code HttpMessageConvertersAutoConfiguration} 用
 * {@code @Import} 引入的包私有配置类，不是自动配置入口，{@code spring.autoconfigure.exclude} 对它无效，
 * 只能在 bean 定义层移除；移除后 AOT 不再生成它的注册代码，Jackson 2 的 JSON/XML 转换器不再加入
 * {@code HttpMessageConverters}。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class Jackson2HttpMessageConvertersExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(Jackson2HttpMessageConvertersExcludeAotProcessor.class);

    /** 是否移除 Jackson 2 的 HTTP 消息转换器配置。 */
    static final String ENABLED = "dc.aot.auto-exclude.jackson2-http-message-converters";

    private static final String CONFIGURATION =
            "org.springframework.boot.http.converter.autoconfigure.Jackson2HttpMessageConvertersConfiguration";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var removed = new ArrayList<String>();
        // 先收集再移除：工厂方法 bean 的声明类要在配置类 bean 定义还在时解析
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            if (belongsToConfiguration(beanFactory, beanName)) removed.add(beanName);
        }
        for (var beanName : removed) {
            registry.removeBeanDefinition(beanName);
            AotBeanSupport.removeDependsOn(beanFactory, beanName);
        }
        if (!removed.isEmpty()) log.info("[dc-aot] 已移除 Jackson2 HTTP 消息转换器配置：{}", removed);
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * 配置类自身（含嵌套配置类）以及其 {@code @Bean} 方法产生的 bean 定义都归属该配置
     */
    private static boolean belongsToConfiguration(ConfigurableListableBeanFactory beanFactory, String beanName) {
        var definition = beanFactory.getBeanDefinition(beanName);
        if (definition instanceof AbstractBeanDefinition abstractDefinition) {
            var className = abstractDefinition.getBeanClassName();
            if (className != null && className.startsWith(CONFIGURATION)) return true;
        }
        var factoryMethod = AotBeanSupport.factoryMethod(beanFactory, beanName);
        return factoryMethod != null && factoryMethod.getDeclaringClass().getName().startsWith(CONFIGURATION);
    }

}
