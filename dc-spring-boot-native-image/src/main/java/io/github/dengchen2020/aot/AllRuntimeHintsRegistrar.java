package io.github.dengchen2020.aot;

import io.github.dengchen2020.aot.utils.AotUtils;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;

import java.io.IOException;
import java.util.ArrayList;

import static io.github.dengchen2020.aot.utils.CollectUtils.EMPTY_STRING_ARRAY;

/**
 * 将springboot项目中所有很大概率用到的资源注册
 * @author xiaochen
 * @since 2025/5/23
 */
class AllRuntimeHintsRegistrar implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        try {
            var aotUtils = new AotUtils(hints, classLoader);
            if (Boolean.parseBoolean(System.getProperty("dc.aot.register-all-properties", "true"))) {
                aotUtils.registerPattern("*.properties");
            }
            if (Boolean.parseBoolean(System.getProperty("dc.aot.register-user-resources", "true"))) {
                aotUtils.registerPattern(aotUtils.findResources("",
                                name -> !name.startsWith("META-INF/native-image/"))
                        .toArray(EMPTY_STRING_ARRAY)); // 注册用户所有的资源文件
            }
            if (Boolean.parseBoolean(System.getProperty("dc.aot.register-user-serializable", "false"))) {
                registerSerializable(aotUtils);
            }
        } catch (IOException ignored) {}
    }

    private void registerSerializable(AotUtils aotUtils) {
        var list = new ArrayList<String>();
        try {
            for (var aClass : aotUtils.findSpringBootApplicationClasses()) {
                String packageName = aClass.getPackageName();
                list.add(packageName);
            }
            var classes = aotUtils.collectClass(list.toArray(EMPTY_STRING_ARRAY));
            classes.forEach(c -> aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.registerSerializable(TypeReference.of(c), c)));
        } catch (IOException ignored) {}
    }

}
