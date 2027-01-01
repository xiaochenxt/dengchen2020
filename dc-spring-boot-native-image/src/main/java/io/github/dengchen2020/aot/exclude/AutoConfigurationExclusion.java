package io.github.dengchen2020.aot.exclude;

import java.util.List;

/**
 * 一条排除结果。
 *
 * @param autoConfiguration 被排除的自动配置类全限定名
 * @param types             该自动配置提供的 bean 类型全限定名，用于构建期校验容器中是否仍有 bean 依赖；无法确定时传空列表
 * @param hintTypes         该自动配置被排除后需要一并移除的反射提示类型全限定名（如它注册的 AOT 反射提示），没有时传空列表
 * @author xiaochen
 * @since 2026/12/10
 */
public record AutoConfigurationExclusion(String autoConfiguration, List<String> types, List<String> hintTypes) {

    public AutoConfigurationExclusion(String autoConfiguration, List<String> types) {
        this(autoConfiguration, types, List.of());
    }

    /**
     * 无法确定该自动配置提供的类型时使用，构建期不做依赖校验。
     */
    public AutoConfigurationExclusion(String autoConfiguration) {
        this(autoConfiguration, List.of(), List.of());
    }

}
