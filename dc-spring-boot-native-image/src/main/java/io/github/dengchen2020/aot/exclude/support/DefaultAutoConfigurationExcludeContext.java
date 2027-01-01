package io.github.dengchen2020.aot.exclude.support;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import org.jspecify.annotations.NullMarked;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;
import org.springframework.util.function.SingletonSupplier;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * {@link AutoConfigurationExcludeContext} 的默认实现，扫描结果按需计算一次后缓存。
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class DefaultAutoConfigurationExcludeContext implements AutoConfigurationExcludeContext {

    private final Environment environment;

    private final ClassLoader classLoader;

    private final Set<String> basePackages;

    private final Supplier<TypeReferenceScanner.ScanResult> scanResult = SingletonSupplier.of(this::scan);

    DefaultAutoConfigurationExcludeContext(Environment environment, ClassLoader classLoader, Set<String> basePackages) {
        this.environment = environment;
        this.classLoader = classLoader;
        this.basePackages = basePackages;
    }

    @Override
    public Environment environment() {
        return this.environment;
    }

    @Override
    public ClassLoader classLoader() {
        return this.classLoader;
    }

    @Override
    public Set<String> basePackages() {
        return this.basePackages;
    }

    @Override
    public Set<String> typeReferences() {
        return this.scanResult.get().types();
    }

    @Override
    public Set<String> annotationReferences() {
        return this.scanResult.get().annotations();
    }

    @Override
    public boolean isAnyTypeReferenced(Collection<String> types) {
        return containsAny(typeReferences(), types);
    }

    @Override
    public boolean isAnyAnnotationUsed(Collection<String> annotations) {
        return containsAny(annotationReferences(), annotations);
    }

    @Override
    public boolean isPresent(String className) {
        return ClassUtils.isPresent(className, this.classLoader);
    }

    @Override
    public boolean isAnySubtypeOf(String typeName) {
        return !this.basePackages.isEmpty()
                && TypeReferenceScanner.isAnySubtypeOf(this.classLoader, this.scanResult.get(), typeName);
    }

    private static boolean containsAny(Set<String> references, Collection<String> candidates) {
        for (var candidate : candidates) {
            if (references.contains(candidate)) return true;
        }
        return false;
    }

    private TypeReferenceScanner.ScanResult scan() {
        return this.basePackages.isEmpty()
                ? new TypeReferenceScanner.ScanResult(Set.of(), Set.of(), Map.of())
                : TypeReferenceScanner.scan(this.classLoader, this.basePackages);
    }

}
