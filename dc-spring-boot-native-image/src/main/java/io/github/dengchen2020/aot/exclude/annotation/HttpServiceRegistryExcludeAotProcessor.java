package io.github.dengchen2020.aot.exclude.annotation;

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
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.MergedAnnotations.SearchStrategy;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import java.lang.reflect.AnnotatedElement;
import java.util.ArrayList;

/**
 * 容器中没有任何 bean 使用 {@code @HttpExchange} 时，移除 HTTP service 代理注册表。
 * <p>{@code HttpServiceProxyRegistryFactoryBean} 运行期会为声明式客户端创建代理，移除后 AOT 不再生成它的注册代码，
 * 运行期也不再做这部分初始化。</p>
 * <p>判定覆盖容器中所有 bean 定义的类级与方法级注解（含父类与接口默认方法）；bean 类型无法确定时保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class HttpServiceRegistryExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(HttpServiceRegistryExcludeAotProcessor.class);

    /** 容器中无 {@code @HttpExchange} 时是否移除 HTTP service 代理注册表。 */
    static final String ENABLED = "dc.aot.auto-exclude.http-service";

    private static final String HTTP_EXCHANGE = "org.springframework.web.service.annotation.HttpExchange";

    private static final String REGISTRY_FACTORY_BEAN =
            "org.springframework.web.service.registry.HttpServiceProxyRegistryFactoryBean";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留 HTTP service 代理注册表");
        if (beanTypes == null) return null;
        if (beanTypes.stream().anyMatch(HttpServiceRegistryExcludeAotProcessor::usesHttpExchange)) return null;
        var removed = new ArrayList<String>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            var definition = beanFactory.getBeanDefinition(beanName);
            if (definition instanceof AbstractBeanDefinition abstractDefinition
                    && REGISTRY_FACTORY_BEAN.equals(abstractDefinition.getBeanClassName())) {
                removed.add(beanName);
            }
        }
        for (var beanName : removed) {
            registry.removeBeanDefinition(beanName);
            AotBeanSupport.removeDependsOn(beanFactory, beanName);
        }
        if (!removed.isEmpty()) log.info("[dc-aot] 容器中无 @HttpExchange，已移除 HTTP service 代理注册表：{}", removed);
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static boolean usesHttpExchange(Class<?> type) {
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (hasHttpExchange(current)) return true;
        }
        for (var anInterface : ClassUtils.getAllInterfacesForClass(type)) {
            if (hasHttpExchange(anInterface)) return true;
        }
        for (var method : AotBeanSupport.allMethods(type)) {
            if (hasHttpExchange(method)) return true;
        }
        return false;
    }

    /**
     * 按类名匹配，避免为本模块引入 spring-web 依赖
     */
    private static boolean hasHttpExchange(AnnotatedElement element) {
        return MergedAnnotations.from(element, SearchStrategy.TYPE_HIERARCHY).stream()
                .anyMatch(annotation -> annotation.getType().getName().equals(HTTP_EXCHANGE));
    }

}
