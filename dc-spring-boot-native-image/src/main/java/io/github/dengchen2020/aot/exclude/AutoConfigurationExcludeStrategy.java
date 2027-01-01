package io.github.dengchen2020.aot.exclude;

import java.util.Collection;

/**
 * process-aot 阶段决定排除哪些自动配置的扩展点。
 * <p>实现类需有无参构造，并注册在 {@code META-INF/spring/aot.factories}，键为本接口全限定名；
 * 实现 {@link org.springframework.core.Ordered} 或标注 {@code @Order} 可控制执行顺序。</p>
 * <p>判定依据由实现类自行决定：读 {@link AutoConfigurationExcludeContext#environment()} 做属性判断，
 * 或用 {@link AutoConfigurationExcludeContext#isAnyTypeReferenced(Collection)} 判断项目是否引用了某个类型。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public interface AutoConfigurationExcludeStrategy {

    /**
     * @param context 环境属性、类加载器、用户包及其类型引用
     * @return 需要排除的自动配置，空表示不排除
     */
    Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context);

}
