package io.github.dengchen2020.core.utils.bean;

import org.jspecify.annotations.NullMarked;
import org.springframework.beans.BeansException;
import org.springframework.util.ConcurrentReferenceHashMap;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.InvocationTargetException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentMap;

/** 仅在非 native-image 未命中生成操作时使用，隔离运行期生成器及反射读取。 */
@NullMarked
final class JvmBeanUtils {

    private record Key(Class<?> source, Class<?> target, Set<String> ignored) {}

    private static final ConcurrentMap<Key, BeanCopier> COPIERS = new ConcurrentReferenceHashMap<>();
    private static final ConcurrentMap<Key, RecordCopier<?>> RECORD_COPIERS = new ConcurrentReferenceHashMap<>();

    private JvmBeanUtils() {}

    static void copy(Object source, Object target, Set<String> ignored) {
        if (target instanceof Record) throw new IllegalArgumentException("无法拷贝至 Record 实例，需使用 convertValue");
        var key = new Key(source.getClass(), target.getClass(), Set.copyOf(ignored));
        COPIERS.computeIfAbsent(key, k -> BeanCopier.create(k.source, k.target, k.ignored))
                .copy(source, target, null);
    }

    @SuppressWarnings("unchecked")
    static <T extends Record> T convert(Object source, Class<T> target, Set<String> ignored) {
        var key = new Key(source.getClass(), target, Set.copyOf(ignored));
        return (T) RECORD_COPIERS.computeIfAbsent(key,
                k -> RecordCopier.create(k.source, (Class<? extends Record>) k.target, k.ignored)).copy(source, null);
    }

    static Set<String> nullProperties(Object source) {
        Set<String> emptyFieldNames = new HashSet<>();
        try {
            var pds = org.springframework.beans.BeanUtils.getPropertyDescriptors(source.getClass());
            for (var pd : pds) {
                var readMethod = pd.getReadMethod();
                if (readMethod == null) continue;
                ReflectionUtils.makeAccessible(readMethod);
                var srcValue = readMethod.invoke(source);
                if (srcValue == null) emptyFieldNames.add(pd.getName());
            }
        } catch (BeansException | IllegalAccessException | InvocationTargetException e) {
            throw new RuntimeException("获取对象中属性为null的字段失败，class：" + source.getClass().getName(), e);
        }
        return emptyFieldNames;
    }
}
