package io.github.dengchen2020.aot;

import java.util.List;

/**
 * AOT 生成类构建期初始化的清单契约。
 * <p>Spring 的 {@code GeneratedFiles} 不允许同一路径写两次，各模块各写一份，由 {@link DcFeature} 合并读取。</p>
 *
 * @author xiaochen
 * @since 2026/12/9
 */
public final class DcBuildTimeClasses {

    /**
     * core 模块 BeanUtils AOT 的生成类名清单
     */
    public static final String CORE = "META-INF/dc-build-time-class-core.txt";

    /**
     * jpa 模块投影 AOT 的生成类名清单
     */
    public static final String JPA = "META-INF/dc-build-time-class-jpa.txt";

    /**
     * AOP 类级过滤器 AOT 的生成类名清单
     */
    public static final String AOP = "META-INF/dc-build-time-class-aop.txt";

    /**
     * 全部清单，每行一个全限定类名
     */
    public static final List<String> RESOURCES = List.of(CORE, JPA, AOP);

    private DcBuildTimeClasses() {}
}
