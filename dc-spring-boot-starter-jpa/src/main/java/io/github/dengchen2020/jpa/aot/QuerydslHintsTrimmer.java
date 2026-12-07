package io.github.dengchen2020.jpa.aot;

import com.querydsl.core.types.EntityPath;
import org.springframework.aot.hint.ReflectionHints;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.aot.BeanRegistrationAotContribution;
import org.springframework.beans.factory.aot.BeanRegistrationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.RegisteredBean;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.Map;

/**
 * Q 类的字段元数据、匹配计划与 {@code EntityPathResolver} 都已在构建期生成，运行期不再反射 Q 类，
 * 这里移除 {@code AllRuntimeHintsRegistrar}、Spring Data 的 {@code QTypeContributor} 等对 Q 类的反射注册。
 * <p>同时挂在三个时机：{@code @ImportRuntimeHints} 的 registrar 排在 {@code aot.factories} 里的 registrar 之后，
 * 两个 AOT 处理器注册为 {@code @Order(Ordered.LOWEST_PRECEDENCE)} 的 bean。</p>
 *
 * @author xiaochen
 * @since 2026/12/7
 */
public class QuerydslHintsTrimmer implements RuntimeHintsRegistrar, BeanRegistrationAotProcessor,
        BeanFactoryInitializationAotProcessor {

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        trim(hints, classLoader);
    }

    @Override
    public BeanRegistrationAotContribution processAheadOfTime(RegisteredBean registeredBean) {
        var classLoader = registeredBean.getBeanFactory().getBeanClassLoader();
        return (generationContext, unused) -> trim(generationContext.getRuntimeHints(), classLoader);
    }

    @Override
    public BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var classLoader = beanFactory.getBeanClassLoader();
        return (generationContext, unused) -> trim(generationContext.getRuntimeHints(), classLoader);
    }

    @SuppressWarnings("unchecked")
    private static void trim(RuntimeHints hints, ClassLoader classLoader) {
        try {
            var typesField = ReflectionHints.class.getDeclaredField("types");
            typesField.setAccessible(true);
            var types = (Map<TypeReference, ?>) typesField.get(hints.reflection());
            var qTypes = new ArrayList<TypeReference>();
            for (var reference : types.keySet()) {
                if (isQueryType(reference, classLoader)) qTypes.add(reference);
            }
            qTypes.forEach(types::remove);
        } catch (Exception ignored) {
            // 内部字段结构变化时静默降级，不影响构建
        }
    }

    private static boolean isQueryType(TypeReference reference, ClassLoader classLoader) {
        var name = reference.getName();
        var simpleName = name.substring(name.lastIndexOf('.') + 1);
        if (!simpleName.startsWith("Q")) return false;
        try {
            return EntityPath.class.isAssignableFrom(ClassUtils.forName(name, classLoader));
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }
}
