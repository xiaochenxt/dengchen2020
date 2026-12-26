package io.github.dengchen2020.jpa.querydsl.aot;

import com.querydsl.core.types.EntityPath;
import io.github.dengchen2020.aot.hint.RuntimeHintsPostProcessor;
import io.github.dengchen2020.aot.utils.AotUtils;
import org.springframework.aot.hint.TypeReference;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;

/**
 * Q 类的字段元数据、匹配计划与 {@code EntityPathResolver} 都已在构建期生成，运行期不再反射 Q 类，
 * 这里移除 {@code AllRuntimeHintsRegistrar}、Spring Data 的 {@code QTypeContributor} 等对 Q 类的反射注册。
 *
 * @author xiaochen
 * @since 2026/12/7
 */
final class QuerydslHintsPostProcessor implements RuntimeHintsPostProcessor {

    @Override
    public void postProcess(AotUtils aotUtils) {
        var types = aotUtils.getRawReflectionHints();
        if (types == null) return;
        var qTypes = new ArrayList<TypeReference>();
        for (var reference : types.keySet()) {
            if (isQueryType(reference, aotUtils.classLoader())) qTypes.add(reference);
        }
        qTypes.forEach(types::remove);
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
