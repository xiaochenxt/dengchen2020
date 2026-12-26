package io.github.dengchen2020.aot.exclude.support;

import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Set;

/**
 * 构建期自动配置排除实现，由 {@link AutoConfigurationExcludeEnvironmentPostProcessor} 在 process-aot 阶段动态加载。
 * <p>实现类注册在 {@code META-INF/spring/aot.factories}，只存在于构建期，不会被拉进运行期镜像。</p>
 *
 * @author xiaochen
 * @since 2026/12/13
 */
interface AutoConfigurationExcludeApplier {

    /**
     * @return 实际排除的自动配置类
     */
    Set<String> apply(ConfigurableEnvironment environment, SpringApplication application);

}
