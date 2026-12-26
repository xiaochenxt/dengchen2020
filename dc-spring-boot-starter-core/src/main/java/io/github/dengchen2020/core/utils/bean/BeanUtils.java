package io.github.dengchen2020.core.utils.bean;

import org.jspecify.annotations.NullMarked;
import org.springframework.beans.BeansException;
import org.springframework.core.NativeDetector;
import org.springframework.util.ConcurrentReferenceHashMap;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.InvocationTargetException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentMap;

import static io.github.dengchen2020.core.utils.EmptyConstant.EMPTY_STRING_ARRAY;

/**
 * Bean操作工具类，jvm运行时性能极高，相比Spring的BeanUtils，会忽略null值的拷贝
 * @author xiaochen
 * @since 2025/1/6
 */
@NullMarked
public abstract class BeanUtils {

    private record CacheKey(Class<?> source, Class<?> target, Set<String> ignored) {}

    private static final ConcurrentMap<CacheKey, BeanCopier> CACHE = new ConcurrentReferenceHashMap<>();
    private static final ConcurrentMap<CacheKey, RecordCopier<?>> RECORD_CACHE = new ConcurrentReferenceHashMap<>();

    /**
     * 高效的bean拷贝
     * <pre>
     * 注意：
     * 源对象的属性值为null会被忽略
     * 源对象的属性需与目标对象的同名属性类型完全相同，源对象的属性需有getter方法，目标对象的同名属性需有setter方法
     * </pre>
     * @param source 源对象
     * @param target 目标对象，非Record实例
     */
    public static void copyProperties(Object source, Object target) {
        copyProperties(source, target, Set.of());
    }

    /**
     * 高效的bean拷贝
     * <pre>
     * 注意：
     * 源对象的属性值为null会被忽略
     * 源对象的属性需与目标对象的同名属性类型完全相同，源对象的属性需有getter方法，目标对象的同名属性需有setter方法
     * </pre>
     * @param source 源对象
     * @param target 目标对象，非Record实例
     * @param ignoreProperties 拷贝时要忽略的属性
     */
    public static void copyProperties(Object source, Object target, String... ignoreProperties) {
        copyProperties(source, target, Set.of(ignoreProperties));
    }

    /**
     * 高效的bean拷贝
     * <pre>
     * 注意：
     * 源对象的属性值为null会被忽略
     * 源对象的属性需与目标对象的同名属性类型完全相同，源对象的属性需有getter方法，目标对象的同名属性需有setter方法
     * </pre>
     * @param source 源对象
     * @param target 目标对象，非Record实例
     * @param ignoreProperties 拷贝时要忽略的属性
     */
    public static void copyProperties(Object source, Object target, Set<String> ignoreProperties) {
        if (target instanceof Record) throw new IllegalArgumentException("无法拷贝至Record实例，需使用convertValue");
        if (NativeDetector.inNativeImage()) {
            Set<String> ignoredProperties = getNullPropertyNameSet(source);
            ignoredProperties.addAll(ignoreProperties);
            org.springframework.beans.BeanUtils.copyProperties(source, target, ignoredProperties.toArray(EMPTY_STRING_ARRAY));
            return;
        }
        var key = new CacheKey(source.getClass(), target.getClass(), Set.copyOf(ignoreProperties));
        CACHE.computeIfAbsent(key, k -> BeanCopier.create(k.source, k.target, k.ignored))
                .copy(source, target, null);
    }

    /**
     * 查找对象中为空的字段
     */
    public static String[] getNullPropertyNames(Object source) {
        return getNullPropertyNameSet(source).toArray(EMPTY_STRING_ARRAY);
    }

