package io.github.dengchen2020.aot;

import org.springframework.aot.generate.GenerationContext;
import org.springframework.aot.hint.BindingReflectionHintsRegistrar;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.aot.BeanFactoryInitializationCode;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Controller;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

class ControllerParameterBindingHintsAotProcessor implements BeanFactoryInitializationAotProcessor {

    private static final ReflectionUtils.MethodFilter CONTROLLER_METHOD = method ->
            !method.isSynthetic() && !Modifier.isStatic(method.getModifiers())
                    && Modifier.isPublic(method.getModifiers()) && !method.isBridge();

    private static final Set<String> ENTITY_TYPES = Set.of(
            "org.springframework.http.HttpEntity",
            "org.springframework.http.RequestEntity",
            "org.springframework.http.ResponseEntity");

    private final BindingReflectionHintsRegistrar registrar = new BindingReflectionHintsRegistrar();

    @Override
    public BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var basePackages = JavaBeansHintsAotProcessor.findBasePackages(beanFactory);
        var controllerTypes = new LinkedHashSet<Class<?>>();
        var userControllers = new LinkedHashSet<Class<?>>();
        for (var beanName : beanFactory.getBeanNamesForAnnotation(Controller.class)) {
            var beanType = beanFactory.getType(beanName);
            if (beanType != null) {
                var userClass = ClassUtils.getUserClass(beanType);
                controllerTypes.add(userClass);
                Collections.addAll(controllerTypes, ClassUtils.getAllInterfacesForClass(userClass));
                if (isUserClass(userClass, basePackages)) {
                    userControllers.add(userClass);
                }
            }
        }
        if (controllerTypes.isEmpty()) return null;
        assertNoObjectBindingTarget(userControllers);
        return new ControllerParameterContribution(controllerTypes);
    }

    private static boolean isUserClass(Class<?> type, Set<String> basePackages) {
        var packageName = ClassUtils.getPackageName(type);
        for (var basePackage : basePackages) {
            if (packageName.equals(basePackage) || packageName.startsWith(basePackage + ".")) return true;
        }
        return false;
    }

    /**
     * java.lang.Object（含 ? 等推断为 Object 的类型）作为绑定目标，
     * 或作为 HttpEntity 系（HttpEntity/RequestEntity/ResponseEntity）的响应体类型时，
     * 构建期无法确定具体的序列化/反序列化类型，native 镜像运行期必然失败，提前到构建期报错。
     * Map 这类带无类型值的容器不算，Jackson 可以按标准类型反序列化。
     * <p>用 getUniqueDeclaredMethods 只校验最具体的方法声明：子类以协变返回类型覆写父类
     * 的 Object 返回值时，实际生效的是子类声明，父类那条不应拦截（用户也无法修改）。</p>
     */
    private static void assertNoObjectBindingTarget(Set<Class<?>> userControllers) {
        var violations = new ArrayList<String>();
        for (var controllerType : userControllers) {
            for (var method : ReflectionUtils.getUniqueDeclaredMethods(controllerType, CONTROLLER_METHOD)) {
                // Object 自身的方法（如 equals）不是请求绑定入口
                if (method.getDeclaringClass() == Object.class) continue;
                var returnType = method.getGenericReturnType();
                if (isForbiddenBindingType(returnType)) {
                    violations.add("  - " + controllerType.getName() + "#" + method.getName()
                            + " 返回值 " + returnType.getTypeName());
                }
                var parameterTypes = method.getGenericParameterTypes();
                for (var i = 0; i < parameterTypes.length; i++) {
                    if (isForbiddenBindingType(parameterTypes[i])) {
                        violations.add("  - " + controllerType.getName() + "#" + method.getName()
                                + " 参数 " + (i + 1) + " " + parameterTypes[i].getTypeName());
                    }
                }
            }
        }
        if (!violations.isEmpty()) {
            throw new IllegalStateException("[dc-aot] 控制器方法签名校验失败，以下返回值或参数是 java.lang.Object "
                    + "或响应体类型为 Object 的 HttpEntity/RequestEntity/ResponseEntity（含 ?），"
                    + "native 镜像无法在构建期确定具体的绑定类型，运行期序列化/反序列化会失败：\n"
                    + String.join("\n", violations)
                    + "\n请改为具体的类型。");
        }
    }

    private static boolean isForbiddenBindingType(Type type) {
        if (isObjectType(type)) return true;
        if (type instanceof ParameterizedType parameterizedType) {
            var arguments = parameterizedType.getActualTypeArguments();
            return isEntityType(parameterizedType.getRawType())
                    && arguments.length == 1 && isObjectType(arguments[0]);
        }
        return isEntityType(type);
    }

    /**
     * 只认 Object 与上界为 Object 的通配符；TypeVariable 不认，
     * 它会被 Spring 按具体控制器类型解析成真实类型，按 Object 处理会误伤泛型基类控制器
     */
    private static boolean isObjectType(Type type) {
        if (type == Object.class) return true;
        if (type instanceof WildcardType wildcardType) {
            var upperBounds = wildcardType.getUpperBounds();
            return upperBounds.length == 1 && upperBounds[0] == Object.class;
        }
        return false;
    }

    private static boolean isEntityType(Type type) {
        return type instanceof Class<?> clazz && ENTITY_TYPES.contains(clazz.getName());
    }

    private class ControllerParameterContribution implements BeanFactoryInitializationAotContribution {

        private final Set<Class<?>> controllerTypes;

        ControllerParameterContribution(Set<Class<?>> controllerTypes) {
            this.controllerTypes = controllerTypes;
        }

        @Override
        public void applyTo(GenerationContext generationContext, BeanFactoryInitializationCode code) {
            var hints = generationContext.getRuntimeHints().reflection();
            for (var controllerType : this.controllerTypes) {
                ReflectionUtils.doWithMethods(controllerType, method -> {
                    for (var parameter : method.getParameters()) {
                        var methodParameter = MethodParameter.forParameter(parameter);
                        registrar.registerReflectionHints(hints, methodParameter.getGenericParameterType());
                    }
                }, CONTROLLER_METHOD);
            }
        }
    }

}
