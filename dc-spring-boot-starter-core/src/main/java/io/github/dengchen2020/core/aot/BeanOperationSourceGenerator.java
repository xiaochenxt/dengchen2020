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
        var body = new StringBuilder();
        switch (descriptor.kind()) {
            case COPY -> copyBody(body, descriptor);
            case RECORD -> recordBody(body, descriptor);
            case NULL_PROPERTIES -> nullBody(body, descriptor);
        }
        if (declaresCheckedException(descriptor)) {
            code.append("        try {\n").append(body)
                    .append("        } catch (RuntimeException | Error e) {\n")
                    .append("            throw e;\n")
                    .append("        } catch (Throwable e) {\n")
                    .append("            throw new IllegalStateException(\"Bean 属性操作失败\", e);\n")
                    .append("        }\n");
        } else {
            // stripIndent 会把末尾换行后的空行计入最小缩进（为 0），需先去尾换行才能按 body 的公共缩进裁剪
            var text = body.toString();
            if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
            text.stripIndent().lines()
                    .forEach(line -> code.append(line.isEmpty() ? "" : "        " + line).append('\n'));
        }
        return code.append("    }\n}\n").toString();
    }

    /**
     * 仅当属性访问方法声明受检异常时才需要 try/catch 包装（Record 规范构造器不允许声明 throws，无需检查）。
     */
    private static boolean declaresCheckedException(BeanOperationDescriptor descriptor) {
        for (var property : descriptor.properties()) {
            if (property.getter() != null && hasCheckedException(property.getter().getExceptionTypes())) return true;
            if (property.setter() != null && hasCheckedException(property.setter().getExceptionTypes())) return true;
        }
        return false;
    }

    private static boolean hasCheckedException(Class<?>[] exceptions) {
        for (var exception : exceptions) {
            if (!RuntimeException.class.isAssignableFrom(exception) && !Error.class.isAssignableFrom(exception)) return true;
        }
        return false;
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
        // 同类型直接传值；基本类型/包装类与 String 互转；其余保留原有的重载选择与擦除转换。
        if (type == sourceType) return variable;
        if (type == String.class && sourceType instanceof Class<?> source && isPrimitiveOrWrapper(source)) {
            if (source.isPrimitive()) {
                // 与 JVM 兜底字节码一致：基本类型直接调用对应包装类的 toString(基本类型)，不装箱、不拓宽
                return ClassUtils.resolvePrimitiveIfNecessary(source).getSimpleName() + ".toString(" + variable + ")";
            }
            return "String.valueOf(" + variable + ")";
        }
        if (sourceType == String.class && isPrimitiveOrWrapper(type)) {
            return parseText(type, variable);
        }
        if (type.isPrimitive()) return "(" + ClassUtils.resolvePrimitiveIfNecessary(type).getCanonicalName() + ") " + variable;
        return "(" + type.getCanonicalName() + ") " + variable;
    }

    private static boolean isPrimitiveOrWrapper(Class<?> type) {
        return type != void.class && type != Void.class && (type.isPrimitive() || ClassUtils.isPrimitiveWrapper(type));
    }

    /**
     * String 转基本类型/包装类：显式解析方法保证生成代码可编译；格式非法时运行期直接抛出（不生成非法强转）。
     */
    private static String parseText(Class<?> type, String variable) {
        if (type == char.class || type == Character.class) return variable + ".charAt(0)";
        var parse = switch (type.getName()) {
            case "boolean", "java.lang.Boolean" -> "Boolean.parseBoolean";
            case "byte", "java.lang.Byte" -> "Byte.parseByte";
            case "short", "java.lang.Short" -> "Short.parseShort";
            case "int", "java.lang.Integer" -> "Integer.parseInt";
            case "long", "java.lang.Long" -> "Long.parseLong";
            case "float", "java.lang.Float" -> "Float.parseFloat";
            case "double", "java.lang.Double" -> "Double.parseDouble";
            default -> throw new IllegalArgumentException("不支持 String 转换到基本类型/包装类：" + type.getName());
        };
        return parse + "(" + variable + ")";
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