    /**
     * 查找对象中为空的字段
     */
    public static Set<String> getNullPropertyNameSet(Object source) {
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

    /**
     * 将 source 的属性拷贝到一个新建的 Record 实例中并返回。
     * <pre>
     * 注意：source 中为 null 的属性会被忽略，Record 对应组件保持零值（引用类型为 null，基本类型为 0/false）
     * </pre>
     * @param source      源对象
     * @param targetClass 目标 Record 类型
     * @param <T>         Record 类型
     * @return 新建的 Record 实例
     */
    public static <T extends Record> T convertValue(Object source, Class<T> targetClass) {
        return convertValue(source, targetClass, Set.of());
    }

    /**
     * 将 source 的属性拷贝到一个新建的 Record 实例中并返回。
     * <pre>
     * 注意：source 中为 null 的属性会被忽略，Record 对应组件保持零值（引用类型为 null，基本类型为 0/false）
     * </pre>
     * @param source      源对象
     * @param targetClass 目标 Record 类型
     * @param <T>         Record 类型
     * @return 新建的 Record 实例
     */
    public static <T extends Record> T convertValue(Object source, Class<T> targetClass, String... ignoreProperties) {
        return convertValue(source, targetClass, Set.of(ignoreProperties));
    }

    /**
     * 将 source 的属性拷贝到一个新建的 Record 实例中并返回。
     * <pre>
     * 注意：source 中为 null 的属性会被忽略，Record 对应组件保持零值（引用类型为 null，基本类型为 0/false）
     * </pre>
     * @param source      源对象
     * @param targetClass 目标 Record 类型
     * @param <T>         Record 类型
     * @return 新建的 Record 实例
     */
    @SuppressWarnings("unchecked")
    public static <T extends Record> T convertValue(Object source, Class<T> targetClass, Set<String> ignoreProperties) {
        if (NativeDetector.inNativeImage()) return convertValueNative(source, targetClass, ignoreProperties);
        var key = new CacheKey(source.getClass(), targetClass, Set.copyOf(ignoreProperties));
        return (T) RECORD_CACHE.computeIfAbsent(key,
                k -> RecordCopier.create(k.source, (Class<? extends Record>) k.target, k.ignored)).copy(source, null);
    }

    private static final Map<Class<?>, Object> DEFAULT_TYPE_VALUES = Map.of(
            boolean.class, false,
            byte.class, (byte) 0,
            short.class, (short) 0,
            int.class, 0,
            long.class, 0L,
            float.class, 0F,
            double.class, 0D,
            char.class, Character.MIN_VALUE);

    /**
     * 反射实现拷贝属性到Record类
     */
    private static <T extends Record> T convertValueNative(Object source, Class<T> targetClass, Set<String> ignoreProperties) {
        var sourceClass = source.getClass();
        var components = targetClass.getRecordComponents();
        var paramTypes = new Class<?>[components.length];
        var args = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            var componentType = components[i].getType();
            paramTypes[i] = componentType;
            try {
                var pd = org.springframework.beans.BeanUtils.getPropertyDescriptor(sourceClass, components[i].getName());
                if (pd == null) {
                    if (componentType.isPrimitive()) args[i] = DEFAULT_TYPE_VALUES.get(componentType);
                    continue;
                }
                var readMethod = pd.getReadMethod();
                if (readMethod == null) {
                    if (componentType.isPrimitive()) args[i] = DEFAULT_TYPE_VALUES.get(componentType);
                    continue;
                }
                ReflectionUtils.makeAccessible(readMethod);
                var val = readMethod.invoke(source);
                if (val != null && !ignoreProperties.contains(components[i].getName())) args[i] = val;
                else if (componentType.isPrimitive()) args[i] = DEFAULT_TYPE_VALUES.get(componentType);
            } catch (BeansException | IllegalAccessException | InvocationTargetException ex) {
                throw new RuntimeException("读取source属性失败，field：" + sourceClass.getName() + "." + components[i].getName(), ex);
            }
        }
        try {
            var constructor = targetClass.getDeclaredConstructor(paramTypes);
            ReflectionUtils.makeAccessible(constructor);
            return constructor.newInstance(args);
        } catch (NoSuchMethodException | InstantiationException | IllegalAccessException | IllegalArgumentException | InvocationTargetException ex) {
            throw new RuntimeException("创建Record实例失败，class：" + targetClass.getName(), ex);
        }
    }

}
