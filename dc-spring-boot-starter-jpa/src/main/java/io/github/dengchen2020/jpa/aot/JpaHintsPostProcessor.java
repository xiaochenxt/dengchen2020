package io.github.dengchen2020.jpa.aot;

import io.github.dengchen2020.aot.hint.RuntimeHintsPostProcessor;
import io.github.dengchen2020.aot.utils.AotUtils;
import org.springframework.aot.hint.TypeReference;

import java.util.List;

/**
 * 移除不用的Reactive Repository反射注册
 *
 * @author xiaochen
 * @since 2026/12/7
 */
final class JpaHintsPostProcessor implements RuntimeHintsPostProcessor {

    @Override
    public void postProcess(AotUtils aotUtils) {
        var rawReflectionHints = aotUtils.getRawReflectionHints();
        if (rawReflectionHints != null) {
            var removeList = List.of("org.springframework.data.querydsl.ReactiveQuerydslPredicateExecutor",
                    "org.springframework.data.repository.query.ReactiveQueryByExampleExecutor");
            removeList.forEach(c -> rawReflectionHints.remove(TypeReference.of(c)));
        }
    }

}
