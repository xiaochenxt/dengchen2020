package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.aot.DcBuildTimeClasses;
import io.github.dengchen2020.core.utils.bean.BeanUtils;
import io.github.dengchen2020.core.utils.bean.aot.BeanOperation.Kind;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.generate.GenerationContext;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.aot.BeanFactoryInitializationCode;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.util.ClassUtils;

import javax.lang.model.element.Modifier;
import java.util.*;

/** 在 process-aot 中校验调用并生成直接属性操作，通过 initializer 在 refresh 前安装。 */
@NullMarked
final class BeanUtilsAotProcessor implements BeanFactoryInitializationAotProcessor {

    private static final Logger log = LoggerFactory.getLogger(BeanUtilsAotProcessor.class);

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        var packages = basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var calls = BeanUtilsCallScanner.scan(loader, packages);
        var descriptors = describe(calls, loader);
        if (descriptors.isEmpty()) return null;
        log.info("[dc-bean-utils] packages={} calls={} operations={}", packages, calls.size(), descriptors.size());
        return new Contribution(descriptors);
    }

    static List<BeanOperationDescriptor> describe(List<BeanUtilsCallScanner.CallSite> calls, ClassLoader loader) {
        record Key(Kind kind, Class<?> source, Class<?> target) {}
        var descriptors = new LinkedHashMap<Key, BeanOperationDescriptor>();
        for (var call : calls) {
            try {
                // 目标独立校验必须先于 source 解析失败后的跳过逻辑。
                var target = load(call.target(), loader);
                if (target != null && call.kind() != Kind.NULL_PROPERTIES) {
                    BeanOperationDescriptor.validateTarget(call.kind(), target);
                    if (target != Object.class) BeanOperationDescriptor.validateType(target);
                }
                var source = load(call.source(), loader);
                if (source != null && source != Object.class) BeanOperationDescriptor.validateType(source);
                if (source == null || source == Object.class || target == null
                        || (call.kind() == Kind.COPY && target == Object.class)) {
                    log.warn("[dc-bean-utils] 无法确定调用类型，仅非 native-image 允许 copier 兜底：{} / {} / {} -> {}", call.location(), call.kind(), call.source(), call.target());
                    continue;
                }
                var key = new Key(call.kind(), source, target);
                descriptors.computeIfAbsent(key, k -> BeanOperationDescriptor.create(k.kind, k.source, k.target));
            } catch (RuntimeException | LinkageError e) {
                throw new IllegalStateException("BeanUtils AOT 校验失败：" + call.location() + " / " + call.kind()
                        + " / " + call.source() + " -> " + call.target() + "：" + e.getMessage(), e);
            }
        }
        return List.copyOf(descriptors.values());
    }

    private static @Nullable Class<?> load(@Nullable String name, ClassLoader loader) {
        if (name == null) return null;
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("调用类型无法加载：" + name, e);
        }
    }

    private static Set<String> basePackages(ConfigurableListableBeanFactory factory) {
        var packages = new LinkedHashSet<String>();
        for (var name : factory.getBeanNamesForAnnotation(SpringBootConfiguration.class)) {
            var type = factory.getType(name);
            if (type != null) packages.add(ClassUtils.getPackageName(ClassUtils.getUserClass(type)));
        }
        if (AutoConfigurationPackages.has(factory)) packages.addAll(AutoConfigurationPackages.get(factory));
        packages.remove("");
        return packages;
    }

    private record Contribution(List<BeanOperationDescriptor> descriptors) implements BeanFactoryInitializationAotContribution {
        @Override
        public void applyTo(GenerationContext context, BeanFactoryInitializationCode initialization) {
            var files = context.getGeneratedFiles();
            var operations = new ArrayList<String>();
            var usedNames = new LinkedHashSet<String>();
            for (var descriptor : descriptors) {
                var name = BeanOperationSourceGenerator.className(descriptor, usedNames);
                files.addSourceFile(name, BeanOperationSourceGenerator.source(descriptor, name));
                operations.add(name);
            }
            String packageName = BeanUtils.class.getPackageName();
            String simpleName = "BeanOperationsInstaller__Dc";
            String installer = packageName + "." + simpleName;
            files.addSourceFile(installer, BeanOperationSourceGenerator.installerSource(packageName, simpleName, operations));
            var generated = new ArrayList<>(operations);
            generated.add(installer);
            // 生成类名清单，交给 native-image 模块的 DcFeature 在镜像构建期精确初始化
            files.addResourceFile(DcBuildTimeClasses.CORE, String.join("\n", generated) + "\n");
            var method = initialization.getMethods().add("installDcBeanOperations", builder -> builder
                    .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                    .addStatement("$L.install()", installer));
            initialization.addInitializer(method.toMethodReference());
        }
    }
}
