package io.github.dengchen2020.aot.exclude.support;

import org.apache.commons.logging.Log;
import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.aot.AotServices;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.context.aot.AbstractAotProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.support.SpringFactoriesLoader;

/**
 * 在 process-aot 阶段按 {@code AutoConfigurationExcludeStrategy} 的判定结果排除自动配置。
 * <p>此时自动配置尚未解析，{@code spring.autoconfigure.exclude} 仍可生效，被排除的自动配置类完全不会进入容器，
 * 其 {@code @Import}、BeanPostProcessor 与反射提示都不会进镜像。</p>
 * <p>仅在 AOT 处理期生效（{@link AbstractAotProcessor#AOT_PROCESSING}），JVM 运行期行为不变；
 * 排除结果由 {@link io.github.dengchen2020.aot.exclude.autoconfiguration.AutoConfigurationExcludeAotProcessor}
 * 在构建期校验，仍有 bean 依赖时直接报错。</p>
 * <p>本类注册在 {@code META-INF/spring.factories}，运行期也会被实例化，因此只保留 AOT 判断与调用；
 * 排除逻辑在 {@link DefaultAutoConfigurationExcludeApplier}，注册在 {@code META-INF/spring/aot.factories}，
 * 只以类名出现、静态不可达，不会进运行期镜像。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class AutoConfigurationExcludeEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    /** 环境后处理器早于日志系统初始化，必须用延迟日志，否则输出会丢。 */
    private final Log log;

    public AutoConfigurationExcludeEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = logFactory.getLog(AutoConfigurationExcludeEnvironmentPostProcessor.class);
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!Boolean.parseBoolean(System.getProperty(AbstractAotProcessor.AOT_PROCESSING))) return;
        var classLoader = application.getClassLoader();
        for (var applier : SpringFactoriesLoader
                .forResourceLocation(AotServices.FACTORIES_RESOURCE_LOCATION, classLoader)
                .load(AutoConfigurationExcludeApplier.class)) {
            var applied = applier.apply(environment, application);
            if (!applied.isEmpty()) log.info("[dc-aot] 已排除未使用的自动配置：" + applied);
        }
    }

    @Override
    public int getOrder() {
        // 必须晚于 ConfigDataEnvironmentPostProcessor，属性才已就绪
        return Ordered.LOWEST_PRECEDENCE;
    }

}
