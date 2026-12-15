package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.utils.bean.aot.BeanOperation.Kind;
import org.jspecify.annotations.NullMarked;
import org.springframework.util.ClassUtils;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 生成可读的 Java 源码，不生成字节码。 */
@NullMarked
final class BeanOperationSourceGenerator {

    private BeanOperationSourceGenerator() {}

    static String className(BeanOperationDescriptor descriptor) {
        String source = typeName(descriptor.source());
        String name = switch (descriptor.kind()) {
            case COPY -> source + "_To_" + typeName(descriptor.target()) + "_BeanCopier";
            case RECORD -> source + "_To_" + typeName(descriptor.target()) + "_RecordCopier";
            case NULL_PROPERTIES -> source + "_NullProperties";
        };
        return descriptor.packageName() + "." + name + "__Dc";
    }

    /** 不同包的同名类型或嵌套名称展开后重名时，仅追加序号。 */
    static String className(BeanOperationDescriptor descriptor, Set<String> usedNames) {
        String base = className(descriptor);
        String name = base;
        for (int index = 2; !usedNames.add(name); index++) name = base + index;
        return name;
    }

    private static String typeName(Class<?> type) {
        return type.getCanonicalName().substring(type.getPackageName().length() + 1).replace('.', '_');
    }

    static String source(BeanOperationDescriptor descriptor, String className) {
        var code = new StringBuilder("package ").append(descriptor.packageName()).append(";\n\n")
                .append("import io.github.dengchen2020.core.utils.bean.aot.BeanOperation;\n")
                .append("import org.springframework.aot.generate.Generated;\n\n")
                .append("/** 构建期生成：直接访问属性，运行期零反射。 */\n@Generated\n")
                .append("@org.jspecify.annotations.NullUnmarked\n")
                .append("@SuppressWarnings({\"rawtypes\", \"unchecked\"})\n")
                .append("public final class ").append(className.substring(className.lastIndexOf('.') + 1))
                .append(" implements BeanOperation {\n")
                .append("    public Kind kind() { return Kind.").append(descriptor.kind()).append("; }\n")
                .append("    public Class<?> sourceType() { return ").append(descriptor.source().getCanonicalName()).append(".class; }\n")
                .append("    public Class<?> targetType() { return ").append(descriptor.target().getCanonicalName()).append(".class; }\n")
                .append("    public Object apply(Object source, Object target, java.util.Set<String> ignored) {\n")
                .append("        var s = (").append(descriptor.source().getCanonicalName()).append(") source;\n");
        if (descriptor.kind() == Kind.COPY) {
            code.append("        var t = (").append(descriptor.target().getCanonicalName()).append(") target;\n");
        }
        code.append("        try {\n");
        switch (descriptor.kind()) {
            case COPY -> copyBody(code, descriptor);
            case RECORD -> recordBody(code, descriptor);
            case NULL_PROPERTIES -> nullBody(code, descriptor);
        }
        return code.append("        } catch (RuntimeException | Error e) {\n")
                .append("            throw e;\n")
                .append("        } catch (Throwable e) {\n")
                .append("            throw new IllegalStateException(\"Bean 属性操作失败\", e);\n")
                .append("        }\n    }\n}\n").toString();
    }

    private static void copyBody(StringBuilder code, BeanOperationDescriptor descriptor) {
        int index = 0;
        for (var property : descriptor.properties()) {
            var getter = Objects.requireNonNull(property.getter());
            var setter = Objects.requireNonNull(property.setter());
            String variable = "v" + index++;
            code.append("            if (!ignored.contains(").append(quote(property.name())).append(")) {\n")
                    .append("                var ").append(variable).append(" = s.").append(getter.getName()).append("();\n")
                    .append("                ");
            if (!getter.getReturnType().isPrimitive()) code.append("if (").append(variable).append(" != null) ");
            code.append("t.").append(setter.getName()).append("(").append(cast(property.type(), getter.getGenericReturnType(), variable)).append(");\n")
                    .append("            }\n");
        }
        code.append("            return t;\n");
    }

    private static void recordBody(StringBuilder code, BeanOperationDescriptor descriptor) {
        int index = 0;
        for (var property : descriptor.properties()) {
            String variable = "v" + index;
            code.append("            ").append(property.type().getCanonicalName()).append(" p").append(index)
                    .append(" = ").append(defaultValue(property.type())).append(";\n");
            var getter = property.getter();
            if (getter != null) {
                code.append("            if (!ignored.contains(").append(quote(property.name())).append(")) {\n")
                        .append("                var ").append(variable).append(" = s.").append(getter.getName()).append("();\n")
                        .append("                ");
                if (!getter.getReturnType().isPrimitive()) code.append("if (").append(variable).append(" != null) ");
                code.append("p").append(index).append(" = ").append(cast(property.type(), getter.getGenericReturnType(), variable)).append(";\n")
                        .append("            }\n");
            }
            index++;
        }
        code.append("            return new ").append(descriptor.target().getCanonicalName()).append("(");
        for (int i = 0; i < index; i++) {
            if (i > 0) code.append(", ");
            code.append("p").append(i);
        }
        code.append(");\n");
    }

    private static void nullBody(StringBuilder code, BeanOperationDescriptor descriptor) {
        code.append("            var names = new java.util.HashSet<String>();\n");
        for (var property : descriptor.properties()) {
            if (property.type().isPrimitive()) continue;
            code.append("            if (s.").append(Objects.requireNonNull(property.getter()).getName())
                    .append("() == null) names.add(").append(quote(property.name())).append(");\n");
        }
        code.append("            return names;\n");
    }

    static String installerSource(String packageName, String simpleName, List<String> operations) {
        var code = new StringBuilder("package ").append(packageName).append(";\n\n")
                .append("@org.springframework.aot.generate.Generated\n")
                .append("public final class ").append(simpleName).append(" {\n")
                .append("    public static void install() {\n")
                .append("        BeanUtils.install(new io.github.dengchen2020.core.utils.bean.aot.BeanOperationsRegistry(");
        for (int i = 0; i < operations.size(); i++) {
            if (i > 0) code.append(", ");
            code.append("new ").append(operations.get(i)).append("()");
        }
        return code.append("));\n    }\n}\n").toString();
    }

    private static String cast(Class<?> type, java.lang.reflect.Type sourceType, String variable) {
        // 同类型直接传值；不同类型及泛型仍保留原有的重载选择与擦除转换。
        if (type == sourceType) return variable;
        if (type.isPrimitive()) return "(" + ClassUtils.resolvePrimitiveIfNecessary(type).getCanonicalName() + ") " + variable;
        return "(" + type.getCanonicalName() + ") " + variable;
    }

    private static String defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return "null";
        if (type == boolean.class) return "false";
        if (type == char.class) return "'\\0'";
        if (type == long.class) return "0L";
        if (type == float.class) return "0F";
        if (type == double.class) return "0D";
        return "0";
    }

    private static String quote(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
