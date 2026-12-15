package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.aot.hint.RuntimeHintsPostProcessor;
import io.github.dengchen2020.aot.utils.AotUtils;
import org.springframework.aot.hint.TypeReference;

import java.util.List;

/**
 * 移除用不到的功能的反射提示
 * @author xiaochen
 * @since 2026/12/14
 */
final class CoreHintsPostProcessor implements RuntimeHintsPostProcessor {

    @Override
    public void postProcess(AotUtils aotUtils) {
        var rawReflectionHints = aotUtils.getRawReflectionHints();
        if (rawReflectionHints != null) {
            var removeList = List.of("org.springframework.http.client.SimpleClientHttpRequestFactory");
            removeList.forEach(c -> rawReflectionHints.remove(TypeReference.of(c)));
        }
    }
}
