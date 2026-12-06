package io.github.dengchen2020.aot.aop.filter;

import org.jspecify.annotations.NullMarked;
import org.springframework.aop.ClassFilter;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 构建期算好的类级过滤器。
 * <p>
 * 类型在构建期评估过（{@code known}）就直接查该 advisor 的适用集合——那是构建期用
 * {@code AopUtils.canApply} 算出的真值。
 * <p>
 * 构建期没见过的类（运行期 JDK 代理、运行期创建的 bean）不能直接放行去跑全方法扫描，
 * 改看它的层级成员：代理类自身方法由生成器产生、不可能声明注解，直接跳过；其余成员若全在
 * {@code known} 里且没有一个适用，就短路；只要有未知成员或任一成员适用，就交给原类过滤器决定。
 * 全程不需要知道任何注解，只用两张表，因此不会因为"某个注解构建期没见过"而误判。
 * <p>
 * {@code knownTypes} 存能用 {@code X.class} 字面量引用的类型（public 顶级类，引用只占 4 字节），
 * 其余（匿名/局部/嵌套/非 public 类）存类名。
 */
@NullMarked
public final class BakedClassFilter implements ClassFilter {

    private final Set<Class<?>> knownTypes;

    private final Set<String> knownNames;

    private final Set<String> eligible;

    private final ClassFilter original;

    private final Map<Class<?>, Boolean> decisions = new ConcurrentHashMap<>();

    public BakedClassFilter(Set<Class<?>> knownTypes, Set<String> knownNames, Set<String> eligible, ClassFilter original) {
        this.knownTypes = knownTypes;
        this.knownNames = knownNames;
        this.eligible = eligible;
        this.original = original;
    }

    @Override
    public boolean matches(Class<?> clazz) {
        var user = ClassUtils.getUserClass(clazz);
        if (knownTypes.contains(user)) {
            return eligible.contains(user.getName());
        }
        var name = user.getName();
        if (knownNames.contains(name)) {
            return eligible.contains(name);
        }
        return decisions.computeIfAbsent(clazz, this::decide);
    }

    private boolean decide(Class<?> clazz) {
        boolean allKnown = true;
        for (var member : ClassFilterSupport.hierarchy(ClassUtils.getUserClass(clazz))) {
            if (generated(member)) {
                continue;
            }
            if (eligible.contains(member.getName())) {
                return original.matches(clazz);
            }
            if (!knownTypes.contains(member) && !knownNames.contains(member.getName())) {
                allKnown = false;
            }
        }
        return !allKnown && original.matches(clazz);
    }

    /**
     * 释放未知类的决策缓存——与 Spring 自己在 {@code finishRefresh()} 里清注解/反射缓存同一时机。
     */
    public void clear() {
        decisions.clear();
    }

    /**
     * 代理类自身的方法由生成器产生、不可能声明注解，所以跳过它自身，只看它的接口与父类。
     * <p>
     * CGLIB 用 {@link ClassUtils#getUserClass(Class)} 判：它剥掉生成层后返回父类，所以返回值不等于自身即为
     * CGLIB 类（JDK 代理返回自身）；JDK 动态代理用 JDK 的 {@link Proxy#isProxyClass}，
     * Spring 的 {@code AopUtils.isJdkDynamicProxy} 只有 Object 入参、内部就是这一句。
     */
    private static boolean generated(Class<?> member) {
        return Proxy.isProxyClass(member) || ClassUtils.getUserClass(member) != member;
    }
}
