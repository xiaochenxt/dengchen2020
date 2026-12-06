package io.github.dengchen2020.aot.aop.filter;

import org.springframework.aop.PointcutAdvisor;
import org.springframework.aop.framework.AbstractAdvisingBeanPostProcessor;
import org.springframework.aop.support.ComposablePointcut;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 给 advisor 原地装上构建期算好的类级过滤器，只依赖 spring-aop 的公共类型：
 * 切点是 {@link StaticMethodMatcherPointcut} 就改它的类过滤器，advisor 是 {@link DefaultPointcutAdvisor}
 * 就换它的切点；两种都不是就跳过。不换 bean 实例，类型身份不变。
 * <p>
 * BPP 自带的 advisor（方法校验 / 重试 / 并发限流）在 {@code AbstractAdvisingBeanPostProcessor} 的 protected 字段里，
 * 只能反射读——该字段在构建期由 {@link ClassFilterAotProcessor} 登记 hint。
 */
public final class ClassFilterSupport {

    private static final Field ADVISOR_FIELD = advisorField();

    private static final List<BakedClassFilter> INSTALLED = new CopyOnWriteArrayList<>();

    private ClassFilterSupport() {
    }

    public static void install(Object bean, Set<Class<?>> knownTypes, Set<String> knownNames, Set<String> eligible) {
        var advisor = (bean instanceof PointcutAdvisor pointcutAdvisor) ? pointcutAdvisor : advisorOf(bean);
        if (advisor == null) {
            return;
        }
        var pointcut = advisor.getPointcut();
        if (pointcut.getClassFilter() instanceof BakedClassFilter) {
            return;
        }
        var filter = new BakedClassFilter(knownTypes, knownNames, eligible, pointcut.getClassFilter());
        if (pointcut instanceof StaticMethodMatcherPointcut staticPointcut) {
            staticPointcut.setClassFilter(filter);
        }
        else if (advisor instanceof DefaultPointcutAdvisor defaultAdvisor) {
            defaultAdvisor.setPointcut(new ComposablePointcut(filter, pointcut.getMethodMatcher()));
        }
        else {
            return;
        }
        INSTALLED.add(filter);
    }

    /**
     * 启动完成后释放所有已装过滤器的决策缓存，之后若再被问到会按需重建。
     */
    public static void releaseCaches() {
        INSTALLED.forEach(BakedClassFilter::clear);
        INSTALLED.clear();
    }

    /**
     * 类型自身 + 父类链 + 传递接口。
     * 不能用 {@code ClassUtils.getAllInterfacesForClassAsSet}：它拒绝接口类型，而仓库接口正是接口。
     */
    public static Set<Class<?>> hierarchy(Class<?> type) {
        Set<Class<?>> types = new LinkedHashSet<>();
        Deque<Class<?>> queue = new ArrayDeque<>();
        queue.add(type);
        while (!queue.isEmpty()) {
            var current = queue.poll();
            if (!types.add(current)) {
                continue;
            }
            if (current.getSuperclass() != null) {
                queue.add(current.getSuperclass());
            }
            Collections.addAll(queue, current.getInterfaces());
        }
        return types;
    }

    private static PointcutAdvisor advisorOf(Object bean) {
        if (!(bean instanceof AbstractAdvisingBeanPostProcessor bpp)) {
            return null;
        }
        var advisor = ReflectionUtils.getField(ADVISOR_FIELD, bpp);
        return (advisor instanceof PointcutAdvisor pointcutAdvisor) ? pointcutAdvisor : null;
    }

    private static Field advisorField() {
        var field = ReflectionUtils.findField(AbstractAdvisingBeanPostProcessor.class, "advisor");
        if (field == null) {
            throw new IllegalStateException("AbstractAdvisingBeanPostProcessor.advisor 字段不存在，无法给 BPP 自带的 advisor 装类级过滤器");
        }
        ReflectionUtils.makeAccessible(field);
        return field;
    }
}
