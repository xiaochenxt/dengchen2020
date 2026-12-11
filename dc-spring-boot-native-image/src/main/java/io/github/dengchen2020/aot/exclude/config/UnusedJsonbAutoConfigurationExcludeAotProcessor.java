package io.github.dengchen2020.aot.exclude.config;

import io.github.dengchen2020.aot.exclude.AotBeanSupport;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

import java.util.ArrayList;
import java.util.List;

/**
 * 没有任何 bean 注入 {@code io.avaje.jsonb.Jsonb} 时，移除 dc-core 的 {@code JsonbAutoConfiguration}
 * （配置类自身与其 {@code @Bean} 产物）。
 * <p>{@code Jsonb} 可以用 {@code Jsonb.builder()} 自行创建使用，所以判定只看注入点
 * （{@code @Autowired} / {@code @Inject} / {@code @Resource} 的字段、方法参数与构造器参数），
 * 不看类型引用。</p>
 *
 * @author xiaochen
 * @since 2026/12/11
 */
@NullMarked
final class UnusedJsonbAutoConfigurationExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(UnusedJsonbAutoConfigurationExcludeAotProcessor.class);

    /** 没有注入 {@code Jsonb} 时是否移除 Jsonb 自动配置。 */
    static final String ENABLED = "dc.aot.auto-exclude.jsonb";

    private static final String CONFIGURATION = "io.github.dengchen2020.core.jsonb.JsonbAutoConfiguration";

    private static final String JSONB = "io.avaje.jsonb.Jsonb";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(CONFIGURATION)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        // 有注入点引用 Jsonb 即保留
        if (AotBeanSupport.isTypeReferencedInInjectionPoints(beanFactory, List.of(JSONB))) return null;
        var removed = new ArrayList<String>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            if (AotBeanSupport.belongsToConfiguration(beanFactory, beanName, CONFIGURATION)) {
                removed.add(beanName);
                registry.removeBeanDefinition(beanName);
            }
        }
        for (var beanName : removed) {
            AotBeanSupport.removeDependsOn(beanFactory, beanName);
        }
        if (!removed.isEmpty()) {
            log.info("[dc-aot] 没有 bean 注入 Jsonb，已移除 Jsonb 自动配置：{}", removed);
        }
        return null;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

}
