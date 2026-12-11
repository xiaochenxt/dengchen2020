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

import java.util.List;

/**
 * 未配置 {@code spring.sql.init} 时，移除整条数据库初始化链路：依赖处理器、脚本初始化器与配置属性 bean。
 * <p>依赖处理器由 {@code DatabaseInitializationDependencyConfigurer} 注册，只在 process-aot 阶段执行一次，
 * 把数据库初始化 bean 的 {@code dependsOn} 关系烘焙进 bean 定义；运行期开头即
 * {@code if (AotDetector.useGeneratedArtifacts()) return;}，在 AOT 生成物中不做任何事。</p>
 * <p>移除脚本初始化器属于行为变更：嵌入式数据库的 {@code schema.sql} / {@code data.sql} 不再自动执行。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class DatabaseInitializationDependencyExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(DatabaseInitializationDependencyExcludeAotProcessor.class);

    /** 未配置 {@code spring.sql.init} 时是否移除数据库初始化链路。 */
    static final String ENABLED = "dc.aot.auto-exclude.sql-init-dependency";

    private static final String POST_PROCESSOR =
            "org.springframework.boot.sql.init.dependency.DatabaseInitializationDependencyConfigurer$DependsOnDatabaseInitializationPostProcessor";

    private static final String SCRIPT_DATABASE_INITIALIZER = "dataSourceScriptDatabaseInitializer";

    private static final String PROPERTY_PREFIX = "spring.sql.init";

    private static final String SQL_INITIALIZATION_PROPERTIES =
            "org.springframework.boot.sql.autoconfigure.init.SqlInitializationProperties";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(POST_PROCESSOR)) return null;
        var environment = beanFactory.getBean(Environment.class);
        if (!environment.getProperty(ENABLED, Boolean.class, true)) return null;
        if (AotBeanSupport.isAnyPropertyConfigured(environment, List.of(PROPERTY_PREFIX))) return null;
        registry.removeBeanDefinition(POST_PROCESSOR);
        log.info("[dc-aot] 未配置 {}，已移除数据库初始化依赖处理器", PROPERTY_PREFIX);
        if (registry.containsBeanDefinition(SCRIPT_DATABASE_INITIALIZER)) {
            registry.removeBeanDefinition(SCRIPT_DATABASE_INITIALIZER);
            // 依赖处理器已把 dependsOn 烘焙进其它 bean 定义，移除初始化器后必须一并清理引用
            AotBeanSupport.removeDependsOn(beanFactory, SCRIPT_DATABASE_INITIALIZER);
            log.info("[dc-aot] 已移除 {} 及其 dependsOn 引用", SCRIPT_DATABASE_INITIALIZER);
        }
        var propertiesBeanName = beanNameOf(beanFactory);
        if (propertiesBeanName != null && !AotBeanSupport.isTypeReferenced(beanFactory, SQL_INITIALIZATION_PROPERTIES)) {
            registry.removeBeanDefinition(propertiesBeanName);
            log.info("[dc-aot] 无 bean 依赖 {}，已移除该配置属性 bean", SQL_INITIALIZATION_PROPERTIES);
        }
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static @Nullable String beanNameOf(ConfigurableListableBeanFactory beanFactory) {
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            var definition = beanFactory.getBeanDefinition(beanName);
            if (definition instanceof AbstractBeanDefinition abstractDefinition
                    && SQL_INITIALIZATION_PROPERTIES.equals(abstractDefinition.getBeanClassName())) {
                return beanName;
            }
        }
        return null;
    }

}
