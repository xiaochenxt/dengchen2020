package io.github.dengchen2020.aot.exclude;

import org.springframework.core.env.Environment;

import java.util.Collection;
import java.util.Set;

/**
 * {@link AutoConfigurationExcludeStrategy} 的判定上下文。
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public interface AutoConfigurationExcludeContext {

    /**
     * @return 应用环境，用于按属性判断是否排除
     */
    Environment environment();

    ClassLoader classLoader();

    /**
     * @return 用户包（主类包与 {@code @ComponentScan.basePackages}），为空表示无法判定类型引用
     */
    Set<String> basePackages();

    /**
     * @return 用户包 class 文件中出现过的全部类型引用，惰性扫描并缓存；用户包为空时返回空集合
     */
    Set<String> typeReferences();

    /**
     * @return 用户包 class 文件中作为注解使用过的注解类型全限定名，惰性扫描并缓存；用户包为空时返回空集合
     */
    Set<String> annotationReferences();

    /**
     * @return 用户代码是否引用过给定类型中的任意一个
     */
    boolean isAnyTypeReferenced(Collection<String> types);

    /**
     * @return 用户代码是否使用过给定注解中的任意一个
     */
    boolean isAnyAnnotationUsed(Collection<String> annotations);

    /**
     * @return 类是否存在于 classpath
     */
    boolean isPresent(String className);

    /**
     * @return 用户包中是否存在直接或间接继承/实现给定类型的类
     */
    boolean isAnySubtypeOf(String typeName);

}
