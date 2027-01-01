package io.github.dengchen2020.aot.hint;

import io.github.dengchen2020.aot.utils.AotUtils;

/**
 * process-aot 阶段注册和移除反射与代理提示的扩展点，在所有 registrar 注册完成后由 {@link DcHintsPostProcessor} 统一调用，
 * 相比 Spring 的 {@link org.springframework.aot.hint.RuntimeHintsRegistrar}，可以可靠地注册和移除提示。
 * <p>实现类需有无参构造，并注册在 {@code META-INF/spring/aot.factories}，键为本接口全限定名；
 * 实现 {@link org.springframework.core.Ordered} 或标注 {@code @Order} 可控制执行顺序。</p>
 *
 * @author xiaochen
 * @since 2026/12/14
 */
public interface RuntimeHintsPostProcessor {

    /**
     * @param aotUtils 当前构建的运行时提示与类加载器
     */
    void postProcess(AotUtils aotUtils);

}
