package io.github.dengchen2020.aot.exclude.support;

/**
 * 自动配置排除使用的属性键与属性源名。
 * <p>写入方为 {@link DefaultAutoConfigurationExcludeApplier}，读取方为 {@code AutoConfigurationExcludeAotProcessor}
 * 与 {@code DcHintsPostProcessor}，三者都在构建期执行。</p>
 *
 * @author xiaochen
 * @since 2026/12/13
 */
public final class AutoConfigurationExcludeKeys {

    /**
     * 是否启用自动配置排除策略
     */
    public static final String ENABLED = "dc.aot.auto-exclude.enabled";

    /**
     * 强制保留的自动配置类全限定名，不参与任何策略的判定结果
     */
    public static final String KEEP = "dc.aot.auto-exclude.keep";

    /**
     * 实际排除的自动配置类 → 其提供的类型，交给校验阶段使用
     */
    public static final String APPLIED = "dc.aot.auto-exclude.applied";

    /**
     * 被排除自动配置需要一并移除的反射提示类型 → 所属自动配置类，交给 AOT 阶段使用
     */
    public static final String HINT_TYPES = "dc.aot.auto-exclude.hint-types";

    /**
     * 承载排除结果的属性源名，校验阶段据此读取，避免用户伪造
     */
    public static final String SOURCE_NAME = "dcAotAutoExclude";

    /**
     * 排除自动配置使用的标准属性名
     */
    public static final String EXCLUDE_PROPERTY = "spring.autoconfigure.exclude";

    private AutoConfigurationExcludeKeys() {}
}
