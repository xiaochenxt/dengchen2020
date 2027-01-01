package io.github.dengchen2020.aot.hint;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigureOrder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.context.aot.AbstractAotProcessor;
import org.springframework.core.Ordered;

/**
 * 注册 {@link DcHintsPostProcessor}：{@code @ImportRuntimeHints} 的 registrar 排在 {@code aot.factories}
 * 的 registrar 之后，再通过 {@link AutoConfigureOrder} 设为 {@link Ordered#LOWEST_PRECEDENCE}
 * 排在所有 Spring 自动配置的 registrar 之后，此时其它的 registrar 已注册完条目，才能安全移除。
 *
 * @author xiaochen
 * @since 2026/12/11
 */
@AutoConfigureOrder(Ordered.LOWEST_PRECEDENCE)
@ConditionalOnBooleanProperty(value = AbstractAotProcessor.AOT_PROCESSING)
@ImportRuntimeHints(DcHintsPostProcessor.class)
@Configuration(proxyBeanMethods = false)
final class DcHintsPostProcessorConfiguration implements BeanFactoryInitializationAotProcessor {
    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        return null;
    }
}
